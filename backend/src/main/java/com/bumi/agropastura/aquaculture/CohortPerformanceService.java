package com.bumi.agropastura.aquaculture;

import com.bumi.agropastura.aquaculture.AquacultureDtos.CohortPerformanceDto;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/**
 * Computes non-financial cohort performance (survival, standing biomass, FCR) from append-only events.
 * Superseded events never count. Missing inputs never become zero, NaN or Infinity.
 * Zero money fields: operators may view this without finance access.
 */
@Service
@RequiredArgsConstructor
public class CohortPerformanceService {

    static final int OLD_SAMPLE_DAYS = 14;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public CohortPerformanceDto performance(UUID farmId, UUID cohortId) {
        List<CohortHeader> headers = jdbc.query(
                "select c.status, c.initial_count, c.initial_biomass_kg, p.uses_feed, v.target_fcr, f.timezone"
                        + " from aqua_cohorts c join farms f on f.id = c.farm_id"
                        + " join aqua_profile_versions v on v.id = c.aqua_profile_version_id"
                        + " join aqua_profiles p on p.id = v.aqua_profile_id"
                        + " where c.id = ? and c.farm_id = ?",
                (rs, i) -> new CohortHeader(
                        rs.getString("status"),
                        (Long) rs.getObject("initial_count"),
                        rs.getBigDecimal("initial_biomass_kg"),
                        rs.getBoolean("uses_feed"),
                        rs.getBigDecimal("target_fcr"),
                        ZoneId.of(rs.getString("timezone"))),
                cohortId, farmId);
        if (headers.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        CohortHeader c = headers.get(0);
        LocalDate today = LocalDate.now(clock.withZone(c.zone()));
        Set<String> missing = new LinkedHashSet<>();

        // 1. Stocked figures: use stocking events if any exist, otherwise cohort initial figures (never both).
        Map<String, Object> stocking = jdbc.queryForMap(
                "select count(*) as cnt, sum(e.count_qty) as total_count, sum(e.weight_kg) as total_kg"
                        + " from aqua_cohort_events e"
                        + " where e.cohort_id = ? and e.event_type = 'stocking'"
                        + " and not exists (select 1 from aqua_cohort_events n where n.corrects_event_id = e.id)",
                cohortId);
        boolean hasStockingEvents = ((Number) stocking.get("cnt")).longValue() > 0;
        Long stockedCount = hasStockingEvents
                ? toLong(stocking.get("total_count"))
                : c.initialCount();
        BigDecimal stockedKg = hasStockingEvents
                ? (BigDecimal) stocking.get("total_kg")
                : c.initialBiomassKg();

        // 2. Mortality
        Map<String, Object> deaths = jdbc.queryForMap(
                "select coalesce(sum(e.count_qty), 0) as total_count,"
                        + " count(*) filter (where e.count_qty is null) as no_count"
                        + " from aqua_cohort_events e"
                        + " where e.cohort_id = ? and e.event_type = 'mortality' and not e.voided"
                        + " and not exists (select 1 from aqua_cohort_events n where n.corrects_event_id = e.id)",
                cohortId);
        long deadCount = ((Number) deaths.get("total_count")).longValue();
        boolean deathCountIncomplete = ((Number) deaths.get("no_count")).longValue() > 0;

        // 3. Harvests (partial + full)
        Map<String, Object> harvests = jdbc.queryForMap(
                "select coalesce(sum(e.count_qty), 0) as total_count,"
                        + " count(*) filter (where e.count_qty is null) as no_count,"
                        + " coalesce(sum(e.weight_kg), 0) as total_kg,"
                        + " count(*) filter (where e.weight_kg is null) as no_weight"
                        + " from aqua_cohort_events e"
                        + " where e.cohort_id = ? and e.event_type in ('cutting_harvest', 'full_harvest')"
                        + " and not exists (select 1 from aqua_cohort_events n where n.corrects_event_id = e.id)",
                cohortId);
        long harvestedCount = ((Number) harvests.get("total_count")).longValue();
        boolean harvestCountIncomplete = ((Number) harvests.get("no_count")).longValue() > 0;
        BigDecimal harvestedKg = (BigDecimal) harvests.get("total_kg");
        boolean harvestWeightIncomplete = ((Number) harvests.get("no_weight")).longValue() > 0;

        // 4. Alive count and survival
        Long aliveCount = null;
        BigDecimal survivalPct = null;
        if (deathCountIncomplete || harvestCountIncomplete) {
            missing.add("count_incomplete");
        } else if (stockedCount != null) {
            long alive = stockedCount - deadCount - harvestedCount;
            aliveCount = Math.max(0L, alive);
            if (stockedCount > 0) {
                // after the full harvest the fish that lived are the harvested ones, not the ones left
                long survived = "harvested".equals(c.status()) ? harvestedCount : aliveCount;
                survivalPct = BigDecimal.valueOf(survived)
                        .multiply(HUNDRED)
                        .divide(BigDecimal.valueOf(stockedCount), 2, RoundingMode.HALF_UP);
            }
        }

        // 5. Latest non-superseded sample & standing weight
        List<Sample> samples = jdbc.query(
                "select e.avg_weight_g, (e.event_at at time zone ?)::date as sampled_on"
                        + " from aqua_cohort_events e"
                        + " where e.cohort_id = ? and e.event_type = 'sampling'"
                        + " and not exists (select 1 from aqua_cohort_events n where n.corrects_event_id = e.id)"
                        + " order by e.event_at desc, e.created_at desc limit 1",
                (rs, i) -> new Sample(rs.getBigDecimal("avg_weight_g"), toLocalDate(rs.getDate("sampled_on"))),
                c.zone().getId(), cohortId);
        LocalDate sampledOn = samples.isEmpty() ? null : samples.get(0).sampledOn();

        BigDecimal standingKg;
        if ("harvested".equals(c.status())) {
            standingKg = BigDecimal.ZERO;
        } else if (samples.isEmpty()) {
            standingKg = null;
            if (c.usesFeed()) {
                missing.add("no_sample");
            }
        } else {
            if (ChronoUnit.DAYS.between(sampledOn, today) > OLD_SAMPLE_DAYS) {
                missing.add("old_sample");
            }
            standingKg = aliveCount == null
                    ? null
                    : BigDecimal.valueOf(aliveCount)
                            .multiply(samples.get(0).avgWeightG())
                            .divide(THOUSAND, 3, RoundingMode.HALF_UP);
        }

        // 6. Feed & FCR (hidden / empty reason for bivalves and seaweed)
        if (!c.usesFeed()) {
            return new CohortPerformanceDto(
                    cohortId, stockedKg, null, harvestWeightIncomplete ? null : harvestedKg,
                    aliveCount, survivalPct, standingKg, sampledOn, null, null, List.of());
        }

        BigDecimal feedKg = jdbc.queryForObject(
                "select coalesce(sum(e.weight_kg), 0) from aqua_cohort_events e"
                        + " where e.cohort_id = ? and e.event_type = 'feeding'"
                        + " and not exists (select 1 from aqua_cohort_events n where n.corrects_event_id = e.id)",
                BigDecimal.class, cohortId);

        if (stockedKg == null) missing.add("no_stocked_weight");
        if (harvestWeightIncomplete) missing.add("no_harvest_weight");

        BigDecimal fcr = null;
        if (stockedKg != null && !harvestWeightIncomplete && standingKg != null) {
            BigDecimal gain = harvestedKg.add(standingKg).subtract(stockedKg);
            if (gain.signum() <= 0) {
                missing.add("no_gain");
            } else if (feedKg != null) {
                fcr = feedKg.divide(gain, 2, RoundingMode.HALF_UP);
            }
        }

        return new CohortPerformanceDto(
                cohortId, stockedKg, feedKg, harvestWeightIncomplete ? null : harvestedKg,
                aliveCount, survivalPct, standingKg, sampledOn, fcr, c.targetFcr(),
                new ArrayList<>(missing));
    }

    private record CohortHeader(String status, Long initialCount, BigDecimal initialBiomassKg,
                                boolean usesFeed, BigDecimal targetFcr, ZoneId zone) {}

    private record Sample(BigDecimal avgWeightG, LocalDate sampledOn) {}

    private static Long toLong(Object v) {
        return v == null ? null : ((Number) v).longValue();
    }

    private static LocalDate toLocalDate(Date d) {
        return d == null ? null : d.toLocalDate();
    }
}
