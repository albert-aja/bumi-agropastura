package com.bumi.agropastura.aquaculture;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns completed hourly telemetry_features rows for a water_unit into revisioned
 * water_quality_readings rows with source 'iot_sensor' and triggers WaterLimitAlerts.check.
 * Never overwrites manual/lab readings at the same timestamp, and writes nothing for empty hours.
 * NH3 stays manual/lab only.
 */
@Service
@RequiredArgsConstructor
public class ProbeReadings {

    private final JdbcTemplate jdbc;
    private final WaterLimitAlerts waterLimitAlerts;

    @Transactional
    public void fromHour(UUID farmId, UUID waterUnitId, OffsetDateTime hourStart) {
        Timestamp at = Timestamp.from(hourStart.toInstant());
        Map<String, BigDecimal> means = new HashMap<>();
        jdbc.query(
                "select channel, mean_value from telemetry_features"
                        + " where farm_id = ? and subject_type = 'water_unit' and subject_id = ?"
                        + " and period_type = 'hour' and period_start = ? and is_current"
                        + " and quality = 'measured' and mean_value is not null"
                        + " and channel in ('temp_c', 'do_mg_l', 'ph', 'salinity_psu')",
                rs -> {
                    means.put(rs.getString("channel"), rs.getBigDecimal("mean_value"));
                },
                farmId, waterUnitId, at);

        if (means.isEmpty()) {
            return;
        }

        BigDecimal tempC = means.get("temp_c");
        BigDecimal doMgL = means.get("do_mg_l");
        BigDecimal ph = means.get("ph");
        BigDecimal salinityPsu = means.get("salinity_psu");

        // Lock the water unit so concurrent aggregations do not race on revision numbers.
        List<UUID> exists = jdbc.queryForList(
                "select id from water_units where id = ? and farm_id = ? for update",
                UUID.class, waterUnitId, farmId);
        if (exists.isEmpty()) {
            return;
        }

        List<Map<String, Object>> current = jdbc.queryForList(
                "select source, temp_c, do_mg_l, ph, salinity_psu from water_quality_readings"
                        + " where water_unit_id = ? and reading_at = ? and is_current",
                waterUnitId, at);
        if (!current.isEmpty()) {
            Map<String, Object> cur = current.get(0);
            if (!"iot_sensor".equals(cur.get("source"))) {
                // Keep manual, lab, imported or simulated readings untouched.
                return;
            }
            if (same(tempC, (BigDecimal) cur.get("temp_c"))
                    && same(doMgL, (BigDecimal) cur.get("do_mg_l"))
                    && same(ph, (BigDecimal) cur.get("ph"))
                    && same(salinityPsu, (BigDecimal) cur.get("salinity_psu"))) {
                return;
            }
        }

        Integer last = jdbc.queryForObject(
                "select max(revision) from water_quality_readings where water_unit_id = ? and reading_at = ?",
                Integer.class, waterUnitId, at);
        jdbc.update("update water_quality_readings set is_current = false"
                        + " where water_unit_id = ? and reading_at = ? and is_current",
                waterUnitId, at);
        jdbc.update("insert into water_quality_readings (farm_id, water_unit_id, reading_at,"
                        + " temp_c, do_mg_l, ph, salinity_psu, nh3_mg_l, source, quality, revision, recorded_by)"
                        + " values (?,?,?,?,?,?,?,null,'iot_sensor','measured',?,null)",
                farmId, waterUnitId, at, tempC, doMgL, ph, salinityPsu, last == null ? 1 : last + 1);

        waterLimitAlerts.check(farmId, waterUnitId);
    }

    private static boolean same(BigDecimal a, BigDecimal b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        return a.compareTo(b) == 0;
    }
}
