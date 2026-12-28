package com.bumi.agropastura.horticulture;

import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.CalculationEngine;
import com.bumi.agropastura.engine.modules.flora.FloraHydroSolutionModule;
import com.bumi.agropastura.engine.modules.flora.FloraHydroSolutionModule.HydroInput;
import com.bumi.agropastura.engine.modules.flora.FloraHydroSolutionModule.HydroOutput;
import com.bumi.agropastura.horticulture.HorticultureDtos.HydroSolutionAdviceDto;
import com.bumi.agropastura.service.ModuleRunRecorder;
import com.bumi.agropastura.service.ModuleRunner;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/** Orchestrates flora.hydro_solution@1 advice and runs on existing 063 hort_cycles/readings. */
@Service
@RequiredArgsConstructor
public class HydroSolutionService implements ModuleRunner {

    private final ModuleRunRecorder recorder;
    private final CalculationEngine engine;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Override
    public String subjectType(String moduleKey) {
        return FloraHydroSolutionModule.KEY.equals(moduleKey) ? FloraHydroSolutionModule.SUBJECT : null;
    }

    @Override
    public ModuleRunRecorder.Outcome run(String key, UUID farmId, UUID cycleId, LocalDate date,
                                         String idempotencyKey, UUID requestedBy) {
        return recorder.run(
                new ModuleRunRecorder.Request(key, farmId, FloraHydroSolutionModule.SUBJECT, cycleId, date,
                        idempotencyKey, requestedBy, false),
                day -> prepare(farmId, cycleId, day));
    }

    public HydroSolutionAdviceDto advice(UUID farmId, UUID cycleId) {
        Map<String, Object> cycle = loadCycle(farmId, cycleId);
        String tz = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(tz)));
        HydroInput in = buildInput(farmId, cycleId, cycle, today, defaultConfig(), null);
        HydroOutput out = FloraHydroSolutionModule.compute(in);
        UUID latestRunId = jdbc.query(
                "select run_id from calculation_results where module_key = ? and subject_type = ? and subject_id = ?"
                        + " order by is_latest_accepted desc, period_start desc, created_at desc limit 1",
                (rs, i) -> rs.getObject(1, UUID.class),
                FloraHydroSolutionModule.KEY, FloraHydroSolutionModule.SUBJECT, cycleId)
                .stream().findFirst().orElse(null);

        return new HydroSolutionAdviceDto(
                cycleId, latestRunId, out.ec25MsCm(), out.targetEcMid(),
                out.stockAMl(), out.stockBMl(), out.drainReplaceL(),
                "drain_and_replace_constant_volume", out.phDirection(),
                in.daysSinceFlush(), in.flushIntervalDays(),
                out.flags(), out.incomplete(), out.missing(), true);
    }

    public ModuleRunRecorder.Outcome runToday(UUID farmId, UUID cycleId, UUID requestedBy) {
        loadCycle(farmId, cycleId);
        String tz = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(tz)));
        return run(FloraHydroSolutionModule.KEY, farmId, cycleId, today,
                "hydro:" + cycleId + ":" + today + ":" + clock.instant().toEpochMilli(), requestedBy);
    }

    private ModuleRunRecorder.Prepared prepare(UUID farmId, UUID cycleId, ModuleRunRecorder.Day day) {
        Map<String, Object> cycle = loadCycle(farmId, cycleId);
        HydroInput in = buildInput(farmId, cycleId, cycle, day.date(), day.config().getConfig(), day);
        day.ref("hort_cycle", cycleId, Map.of());
        if (cycle.get("growing_medium_version_id") instanceof UUID mvId) {
            day.ref("growing_medium_profile_version", mvId, Map.of());
        }
        return new ModuleRunRecorder.Prepared(
                new FloraHydroSolutionModule(in),
                new ModuleRunRecorder.AlertScope(null, false, false, false, Set.of(),
                        d -> d, code -> FloraHydroSolutionModule.SUBJECT + ":" + cycleId + ":" + code),
                null);
    }

    private HydroInput buildInput(UUID farmId, UUID cycleId, Map<String, Object> cycle, LocalDate asOf,
                                  Map<String, Object> cfg, ModuleRunRecorder.Day day) {
        List<Map<String, Object>> readings = jdbc.queryForList("""
                select id, ec_ms_cm, ph, water_temp_c, do_mg_l, solution_volume_l
                  from current_hort_nutrient_readings
                 where farm_id = ? and cycle_id = ?
                 order by observed_at desc, created_at desc
                 limit 1
                """, farmId, cycleId);
        Map<String, Object> r = readings.isEmpty() ? Map.of() : readings.get(0);
        if (day != null && r.get("id") instanceof UUID rid) {
            day.ref("hort_nutrient_reading", rid, Map.of());
        }

        List<Date> flushDates = jdbc.query(
                "select observed_at::date from current_hort_nutrient_readings"
                        + " where farm_id = ? and cycle_id = ? and reservoir_action in ('full_change', 'replace', 'flush')"
                        + " order by observed_at desc limit 1",
                (rs, i) -> rs.getDate(1), farmId, cycleId);
        LocalDate flushRef = !flushDates.isEmpty() && flushDates.get(0) != null
                ? flushDates.get(0).toLocalDate()
                : (cycle.get("transplanted_on") instanceof Date d ? d.toLocalDate()
                : (cycle.get("sown_on") instanceof Date s ? s.toLocalDate() : null));
        Integer daysSinceFlush = flushRef == null ? null : (int) Math.max(0, ChronoUnit.DAYS.between(flushRef, asOf));

        Double vol = num(r.get("solution_volume_l"));
        if (vol == null) vol = num(cycle.get("reservoir_capacity_l"));

        return new HydroInput(
                num(r.get("ec_ms_cm")),
                bool(cfg.get("ec_already_compensated"), true),
                numOr(cfg.get("temp_comp_alpha_per_c"), 0.02),
                num(r.get("water_temp_c")),
                num(r.get("ph")),
                num(r.get("do_mg_l")),
                vol,
                num(cycle.get("source_water_ec_ms_cm")),
                num(cycle.get("target_ec_min")),
                num(cycle.get("target_ec_max")),
                num(cycle.get("target_ph_min")),
                num(cycle.get("target_ph_max")),
                numOr(cfg.get("temp_max_c"), 26.0),
                numOr(cfg.get("do_min_mg_l"), 5.0),
                numOr(cfg.get("ab_ml_per_l_per_ms_cm"), 5.0),
                daysSinceFlush,
                cycle.get("flush_interval_days") instanceof Number n ? n.intValue() : null);
    }

    private Map<String, Object> loadCycle(UUID farmId, UUID cycleId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, growing_medium_version_id, sown_on, transplanted_on,
                       target_ec_min, target_ec_max, target_ph_min, target_ph_max,
                       reservoir_capacity_l, source_water_ec_ms_cm, flush_interval_days
                  from hort_cycles
                 where id = ? and farm_id = ?
                """, cycleId, farmId);
        if (rows.isEmpty()) throw new AccessDeniedException("access denied");
        return rows.get(0);
    }

    private static Map<String, Object> defaultConfig() {
        return Map.of(
                "ab_ml_per_l_per_ms_cm", 5.0,
                "temp_comp_alpha_per_c", 0.02,
                "do_min_mg_l", 5.0,
                "temp_max_c", 26.0,
                "ec_already_compensated", true);
    }

    private static Double num(Object v) {
        if (v instanceof BigDecimal bd) return bd.doubleValue();
        if (v instanceof Number n) return Double.isFinite(n.doubleValue()) ? n.doubleValue() : null;
        return null;
    }

    private static double numOr(Object v, double fallback) {
        Double d = num(v);
        return d == null ? fallback : d;
    }

    private static boolean bool(Object v, boolean fallback) {
        return v instanceof Boolean b ? b : fallback;
    }
}
