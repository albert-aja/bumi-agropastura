package com.bumi.agropastura.aquaculture;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import com.bumi.agropastura.service.AlertPlanApplier;
import com.bumi.agropastura.service.AlertService;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Water-unit alerts when the newest current reading (non-simulated, within 24 hours) for a metric
 * falls outside the strictest band across all live cohorts (active or quarantined) in the unit.
 * Advisory only; missing metrics never clear an open alert.
 */
@Component
@RequiredArgsConstructor
public class WaterLimitAlerts {

    public static final String CODE = "AQUA_WATER_LIMIT";
    private static final Duration FRESH_WINDOW = Duration.ofHours(24);

    private record MetricDef(String column, String minColumn, String maxColumn, String label) {}

    private static final List<MetricDef> METRICS = List.of(
            new MetricDef("temp_c", "temp_min_c", "temp_max_c", "temperature (°C)"),
            new MetricDef("do_mg_l", "do_min_mg_l", null, "dissolved oxygen (mg/L)"),
            new MetricDef("ph", "ph_min", "ph_max", "pH"),
            new MetricDef("salinity_psu", "salinity_min_psu", "salinity_max_psu", "salinity (psu)"),
            new MetricDef("nh3_mg_l", null, "nh3_max_mg_l", "ammonia NH3 (mg/L)"));

    private final JdbcTemplate jdbc;
    private final AnomalyAlertMapper alerts;
    private final AlertService alertService;
    private final AlertPlanApplier applier;
    private final Clock clock;

    /** Called inside the same transaction as reading, status, event or profile-move writes. */
    public void check(UUID farmId, UUID waterUnitId) {
        String unitCode = jdbc.queryForObject(
                "select code from water_units where id = ? and farm_id = ?", String.class, waterUnitId, farmId);
        String zoneId = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        Instant now = clock.instant();
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(zoneId)));
        Timestamp cutoff = Timestamp.from(now.minus(FRESH_WINDOW));

        List<String> cohortCodes = jdbc.queryForList(
                "select code from aqua_cohorts where farm_id = ? and water_unit_id = ?"
                        + " and status in ('active', 'quarantined') order by code",
                String.class, farmId, waterUnitId);

        for (MetricDef m : METRICS) {
            String dedupKey = farmId + ":" + CODE + ":" + waterUnitId + ":" + m.column();
            AnomalyAlert live = alerts.selectOne(new LambdaQueryWrapper<AnomalyAlert>()
                    .eq(AnomalyAlert::getDedupKey, dedupKey)
                    .in(AnomalyAlert::getStatus, AlertLifecycle.OPEN, AlertLifecycle.ACKNOWLEDGED));

            if (cohortCodes.isEmpty()) {
                resolveIfOpen(farmId, today, dedupKey, live);
                continue;
            }

            BigDecimal min = m.minColumn() == null ? null : jdbc.queryForObject(
                    "select max(v." + m.minColumn() + ") from aqua_cohorts c"
                            + " join aqua_profile_versions v on v.id = c.aqua_profile_version_id"
                            + " where c.farm_id = ? and c.water_unit_id = ?"
                            + " and c.status in ('active', 'quarantined')",
                    BigDecimal.class, farmId, waterUnitId);
            BigDecimal max = m.maxColumn() == null ? null : jdbc.queryForObject(
                    "select min(v." + m.maxColumn() + ") from aqua_cohorts c"
                            + " join aqua_profile_versions v on v.id = c.aqua_profile_version_id"
                            + " where c.farm_id = ? and c.water_unit_id = ?"
                            + " and c.status in ('active', 'quarantined')",
                    BigDecimal.class, farmId, waterUnitId);

            if (min == null && max == null) {
                resolveIfOpen(farmId, today, dedupKey, live);
                continue;
            }

            List<ReadingPoint> latest = jdbc.query(
                    "select " + m.column() + ", reading_at from water_quality_readings"
                            + " where farm_id = ? and water_unit_id = ? and is_current"
                            + " and source <> 'simulated' and reading_at >= ?"
                            + " and " + m.column() + " is not null"
                            + " order by reading_at desc limit 1",
                    (rs, i) -> new ReadingPoint(rs.getBigDecimal(1), rs.getTimestamp(2).toInstant()),
                    farmId, waterUnitId, cutoff);

            if (latest.isEmpty()) {
                // No fresh reading for this metric: keep any open alert open.
                continue;
            }

            ReadingPoint point = latest.get(0);
            boolean below = min != null && point.value().compareTo(min) < 0;
            boolean above = max != null && point.value().compareTo(max) > 0;

            if (!below && !above) {
                resolveIfOpen(farmId, today, dedupKey, live);
                continue;
            }

            Map<String, Object> details = new LinkedHashMap<>();
            details.put("waterUnitId", waterUnitId.toString());
            details.put("unitCode", unitCode);
            details.put("metric", m.column());
            details.put("value", point.value());
            details.put("min", min);
            details.put("max", max);
            details.put("readingAt", point.readingAt().toString());
            details.put("cohortCodes", cohortCodes);

            String boundText = below ? "below minimum " + min : "above maximum " + max;
            String message = "Water unit " + unitCode + " " + m.label() + " is "
                    + point.value().toPlainString() + " (" + boundText + ")";
            alertService.raiseSystemAlert(farmId, null, dedupKey, CODE, AlertDraft.WARNING, message, details, today);
        }
    }

    private void resolveIfOpen(UUID farmId, LocalDate today, String dedupKey, AnomalyAlert live) {
        if (live == null) return;
        List<AlertLifecycle.LiveAlert> current = List.of(
                new AlertLifecycle.LiveAlert(live.getId(), CODE, live.getSeverity(), live.getStatus()));
        applier.apply(farmId, null, today, null, AlertLifecycle.plan(current, List.of(), true), code -> dedupKey);
    }

    private record ReadingPoint(BigDecimal value, Instant readingAt) {}
}
