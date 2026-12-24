package com.bumi.agropastura.iot;

import com.bumi.agropastura.dto.IotDtos.*;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryHealthModule;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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
public class DeviceHealthService {

    private static final Duration SERIES_WINDOW = Duration.ofDays(7);
    private static final String SERVICE_DUE = "BATTERY_SERVICE_DUE";

    private final DeviceService devices;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    private record Health(Boolean stale, Double runwayDays, Double slope, OffsetDateTime evaluatedAt,
                          List<String> alertCodes) {}

    private static final Health NONE = new Health(null, null, null, null, null);

    @Transactional(readOnly = true)
    public List<DeviceHealthDto> list(UUID farmId) {
        List<DeviceDto> active = devices.listActive(farmId);
        Map<UUID, Health> results = latestResults(farmId);
        Map<UUID, List<BatteryHourDto>> series = batterySeries(farmId);
        return active.stream().map(d -> {
            Health h = results.getOrDefault(d.id(), NONE);
            return new DeviceHealthDto(d.id(), d.serial(), d.typeCode(), d.attachment(), d.lastSeenAt(),
                    d.lastBatteryV(), d.simulated(), h.stale(), h.runwayDays(), h.slope(), h.evaluatedAt(),
                    h.alertCodes(), h.alertCodes() != null && h.alertCodes().contains(SERVICE_DUE),
                    series.getOrDefault(d.id(), List.of()));
        }).toList();
    }

    /** Latest by period, then creation, accepted or not: a device without battery data yields 'incomplete'. */
    private Map<UUID, Health> latestResults(UUID farmId) {
        Map<UUID, Health> out = new HashMap<>();
        jdbc.query("""
                select distinct on (subject_id) subject_id, outputs::text as outputs, flags::text as flags
                from calculation_results
                where farm_id = ? and module_key = ? and subject_type = 'device'
                  and subject_id in (select id from devices where farm_id = ? and status <> 'retired')
                order by subject_id, period_start desc, created_at desc""", rs -> {
            out.put(rs.getObject("subject_id", UUID.class), health(rs.getString("outputs"), rs.getString("flags")));
        }, farmId, TelemetryHealthModule.KEY, farmId);
        return out;
    }

    private Health health(String outputsJson, String flagsJson) {
        try {
            JsonNode o = json.readTree(outputsJson);
            JsonNode codes = json.readTree(flagsJson).path("alertCodes");
            List<String> alertCodes = new ArrayList<>();
            codes.forEach(c -> alertCodes.add(c.asText()));
            return new Health(
                    o.hasNonNull("stale") ? o.get("stale").asBoolean() : null,
                    o.hasNonNull("batteryRunwayDays") ? o.get("batteryRunwayDays").asDouble() : null,
                    o.hasNonNull("batterySlopeVPerDay") ? o.get("batterySlopeVPerDay").asDouble() : null,
                    o.hasNonNull("evaluatedAt") ? OffsetDateTime.parse(o.get("evaluatedAt").asText()) : null,
                    alertCodes);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("unreadable calculation result", e);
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
