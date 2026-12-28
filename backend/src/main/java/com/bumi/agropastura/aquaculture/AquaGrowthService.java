package com.bumi.agropastura.aquaculture;

import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaGrowthDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.CohortPerformanceDto;
import com.bumi.agropastura.engine.modules.aqua.AquaGrowthModule;
import com.bumi.agropastura.engine.modules.aqua.AquaGrowthModule.GrowthConfig;
import com.bumi.agropastura.engine.modules.aqua.AquaGrowthModule.GrowthInput;
import com.bumi.agropastura.engine.modules.aqua.AquaGrowthModule.GrowthOutput;
import com.bumi.agropastura.service.ModuleConfigService;
import com.bumi.agropastura.service.ModuleRunRecorder;
import com.bumi.agropastura.service.ModuleRunner;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/**
 * Inputs, orchestration and read side of aqua.growth@1.
 * Run, result and same-day supersession are handled by ModuleRunRecorder.
 * Estimates are advisory only and never enter Task 6 FCR.
 */
@Service
@RequiredArgsConstructor
public class AquaGrowthService implements ModuleRunner {

    private static final Duration FRESH_WINDOW = Duration.ofHours(24);

    private final ModuleRunRecorder recorder;
    private final ModuleConfigService modules;
    private final CohortPerformanceService performanceService;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    @Override
    public String subjectType(String moduleKey) {
        return AquaGrowthModule.KEY.equals(moduleKey) ? AquaGrowthModule.SUBJECT : null;
    }

    @Override
    public ModuleRunRecorder.Outcome run(String key, UUID farmId, UUID cohortId, LocalDate date,
                                         String idempotencyKey, UUID requestedBy) {
        return recorder.run(
                new ModuleRunRecorder.Request(key, farmId, AquaGrowthModule.SUBJECT, cohortId, date,
                        idempotencyKey, requestedBy, false),
                day -> prepare(farmId, cohortId, day));
    }

    /** Returns the live growth estimate & feed advice for a cohort as of today in the farm's timezone. */
    public AquaGrowthDto growth(UUID farmId, UUID cohortId) {
        CohortHeader c = loadCohort(farmId, cohortId);
        LocalDate today = LocalDate.now(clock.withZone(c.zone()));
        ConfigRow cfg = loadConfig(c.orgId(), today);
        GrowthConfig config = GrowthConfig.from(cfg.config());
        boolean placeholder = cfg.notes() != null && cfg.notes().toUpperCase().contains("PLACEHOLDER");

        GrowthInput input = buildInput(farmId, cohortId, c, today, config);
        GrowthOutput out = AquaGrowthModule.compute(input);
        return new AquaGrowthDto(
                cohortId, today, input.sampledOn(),
                out.estimatedAvgWeightG(), out.estimatedBiomassKg(), out.feedAdviceKg(), out.feedStockDays(),
                true, placeholder, cfg.notes(), out.missing());
    }

    private ModuleRunRecorder.Prepared prepare(UUID farmId, UUID cohortId, ModuleRunRecorder.Day day) {
        CohortHeader c = loadCohort(farmId, cohortId);
        GrowthConfig config = GrowthConfig.from(day.config().getConfig());
        GrowthInput input = buildInput(farmId, cohortId, c, day.date(), config);
        day.provenance().put("profileCode", c.profileCode());
        day.provenance().put("cohortCode", c.cohortCode());
        return new ModuleRunRecorder.Prepared(
                new AquaGrowthModule(input),
                new ModuleRunRecorder.AlertScope(null, false, false, false, Set.of(),
                        d -> d, code -> AquaGrowthModule.SUBJECT + ":" + cohortId + ":" + code),
                null);
    }

    private GrowthInput buildInput(UUID farmId, UUID cohortId, CohortHeader c, LocalDate asOfDate,
                                   GrowthConfig config) {
        if (!c.usesFeed()) {
            return new GrowthInput(c.profileCode(), false, asOfDate, null, null, null,
                    false, null, false, config);
        }
        CohortPerformanceDto perf = performanceService.performance(farmId, cohortId);
        BigDecimal sampleAvgWeightG = latestSampleAvgWeightG(cohortId, c.zone());
        boolean waterUnsafe = isWaterUnsafe(farmId, c.waterUnitId());
        boolean invEnabled = modules.isEnabled(c.orgId(), "inventory");
        BigDecimal availableFeedKg = invEnabled ? availableUnheldFeedKg(farmId) : null;

        return new GrowthInput(
                c.profileCode(), true, asOfDate, perf.sampledOn(), sampleAvgWeightG,
                perf.aliveCount(), waterUnsafe, availableFeedKg, invEnabled, config);
    }

    private BigDecimal latestSampleAvgWeightG(UUID cohortId, ZoneId zone) {
        List<BigDecimal> rows = jdbc.queryForList(
                "select e.avg_weight_g from aqua_cohort_events e"
                        + " where e.cohort_id = ? and e.event_type = 'sampling'"
                        + " and not exists (select 1 from aqua_cohort_events n where n.corrects_event_id = e.id)"
                        + " order by e.event_at desc, e.created_at desc limit 1",
                BigDecimal.class, cohortId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** True if the newest current non-simulated DO or temperature reading within 24h is outside the strictest band. */
    private boolean isWaterUnsafe(UUID farmId, UUID waterUnitId) {
        Timestamp cutoff = Timestamp.from(clock.instant().minus(FRESH_WINDOW));

        BigDecimal doMin = jdbc.queryForObject(
                "select max(v.do_min_mg_l) from aqua_cohorts c"
                        + " join aqua_profile_versions v on v.id = c.aqua_profile_version_id"
                        + " where c.farm_id = ? and c.water_unit_id = ?"
                        + " and c.status in ('active', 'quarantined')",
                BigDecimal.class, farmId, waterUnitId);
        if (doMin != null) {
            List<BigDecimal> latestDo = jdbc.queryForList(
                    "select do_mg_l from water_quality_readings"
                            + " where farm_id = ? and water_unit_id = ? and is_current"
                            + " and source <> 'simulated' and reading_at >= ? and do_mg_l is not null"
                            + " order by reading_at desc limit 1",
                    BigDecimal.class, farmId, waterUnitId, cutoff);
            if (!latestDo.isEmpty() && latestDo.get(0).compareTo(doMin) < 0) return true;
        }

        BigDecimal tempMin = jdbc.queryForObject(
                "select max(v.temp_min_c) from aqua_cohorts c"
                        + " join aqua_profile_versions v on v.id = c.aqua_profile_version_id"
                        + " where c.farm_id = ? and c.water_unit_id = ?"
                        + " and c.status in ('active', 'quarantined')",
                BigDecimal.class, farmId, waterUnitId);
        BigDecimal tempMax = jdbc.queryForObject(
                "select min(v.temp_max_c) from aqua_cohorts c"
                        + " join aqua_profile_versions v on v.id = c.aqua_profile_version_id"
                        + " where c.farm_id = ? and c.water_unit_id = ?"
                        + " and c.status in ('active', 'quarantined')",
                BigDecimal.class, farmId, waterUnitId);
        if (tempMin != null || tempMax != null) {
            List<BigDecimal> latestTemp = jdbc.queryForList(
                    "select temp_c from water_quality_readings"
                            + " where farm_id = ? and water_unit_id = ? and is_current"
                            + " and source <> 'simulated' and reading_at >= ? and temp_c is not null"
                            + " order by reading_at desc limit 1",
                    BigDecimal.class, farmId, waterUnitId, cutoff);
            if (!latestTemp.isEmpty()) {
                BigDecimal t = latestTemp.get(0);
                if (tempMin != null && t.compareTo(tempMin) < 0) return true;
                if (tempMax != null && t.compareTo(tempMax) > 0) return true;
            }
        }
        return false;
    }

    /** Available feed stock (kg) excluding any lot currently under hold. */
    private BigDecimal availableUnheldFeedKg(UUID farmId) {
        return jdbc.queryForObject("""
                select coalesce(sum(l.quantity), 0)
                  from inv_ledger l
                  join inv_items i on i.id = l.item_id
                 where l.farm_id = ?
                   and i.category = 'feed'
                   and i.uom_code = 'kg'
                   and inv_lot_block_reason(l.lot_id) is null
                """, BigDecimal.class, farmId);
    }

    private CohortHeader loadCohort(UUID farmId, UUID cohortId) {
        List<CohortHeader> rows = jdbc.query(
                "select f.organization_id, c.code, c.water_unit_id, p.code as profile_code, p.uses_feed, f.timezone"
                        + " from aqua_cohorts c join farms f on f.id = c.farm_id"
                        + " join aqua_profile_versions v on v.id = c.aqua_profile_version_id"
                        + " join aqua_profiles p on p.id = v.aqua_profile_id"
                        + " where c.id = ? and c.farm_id = ?",
                (rs, i) -> new CohortHeader(
                        rs.getObject("organization_id", UUID.class),
                        rs.getString("code"),
                        rs.getObject("water_unit_id", UUID.class),
                        rs.getString("profile_code"),
                        rs.getBoolean("uses_feed"),
                        ZoneId.of(rs.getString("timezone"))),
                cohortId, farmId);
        if (rows.isEmpty()) throw new AccessDeniedException("access denied");
        return rows.get(0);
    }

    @SuppressWarnings("unchecked")
    private ConfigRow loadConfig(UUID orgId, LocalDate today) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select config::text as cfg, notes from calc_config_versions"
                        + " where module = ? and module_version = 1"
                        + " and (organization_id = ? or organization_id is null)"
                        + " and effective_from <= ?"
                        + " order by (organization_id is not null) desc, effective_from desc, version desc limit 1",
                AquaGrowthModule.KEY, orgId, Date.valueOf(today));
        if (rows.isEmpty()) {
            return new ConfigRow(Map.of("profiles", Map.of()), "no config");
        }
        try {
            Map<String, Object> parsed = json.readValue(String.valueOf(rows.get(0).get("cfg")), Map.class);
            return new ConfigRow(parsed, (String) rows.get(0).get("notes"));
        } catch (Exception e) {
            throw new IllegalStateException("failed to parse aqua.growth config", e);
        }
    }

    private record CohortHeader(UUID orgId, String cohortCode, UUID waterUnitId, String profileCode,
                                boolean usesFeed, ZoneId zone) {}

    private record ConfigRow(Map<String, Object> config, String notes) {}
}
