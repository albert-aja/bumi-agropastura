package com.bumi.agropastura.fire;

import com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.fire.FireDtos.*;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.service.AttachmentService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Reads for the fire watch screens. */
@Service
@RequiredArgsConstructor
public class FireQueryService {

    private static final int SHOWN_DAYS = 7;
    private static final String PATROLS = "select p.id, p.started_by, u.display_name, p.started_at, p.finished_at,"
            + " (select count(*) from fire_patrol_stops s where s.patrol_id = p.id) stops,"
            + " exists (select 1 from fire_patrol_stops s where s.patrol_id = p.id"
            + " and s.answers->>'smoke_or_fire' = 'true') smoke"
            + " from fire_patrols p left join user_profiles u on u.user_id = p.started_by where p.farm_id = ?";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final FarmMapper farms;
    private final RainSyncService rain;
    private final FirmsClient firms;
    private final AttachmentService attachments;
    private final FireSettingsService settings;
    private final Clock clock;

    private record Status(OffsetDateTime lastFetchedAt, String lastStatus) {
    }

    public FireSummaryDto summary(UUID farmId) {
        Farm farm = farms.selectById(farmId);
        DryDayCounter.DryDays dry = rain.dryDays(farmId);
        Status status = jdbc.query("select last_fetched_at, last_status from fire_sync_status where farm_id = ?",
                        (rs, i) -> new Status(rs.getObject(1, OffsetDateTime.class), rs.getString(2)), farmId)
                .stream().findFirst().orElse(new Status(null, null));
        FireSettingsService.FireSettings s = settings.forFarm(farmId);
        OffsetDateTime since = OffsetDateTime.now(clock).minusDays(SHOWN_DAYS);
        // a lowered radius hides farther spots already stored
        List<HotspotDto> hotspots = jdbc.query("select id, source, acquired_at, latitude, longitude, confidence,"
                        + " frp, distance_km, bearing from fire_hotspots where farm_id = ? and acquired_at >= ?"
                        + " and distance_km <= ? order by acquired_at desc, distance_km limit 200",
                (rs, i) -> new HotspotDto(rs.getObject("id", UUID.class), rs.getString("source"),
                        rs.getObject("acquired_at", OffsetDateTime.class), rs.getDouble("latitude"),
                        rs.getDouble("longitude"), rs.getString("confidence"), number(rs.getBigDecimal("frp")),
                        rs.getDouble("distance_km"), rs.getString("bearing")), farmId, since, s.radiusKm());
        boolean coords = farm.getLatitude() != null && farm.getLongitude() != null;
        FireWeatherDto weather = latestFireWeather(farmId);
        return new FireSummaryDto(dry.days(), dry.atLeast(), dry.level(),
                LocalDate.now(clock.withZone(ZoneId.of(farm.getTimezone()))).minusDays(1), coords,
                firms.configured(), number(farm.getLatitude()), number(farm.getLongitude()),
                status.lastFetchedAt(), status.lastStatus(), hotspots, s.radiusKm(), s.watchDays(), s.highDays(),
                weather);
    }

    private FireWeatherDto latestFireWeather(UUID farmId) {
        record Row(LocalDate date, double tempC, double rhPct, double windKmh, double rain24Mm,
                   double ffmc, double dmc, double dc, double isi, double bui, double fwi, LocalDate chainStart) {
        }
        List<Row> rows = jdbc.query("""
                select weather_date, temp_c, rh_pct, wind_kmh, rain_24_mm,
                       ffmc, dmc, dc, isi, bui, fwi, chain_start
                from fire_weather_days
                where farm_id = ?
                order by weather_date desc
                limit 14""",
                (rs, i) -> new Row(
                        rs.getObject("weather_date", LocalDate.class),
                        rs.getDouble("temp_c"), rs.getDouble("rh_pct"), rs.getDouble("wind_kmh"),
                        rs.getDouble("rain_24_mm"), rs.getDouble("ffmc"), rs.getDouble("dmc"),
                        rs.getDouble("dc"), rs.getDouble("isi"), rs.getDouble("bui"),
                        rs.getDouble("fwi"), rs.getObject("chain_start", LocalDate.class)),
                farmId);
        if (rows.isEmpty()) return null;
        Row latest = rows.get(0);
        List<FireWeatherPointDto> history = new ArrayList<>(rows.size());
        for (int i = rows.size() - 1; i >= 0; i--) {
            history.add(new FireWeatherPointDto(rows.get(i).date(), rows.get(i).fwi()));
        }
        boolean settling = FireWeatherSyncService.isSettling(latest.chainStart(), latest.date());
        return new FireWeatherDto(latest.date(), latest.fwi(), latest.ffmc(), latest.dmc(), latest.dc(),
                latest.isi(), latest.bui(), latest.tempC(), latest.rhPct(), latest.windKmh(), latest.rain24Mm(),
                settling, history);
    }

    public List<PatrolDto> patrols(UUID farmId, int limit) {
        return jdbc.query(PATROLS + " order by p.started_at desc limit ?", patrol(), farmId,
                Math.max(1, Math.min(limit, 200)));
    }

    public PatrolDetailDto patrol(UUID farmId, UUID id) {
        PatrolDto patrol = jdbc.query(PATROLS + " and p.id = ?", patrol(), farmId, id).stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        Map<UUID, List<AttachmentRefDto>> photos = attachments.refs(farmId, "fire_stop");
        List<StopDto> stops = jdbc.query("select s.id, s.at, s.latitude, s.longitude, s.accuracy_m, s.answers, s.note,"
                        + " s.point_id, pt.name as point_name, pt.radius_m as point_radius_m, s.point_distance_m"
                        + " from fire_patrol_stops s left join fire_patrol_points pt on pt.id = s.point_id"
                        + " where s.patrol_id = ? order by s.at, s.id",
                (rs, i) -> {
                    UUID stop = rs.getObject("id", UUID.class);
                    Double accuracyM = number(rs.getBigDecimal("accuracy_m"));
                    UUID pointId = rs.getObject("point_id", UUID.class);
                    Double pointDistanceM = number(rs.getBigDecimal("point_distance_m"));
                    Boolean pointProven = pointId == null ? null
                            : PatrolPointService.isProven(pointDistanceM, rs.getInt("point_radius_m"), accuracyM);
                    return new StopDto(stop, rs.getObject("at", OffsetDateTime.class),
                            number(rs.getBigDecimal("latitude")), number(rs.getBigDecimal("longitude")),
                            accuracyM, read(rs.getString("answers")),
                            rs.getString("note"), photos.getOrDefault(stop, List.of()),
                            pointId, rs.getString("point_name"), pointDistanceM, pointProven);
                }, id);
        return new PatrolDetailDto(patrol, stops);
    }

    private RowMapper<PatrolDto> patrol() {
        return (rs, i) -> new PatrolDto(rs.getObject("id", UUID.class), rs.getObject("started_by", UUID.class),
                rs.getString("display_name"), rs.getObject("started_at", OffsetDateTime.class),
                rs.getObject("finished_at", OffsetDateTime.class), rs.getInt("stops"), rs.getBoolean("smoke"));
    }

    private static Double number(Number value) {
        return value == null ? null : value.doubleValue();
    }

    private Map<String, Boolean> read(String answers) {
        try {
            return json.readValue(answers, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
