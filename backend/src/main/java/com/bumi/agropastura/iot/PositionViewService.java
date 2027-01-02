package com.bumi.agropastura.iot;

import com.bumi.agropastura.dto.PositionDtos.FixDto;
import com.bumi.agropastura.dto.PositionDtos.PaddockAlertDto;
import com.bumi.agropastura.dto.PositionDtos.TrackerDto;
import com.bumi.agropastura.iot.CollarImmobilityDetector.ImmobilityState;
import com.bumi.agropastura.iot.CollarImmobilityDetector.TimedFix;
import com.bumi.agropastura.iot.RainEventSegmenter.RainInterval;
import com.bumi.agropastura.iot.RainExposureEvaluator.ExposureState;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Where each attached tracker is. A fix belongs to what the tracker was attached to at that moment, so only fixes since
 * the current attachment started are shown for the current animal or tractor.
 */
@Service
@RequiredArgsConstructor
public class PositionViewService {

    static final Duration STALE_AFTER = Duration.ofMinutes(15);

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public List<TrackerDto> trackers(UUID farmId) {
        Instant now = clock.instant();
        String at = now.toString();
        List<RainInterval> recentRain = loadRecentRain(farmId, now);
        return jdbc.query("""
                select d.id, a.target_type, a.target_id,
                       case a.target_type
                         when 'animal' then (select tag from lvs_animals where id = a.target_id)
                         else (select name from equipment where id = a.target_id) end as label,
                       f.ts, f.lat, f.lon, f.accuracy_m,
                       (select r.value from telemetry_readings r where r.device_id = d.id and r.channel = 'battery_v'
                          and r.quality = 'measured' order by r.ts desc limit 1) as battery,
                       exists (select 1 from anomaly_alerts al where al.farm_id = a.farm_id and al.status <> 'RESOLVED'
                          and al.dedup_key = a.farm_id || ':PADDOCK_EXIT:' || a.target_id) as outside
                from device_attachments a
                join devices d on d.id = a.device_id and d.status <> 'retired'
                left join lateral (select ts, lat, lon, accuracy_m, source from device_positions p
                     where p.device_id = d.id and p.ts >= lower(a.valid_during) order by p.ts desc limit 1) f on true
                where a.farm_id = ? and a.target_type in ('animal', 'equipment') and a.valid_during @> ?::timestamptz
                order by a.target_type, label, d.id
                """, (rs, i) -> {
            UUID deviceId = rs.getObject("id", UUID.class);
            boolean isAnimal = "animal".equals(rs.getString("target_type"));
            FixDto latest = rs.getObject("ts") == null ? null : fix(rs);
            boolean isStale = latest == null || Duration.between(latest.ts().toInstant(), now).compareTo(STALE_AFTER) > 0;
            ImmobilityState imm = latest == null
                    ? ImmobilityState.empty()
                    : computeImmobility(deviceId, isAnimal, latest.ts());
            ExposureState exp = RainExposureEvaluator.evaluate(
                    isAnimal,
                    imm.lastKnownFixAt(),
                    isStale,
                    null, // shelter polygon check falls back cleanly to null until barn polygons are mapped
                    recentRain,
                    RainExposureEvaluator.DEFAULT_SUSTAINED_MINUTES,
                    false
            );
            return new TrackerDto(
                    deviceId,
                    isAnimal ? "animal" : "tractor",
                    rs.getObject("target_id", UUID.class),
                    rs.getString("label"),
                    latest,
                    rs.getBigDecimal("battery"),
                    isStale,
                    rs.getBoolean("outside"),
                    imm.immobile(),
                    imm.stationaryMinutes(),
                    imm.lastKnownFixAt(),
                    imm.lastLat(),
                    imm.lastLon(),
                    imm.accuracyM(),
                    imm.source(),
                    exp.rainingOutsideCue(),
                    exp.rainMmWindow(),
                    exp.rainSource(),
                    exp.outsideShelter()
            );
        }, farmId, at);
    }

    private List<RainInterval> loadRecentRain(UUID farmId, Instant now) {
        OffsetDateTime since = now.minus(Duration.ofMinutes(90)).atOffset(ZoneOffset.UTC);
        return jdbc.query("""
                select t.ts, t.value, d.is_simulated
                  from telemetry_readings t
                  join devices d on d.id = t.device_id
                  join device_type_versions v on v.id = d.device_type_version_id
                  join device_types dt on dt.id = v.device_type_id
                 where t.farm_id = ?
                   and dt.code in ('RAIN_GAUGE', 'WEATHER_STATION')
                   and t.channel in ('rain_mm', 'rainfall_mm', 'gauge_rain_mm')
                   and t.quality = 'measured'
                   and t.ts >= ?
                 order by t.ts asc
                 limit 500
                """, (rs, i) -> {
            OffsetDateTime ts = rs.getObject("ts", OffsetDateTime.class);
            BigDecimal val = rs.getBigDecimal("value");
            boolean sim = rs.getBoolean("is_simulated");
            return new RainInterval(
                    ts,
                    ts == null ? null : ts.plusMinutes(RainEventSegmenter.DEFAULT_INTERVAL_MINUTES),
                    val == null ? null : val.doubleValue(),
                    sim ? "simulated" : "iot_sensor"
            );
        }, farmId, since);
    }

    private ImmobilityState computeImmobility(UUID deviceId, boolean isAnimal, OffsetDateTime latestTs) {
        OffsetDateTime since = latestTs.minusHours(24).withOffsetSameInstant(ZoneOffset.UTC);
        List<TimedFix> recent = jdbc.query(
                "select ts, lat, lon, accuracy_m, source from device_positions"
                        + " where device_id = ? and ts >= ? order by ts desc limit 200",
                (rs, row) -> new TimedFix(
                        rs.getObject("ts", OffsetDateTime.class),
                        rs.getDouble("lat"),
                        rs.getDouble("lon"),
                        (Double) rs.getObject("accuracy_m"),
                        rs.getString("source")
                ),
                deviceId, since
        );
        return CollarImmobilityDetector.evaluate(
                isAnimal,
                recent,
                CollarImmobilityDetector.DEFAULT_THRESHOLD_MINUTES,
                CollarImmobilityDetector.DEFAULT_JITTER_RADIUS_M
        );
    }

    /** Today's fixes of one tracker, "today" being the farm's day, oldest first. */
    public List<FixDto> track(UUID farmId, UUID deviceId) {
        Instant now = clock.instant();
        ZoneId zone = ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId));
        OffsetDateTime midnight = now.atZone(zone).toLocalDate().atStartOfDay(zone).toOffsetDateTime();
        List<OffsetDateTime> attached = jdbc.query("select lower(valid_during) from device_attachments"
                        + " where farm_id = ? and device_id = ? and target_type in ('animal', 'equipment')"
                        + " and valid_during @> ?::timestamptz",
                (rs, i) -> rs.getObject(1, OffsetDateTime.class), farmId, deviceId, now.toString());
        // not found and foreign farm look identical, so tenants cannot probe ids
        if (attached.isEmpty()) throw new AccessDeniedException("access denied");
        OffsetDateTime from = attached.get(0).isAfter(midnight) ? attached.get(0) : midnight;
        return jdbc.query("select ts, lat, lon, accuracy_m from device_positions where device_id = ? and ts >= ? order by ts",
                (rs, i) -> fix(rs), deviceId, from.withOffsetSameInstant(ZoneOffset.UTC));
    }

    /** Active and historical resolved PADDOCK_EXIT alerts for animals ever worn by this device. */
    public List<PaddockAlertDto> paddockAlerts(UUID farmId, UUID deviceId) {
        Integer owns = jdbc.queryForObject(
                "select count(*) from devices where id = ? and farm_id = ?", Integer.class, deviceId, farmId);
        if (owns == null || owns == 0) throw new AccessDeniedException("access denied");
        return jdbc.query("""
                select al.id,
                       (al.details ->> 'animalId')::uuid as animal_id,
                       al.details ->> 'animalTag' as animal_tag,
                       al.details ->> 'paddockName' as paddock_name,
                       al.severity, al.status, al.message, al.created_at as opened_at,
                       tr.created_at as resolved_at, tr.reason as resolution_reason,
                       coalesce(tr.actor_user_id is null or tr.actor_type <> 'user', false) as auto_resolved
                from anomaly_alerts al
                left join lateral (
                    select created_at, reason, actor_type, actor_user_id
                    from alert_transitions t
                    where t.alert_id = al.id and t.to_status = 'RESOLVED'
                    order by t.created_at desc limit 1
                ) tr on true
                where al.farm_id = ? and al.code = 'PADDOCK_EXIT'
                  and exists (
                      select 1 from device_attachments a
                      where a.farm_id = al.farm_id and a.device_id = ? and a.target_type = 'animal'
                        and a.target_id = (al.details ->> 'animalId')::uuid
                  )
                order by case when al.status <> 'RESOLVED' then 0 else 1 end, al.created_at desc
                limit 100
                """, (rs, i) -> {
            OffsetDateTime opened = rs.getObject("opened_at", OffsetDateTime.class);
            OffsetDateTime resolved = rs.getObject("resolved_at", OffsetDateTime.class);
            return new PaddockAlertDto(
                    rs.getObject("id", UUID.class),
                    rs.getObject("animal_id", UUID.class),
                    rs.getString("animal_tag"),
                    rs.getString("paddock_name"),
                    rs.getString("severity"),
                    rs.getString("status"),
                    rs.getString("message"),
                    opened == null ? null : opened.withOffsetSameInstant(ZoneOffset.UTC),
                    resolved == null ? null : resolved.withOffsetSameInstant(ZoneOffset.UTC),
                    rs.getString("resolution_reason"),
                    rs.getBoolean("auto_resolved"));
        }, farmId, deviceId);
    }

    private static FixDto fix(ResultSet rs) throws SQLException {
        return new FixDto(rs.getObject("ts", OffsetDateTime.class), rs.getDouble("lat"), rs.getDouble("lon"),
                rs.getObject("accuracy_m", Double.class));
    }
}
