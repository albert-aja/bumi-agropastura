package com.bumi.agropastura.aquaculture;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The one rule that compares a pond's latest readings with the strictest limits of its live cohorts. Only
 * current, non-simulated readings from the last 24 hours count, each measurement taken from the newest reading
 * that has it.
 */
@Service
@RequiredArgsConstructor
public class PondWaterStatusService {

    public static final Duration FRESH_WINDOW = Duration.ofHours(24);

    private final JdbcTemplate jdbc;
    private final Clock clock;

    /**
     * @param unsafe    oxygen or temperature outside its limits; pH and salinity do not set it
     * @param reasons   {@code DO_LOW}, {@code TEMP_OUT_OF_BAND}, {@code PH_OUT_OF_BAND},
     *                  {@code SALINITY_OUT_OF_BAND}
     * @param readingAt time of the newest reading behind a reason; null when there is none
     */
    public record PondWaterStatus(boolean unsafe, List<String> reasons, OffsetDateTime readingAt) {
        static final PondWaterStatus NORMAL = new PondWaterStatus(false, List.of(), null);
    }

    private record Metric(String reason, String column, String minColumn, String maxColumn) {}

    private static final List<Metric> METRICS = List.of(
            new Metric("DO_LOW", "do_mg_l", "do_min_mg_l", null),
            new Metric("TEMP_OUT_OF_BAND", "temp_c", "temp_min_c", "temp_max_c"),
            new Metric("PH_OUT_OF_BAND", "ph", "ph_min", "ph_max"),
            new Metric("SALINITY_OUT_OF_BAND", "salinity_psu", "salinity_min_psu", "salinity_max_psu"));

    public PondWaterStatus status(UUID farmId, UUID waterUnitId) {
        return statuses(farmId, waterUnitId, clock.instant()).getOrDefault(waterUnitId, PondWaterStatus.NORMAL);
    }

    /** The status of every pond of the farm with a reason to check it, in two queries. */
    public Map<UUID, PondWaterStatus> statuses(UUID farmId, Instant now) {
        return statuses(farmId, null, now);
    }

    private Map<UUID, PondWaterStatus> statuses(UUID farmId, UUID waterUnitId, Instant now) {
        List<Object> args = new ArrayList<>(List.of(farmId));
        if (waterUnitId != null) args.add(waterUnitId);

        StringBuilder limitSql = new StringBuilder("select c.water_unit_id");
        for (Metric m : METRICS) {
            limitSql.append(", max(v.").append(m.minColumn()).append(") as ").append(m.minColumn());
            if (m.maxColumn() != null) {
                limitSql.append(", min(v.").append(m.maxColumn()).append(") as ").append(m.maxColumn());
            }
        }
        limitSql.append(" from aqua_cohorts c join aqua_profile_versions v on v.id = c.aqua_profile_version_id"
                        + " where c.farm_id = ? and c.status in ('active', 'quarantined')")
                .append(waterUnitId == null ? "" : " and c.water_unit_id = ?")
                .append(" group by c.water_unit_id");
        Map<UUID, Map<String, Object>> limits = new LinkedHashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(limitSql.toString(), args.toArray())) {
            limits.put((UUID) row.get("water_unit_id"), row);
        }
        if (limits.isEmpty()) return Map.of();

        args.add(Timestamp.from(now.minus(FRESH_WINDOW)));
        // Newest first, so the first value seen for a pond and measurement is the one that counts.
        Map<String, Boolean> seen = new HashMap<>();
        Map<UUID, List<String>> reasons = new HashMap<>();
        Map<UUID, OffsetDateTime> readingAt = new HashMap<>();
        jdbc.query("select water_unit_id, reading_at, temp_c, do_mg_l, ph, salinity_psu from water_quality_readings"
                        + " where farm_id = ?" + (waterUnitId == null ? "" : " and water_unit_id = ?")
                        + " and is_current and source <> 'simulated' and reading_at >= ?"
                        + " order by reading_at desc",
                rs -> {
                    UUID unit = rs.getObject("water_unit_id", UUID.class);
                    Map<String, Object> limit = limits.get(unit);
                    if (limit == null) return;
                    for (Metric m : METRICS) {
                        BigDecimal value = rs.getBigDecimal(m.column());
                        if (value == null || seen.putIfAbsent(unit + m.column(), true) != null) continue;
                        BigDecimal min = (BigDecimal) limit.get(m.minColumn());
                        BigDecimal max = m.maxColumn() == null ? null : (BigDecimal) limit.get(m.maxColumn());
                        if ((min != null && value.compareTo(min) < 0) || (max != null && value.compareTo(max) > 0)) {
                            reasons.computeIfAbsent(unit, k -> new ArrayList<>()).add(m.reason());
                            readingAt.putIfAbsent(unit,
                                    rs.getTimestamp("reading_at").toInstant().atOffset(ZoneOffset.UTC));
                        }
                    }
                },
                args.toArray());

        Map<UUID, PondWaterStatus> out = new LinkedHashMap<>();
        for (UUID unit : limits.keySet()) {
            List<String> found = reasons.get(unit);
            if (found == null) continue;
            List<String> ordered = METRICS.stream().map(Metric::reason).filter(found::contains).toList();
            out.put(unit, new PondWaterStatus(
                    ordered.contains("DO_LOW") || ordered.contains("TEMP_OUT_OF_BAND"), ordered,
                    readingAt.get(unit)));
        }
        return out;
    }
}
