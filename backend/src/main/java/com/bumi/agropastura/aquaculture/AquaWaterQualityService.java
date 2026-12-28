package com.bumi.agropastura.aquaculture;

import com.bumi.agropastura.aquaculture.AquacultureDtos.WaterQualityAnalysisDto;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.CalculationEngine;
import com.bumi.agropastura.engine.modules.aqua.AquaWaterQualityModule;
import com.bumi.agropastura.engine.modules.aqua.AquaWaterQualityModule.WaterLimits;
import com.bumi.agropastura.engine.modules.aqua.AquaWaterQualityModule.WqInput;
import com.bumi.agropastura.engine.modules.aqua.AquaWaterQualityModule.WqOutput;
import com.bumi.agropastura.service.ModuleRunRecorder;
import com.bumi.agropastura.service.ModuleRunner;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/**
 * Orchestrates aqua.water_quality@1 runs and read-only analysis for water units.
 * Alert emission stays exclusively in {@link WaterLimitAlerts} (single alert path).
 */
@Service
@RequiredArgsConstructor
public class AquaWaterQualityService implements ModuleRunner {

    private static final int DEFAULT_FRESH_HOURS = 24;
    private static final double DEFAULT_WARN_RATIO = 0.90;

    private final ModuleRunRecorder recorder;
    private final CalculationEngine engine;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Override
    public String subjectType(String moduleKey) {
        return AquaWaterQualityModule.KEY.equals(moduleKey) ? AquaWaterQualityModule.SUBJECT : null;
    }

    @Override
    public ModuleRunRecorder.Outcome run(String key, UUID farmId, UUID waterUnitId, LocalDate date,
                                         String idempotencyKey, UUID requestedBy) {
        return recorder.run(
                new ModuleRunRecorder.Request(key, farmId, AquaWaterQualityModule.SUBJECT, waterUnitId, date,
                        idempotencyKey, requestedBy, false),
                day -> prepare(farmId, waterUnitId, day));
    }

    /** Computes current water-unit analysis with full Trace v2 (no alert writes). */
    public WaterQualityAnalysisDto analysis(UUID farmId, UUID waterUnitId) {
        requireUnit(farmId, waterUnitId);
        Instant now = clock.instant();
        WqInput input = buildInput(farmId, waterUnitId, now, DEFAULT_FRESH_HOURS, DEFAULT_WARN_RATIO, null);
        AquaWaterQualityModule mod = new AquaWaterQualityModule(input);
        CalculationContext ctx = engine.run(mod, mod.newContext());
        WqOutput out = AquaWaterQualityModule.evaluate(input);
        return new WaterQualityAnalysisDto(
                waterUnitId,
                OffsetDateTime.ofInstant(now, ZoneOffset.UTC),
                DEFAULT_FRESH_HOURS,
                input.tanMgL(),
                AquaWaterQualityModule.UNIT_TAN,
                out.effectiveNh3NMgL(),
                AquaWaterQualityModule.UNIT_NH3_N,
                out.emersonPKa(),
                out.emersonFraction(),
                out.nh3Source(),
                out.standingDensity(),
                input.limits() == null ? null : input.limits().maxStockingDensity(),
                input.limits() == null ? null : input.limits().stockingUnit(),
                out.flags(),
                out.incomplete(),
                out.missing(),
                true,
                ctx.traceV2().stream().map(t -> (Object) t).toList());
    }

    /** Triggers a persisted aqua.water_quality@1 run for today in the farm's timezone. */
    public ModuleRunRecorder.Outcome runToday(UUID farmId, UUID waterUnitId, UUID requestedBy) {
        requireUnit(farmId, waterUnitId);
        String tz = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(tz)));
        return run(AquaWaterQualityModule.KEY, farmId, waterUnitId, today,
                "aqua-wq:" + waterUnitId + ":" + today + ":" + clock.instant().toEpochMilli(), requestedBy);
    }

    private ModuleRunRecorder.Prepared prepare(UUID farmId, UUID waterUnitId, ModuleRunRecorder.Day day) {
        requireUnit(farmId, waterUnitId);
        Map<String, Object> cfg = day.config().getConfig();
        int freshHours = cfg.get("freshness_window_hours") instanceof Number n ? n.intValue() : DEFAULT_FRESH_HOURS;
        double warnRatio = cfg.get("overcrowding_warn_ratio") instanceof Number n ? n.doubleValue() : DEFAULT_WARN_RATIO;
        WqInput input = buildInput(farmId, waterUnitId, day.evalAt(), freshHours, warnRatio, day);
        day.provenance().put("nh3Basis", "NH3-N");
        day.provenance().put("freshnessWindowHours", freshHours);
        // raise=false: WaterLimitAlerts is the single alert path (prevents duplicate alerts).
        return new ModuleRunRecorder.Prepared(
                new AquaWaterQualityModule(input),
                new ModuleRunRecorder.AlertScope(null, false, false, false, Set.of(),
                        d -> d, code -> AquaWaterQualityModule.SUBJECT + ":" + waterUnitId + ":" + code),
                null);
    }

    private WqInput buildInput(UUID farmId, UUID waterUnitId, Instant evalAt,
                               int freshHours, double warnRatio, ModuleRunRecorder.Day day) {
        Timestamp cutoff = Timestamp.from(evalAt.minus(Duration.ofHours(freshHours)));

        List<Map<String, Object>> cohorts = jdbc.queryForList("""
                select c.id, c.aqua_profile_version_id, c.initial_count, c.initial_biomass_kg,
                       v.temp_min_c, v.temp_max_c, v.do_min_mg_l, v.ph_min, v.ph_max,
                       v.salinity_min_psu, v.salinity_max_psu, v.nh3_max_mg_l,
                       v.stocking_unit, v.max_stocking_density
                  from aqua_cohorts c
                  join aqua_profile_versions v on v.id = c.aqua_profile_version_id
                 where c.farm_id = ? and c.water_unit_id = ?
                   and c.status in ('active', 'quarantined')
                """, farmId, waterUnitId);

        boolean hasLive = !cohorts.isEmpty();
        BigDecimal tempMin = null, tempMax = null, doMin = null, phMin = null, phMax = null;
        BigDecimal salMin = null, salMax = null, nh3Max = null, maxDensity = null;
        String stockingUnit = null;
        BigDecimal totalCount = null, totalBiomass = null;

        for (Map<String, Object> c : cohorts) {
            if (day != null) {
                day.ref("aqua_cohort", (UUID) c.get("id"), Map.of());
                day.ref("aqua_profile_version", (UUID) c.get("aqua_profile_version_id"), Map.of());
            }
            tempMin = maxOf(tempMin, (BigDecimal) c.get("temp_min_c"));
            tempMax = minOf(tempMax, (BigDecimal) c.get("temp_max_c"));
            doMin = maxOf(doMin, (BigDecimal) c.get("do_min_mg_l"));
            phMin = maxOf(phMin, (BigDecimal) c.get("ph_min"));
            phMax = minOf(phMax, (BigDecimal) c.get("ph_max"));
            salMin = maxOf(salMin, (BigDecimal) c.get("salinity_min_psu"));
            salMax = minOf(salMax, (BigDecimal) c.get("salinity_max_psu"));
            nh3Max = minOf(nh3Max, (BigDecimal) c.get("nh3_max_mg_l"));
            if (stockingUnit == null) stockingUnit = (String) c.get("stocking_unit");
            maxDensity = minOf(maxDensity, (BigDecimal) c.get("max_stocking_density"));
            Object cnt = c.get("initial_count");
            if (cnt instanceof Number n) {
                BigDecimal b = BigDecimal.valueOf(n.longValue());
                totalCount = totalCount == null ? b : totalCount.add(b);
            }
            BigDecimal bio = (BigDecimal) c.get("initial_biomass_kg");
            if (bio != null) {
                totalBiomass = totalBiomass == null ? bio : totalBiomass.add(bio);
            }
        }

        WaterLimits limits = hasLive
                ? new WaterLimits(tempMin, tempMax, doMin, phMin, phMax, salMin, salMax, nh3Max, stockingUnit, maxDensity)
                : null;

        BigDecimal tempC = latestVal(farmId, waterUnitId, "temp_c", cutoff, evalAt, day);
        BigDecimal doMgL = latestVal(farmId, waterUnitId, "do_mg_l", cutoff, evalAt, day);
        BigDecimal ph = latestVal(farmId, waterUnitId, "ph", cutoff, evalAt, day);
        BigDecimal sal = latestVal(farmId, waterUnitId, "salinity_psu", cutoff, evalAt, day);
        BigDecimal directNh3 = latestVal(farmId, waterUnitId, "nh3_mg_l", cutoff, evalAt, day);

        // TAN must pair with simultaneous temp_c and ph from the exact same reading row.
        BigDecimal tan = null, tanTemp = null, tanPh = null;
        List<Map<String, Object>> tanRows = jdbc.queryForList("""
                select id, tan_mg_l, temp_c, ph from water_quality_readings
                 where farm_id = ? and water_unit_id = ? and is_current
                   and source <> 'simulated' and reading_at >= ? and reading_at <= ?
                   and tan_mg_l is not null
                 order by reading_at desc limit 1
                """, farmId, waterUnitId, cutoff, Timestamp.from(evalAt));
        if (!tanRows.isEmpty()) {
            Map<String, Object> tr = tanRows.get(0);
            tan = (BigDecimal) tr.get("tan_mg_l");
            tanTemp = (BigDecimal) tr.get("temp_c");
            tanPh = (BigDecimal) tr.get("ph");
            if (day != null) day.ref("water_quality_reading", (UUID) tr.get("id"), Map.of("metric", "tan_mg_l"));
        }

        Map<String, Object> unit = jdbc.queryForMap(
                "select volume_m3, area_m2, line_length_m from water_units where id = ? and farm_id = ?",
                waterUnitId, farmId);
        BigDecimal unitSize = stockingUnit == null ? null : switch (stockingUnit) {
            case "head_per_m3", "kg_per_m3" -> (BigDecimal) unit.get("volume_m3");
            case "head_per_m2", "kg_per_m2" -> (BigDecimal) unit.get("area_m2");
            default -> (BigDecimal) unit.get("line_length_m");
        };
        BigDecimal standing = stockingUnit == null ? null : switch (stockingUnit) {
            case "head_per_m3", "head_per_m2" -> totalCount;
            default -> totalBiomass;
        };

        return new WqInput(tempC, doMgL, ph, sal, directNh3, tan, tanTemp, tanPh,
                standing, unitSize, warnRatio, limits, hasLive);
    }

    private BigDecimal latestVal(UUID farmId, UUID unitId, String column, Timestamp cutoff, Instant evalAt,
                                 ModuleRunRecorder.Day day) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select id, " + column + " as v from water_quality_readings"
                        + " where farm_id = ? and water_unit_id = ? and is_current"
                        + " and source <> 'simulated' and reading_at >= ? and reading_at <= ?"
                        + " and " + column + " is not null"
                        + " order by reading_at desc limit 1",
                farmId, unitId, cutoff, Timestamp.from(evalAt));
        if (rows.isEmpty()) return null;
        if (day != null) day.ref("water_quality_reading", (UUID) rows.get(0).get("id"), Map.of("metric", column));
        return (BigDecimal) rows.get(0).get("v");
    }

    private void requireUnit(UUID farmId, UUID waterUnitId) {
        if (jdbc.queryForList("select 1 from water_units where id = ? and farm_id = ?", waterUnitId, farmId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
    }

    private static BigDecimal maxOf(BigDecimal a, BigDecimal b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.compareTo(b) >= 0 ? a : b;
    }

    private static BigDecimal minOf(BigDecimal a, BigDecimal b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.compareTo(b) <= 0 ? a : b;
    }
}
