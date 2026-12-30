package com.bumi.agropastura.iot;

import com.bumi.agropastura.dto.IotDtos.*;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryHealthModule;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Read model of the device health screen: a constant number of queries whatever the device count. The backend's
 * database role bypasses RLS, so every query filters by farm_id itself.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DeviceHealthService {

    private static final Duration SERIES_WINDOW = Duration.ofDays(7);
    private static final String SERVICE_DUE = "BATTERY_SERVICE_DUE";

    /** Four missed 15-minute health runs: past this a battery runway no longer describes the battery. */
    private static final Duration BATTERY_RESULT_MAX_AGE = Duration.ofHours(1);

    private final DeviceService devices;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    private record Health(Double runwayDays, Double slope, OffsetDateTime evaluatedAt, List<String> alertCodes) {}

    private static final Health NONE = new Health(null, null, null, null);

    /** What the device's row needs beyond {@link DeviceDto}: its type's staleness limit, battery cutoff, and latest result. */
    private record Latest(int staleAfterMin, Double vMin, Health health) {}

    @Transactional(readOnly = true)
    public List<DeviceHealthDto> list(UUID farmId) {
        List<DeviceDto> active = devices.listActive(farmId);
        Map<UUID, Latest> latest = latest(farmId);
        Map<UUID, List<BatteryHourDto>> series = batterySeries(farmId);
        Instant now = clock.instant();
        return active.stream().map(d -> {
            Latest l = latest.get(d.id());
            Health h = l.health();
            // same rule as telemetry.health, applied now: a stored verdict would outlive a stopped job
            boolean stale = d.lastSeenAt() == null || Duration.between(d.lastSeenAt().toInstant(), now)
                    .compareTo(Duration.ofMinutes(l.staleAfterMin())) > 0;
            boolean current = h.evaluatedAt() != null
                    && !h.evaluatedAt().toInstant().isBefore(now.minus(BATTERY_RESULT_MAX_AGE));
            return new DeviceHealthDto(d.id(), d.serial(), d.typeCode(), d.attachment(), d.lastSeenAt(),
                    d.lastBatteryV(), d.simulated(), stale,
                    current ? h.runwayDays() : null, current ? h.slope() : null,
                    h.evaluatedAt(), current, h.alertCodes(),
                    // an old warning is kept: dropping it is the riskier error
                    h.alertCodes() != null && h.alertCodes().contains(SERVICE_DUE),
                    series.getOrDefault(d.id(), List.of()), l.vMin());
        }).toList();
    }

    /**
     * One row per device. Its result is the latest by period, then creation, accepted or not (a device without battery
     * data yields 'incomplete'); the per-device limit 1 keeps the read from growing with the result history.
     */
    private Map<UUID, Latest> latest(UUID farmId) {
        Map<UUID, Latest> out = new HashMap<>();
        jdbc.query("""
                select d.id, v.stale_after_min, (v.battery ->> 'v_min')::double precision as v_min,
                       r.outputs::text as outputs, r.flags::text as flags,
                       (select max(j.finished_at) from calc_jobs j
                        where j.module_key = ? and j.subject_type = 'device' and j.subject_id = d.id
                          and j.status = 'done' and j.run_id is null and j.period_date = r.period_date) as confirmed_at
                from devices d
                join device_type_versions v on v.id = d.device_type_version_id
                left join lateral (
                    select outputs, flags,
                           (period_start at time zone (select timezone from farms where id = d.farm_id))::date as period_date
                    from calculation_results
                    where farm_id = d.farm_id and module_key = ? and subject_type = 'device' and subject_id = d.id
                    order by period_start desc, created_at desc limit 1) r on true
                where d.farm_id = ? and d.status <> 'retired'""", rs -> {
            UUID id = rs.getObject("id", UUID.class);
            String outputs = rs.getString("outputs");
            Double vMin = rs.getObject("v_min") == null ? null : rs.getDouble("v_min");
            Health h = outputs == null ? NONE : health(id, outputs, rs.getString("flags"));
            out.put(id, new Latest(rs.getInt("stale_after_min"), vMin,
                    confirmed(h, rs.getObject("confirmed_at", OffsetDateTime.class))));
        }, TelemetryHealthModule.KEY, TelemetryHealthModule.KEY, farmId);
        return out;
    }

    /** A later job that found nothing to change stored no result: it still says this one holds. */
    private static Health confirmed(Health h, OffsetDateTime at) {
        if (at == null || h.evaluatedAt() == null || !at.isAfter(h.evaluatedAt())) return h;
        return new Health(h.runwayDays(), h.slope(), at, h.alertCodes());
    }

    /** A result that cannot be read counts as no result, for its own device only. */
    private Health health(UUID deviceId, String outputsJson, String flagsJson) {
        try {
            JsonNode o = json.readTree(outputsJson);
            JsonNode codes = json.readTree(flagsJson).path("alertCodes");
            List<String> alertCodes = new ArrayList<>();
            codes.forEach(c -> alertCodes.add(c.asText()));
            return new Health(
                    o.hasNonNull("batteryRunwayDays") ? o.get("batteryRunwayDays").asDouble() : null,
                    o.hasNonNull("batterySlopeVPerDay") ? o.get("batterySlopeVPerDay").asDouble() : null,
                    o.hasNonNull("evaluatedAt") ? OffsetDateTime.parse(o.get("evaluatedAt").asText()) : null,
                    alertCodes);
        } catch (JsonProcessingException | DateTimeParseException e) {
            log.warn("unreadable telemetry.health result for device {}", deviceId, e);
            return NONE;
        }
    }

    private Map<UUID, List<BatteryHourDto>> batterySeries(UUID farmId) {
        Instant now = clock.instant();
        Map<UUID, List<BatteryHourDto>> out = new HashMap<>();
        jdbc.query("""
                select device_id, date_trunc('hour', ts, 'UTC') as h, avg(value) as v from telemetry_readings
                where farm_id = ? and channel = 'battery_v' and quality = 'measured' and ts >= ? and ts <= ?
                  and device_id in (select id from devices where farm_id = ? and status <> 'retired')
                group by 1, 2 order by 1, 2""", rs -> {
            out.computeIfAbsent(rs.getObject("device_id", UUID.class), k -> new ArrayList<>()).add(new BatteryHourDto(
                    rs.getTimestamp("h").toInstant().atOffset(ZoneOffset.UTC), rs.getBigDecimal("v")));
        }, farmId, Timestamp.from(now.minus(SERIES_WINDOW)), Timestamp.from(now), farmId);
        return out;
    }
}
