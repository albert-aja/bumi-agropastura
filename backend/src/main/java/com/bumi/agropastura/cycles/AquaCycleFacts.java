package com.bumi.agropastura.cycles;

import com.bumi.agropastura.aquaculture.AquacultureDtos.CohortPerformanceDto;
import com.bumi.agropastura.aquaculture.CohortPerformanceService;
import com.bumi.agropastura.service.ConflictException;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/** Facts of a harvested pond cohort. */
@Component
@RequiredArgsConstructor
public class AquaCycleFacts implements CycleFactsSource {

    /** Pond records have no labour or equipment link, so neither is in the cost. */
    private static final Set<String> NOTES =
            new LinkedHashSet<>(java.util.List.of("labour_not_included", "equipment_not_included"));

    private final JdbcTemplate jdbc;
    private final CohortPerformanceService performance;

    private record Header(String status, String label, UUID profileId, UUID versionId, boolean usesFeed,
                          LocalDate start, LocalDate end) {}

    @Override
    public CycleType type() {
        return CycleType.AQUA_COHORT;
    }

    @Override
    public CycleFacts load(UUID farmId, UUID cohortId) {
        Header h = jdbc.query("select c.status, w.code || ' · ' || p.name as label, p.id as profile_id,"
                                + " v.id as version_id, p.uses_feed, c.start_date, c.end_date from aqua_cohorts c"
                                + " join water_units w on w.id = c.water_unit_id"
                                + " join aqua_profile_versions v on v.id = c.aqua_profile_version_id"
                                + " join aqua_profiles p on p.id = v.aqua_profile_id"
                                + " where c.farm_id = ? and c.id = ?",
                        (rs, i) -> new Header(rs.getString("status"), rs.getString("label"),
                                rs.getObject("profile_id", UUID.class), rs.getObject("version_id", UUID.class),
                                rs.getBoolean("uses_feed"), rs.getObject("start_date", LocalDate.class),
                                rs.getObject("end_date", LocalDate.class)),
                        farmId, cohortId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        if (!"harvested".equals(h.status())) {
            throw new ConflictException("the pond is not harvested; there is no result yet");
        }

        CohortPerformanceDto p = performance.performance(farmId, cohortId);
        Set<String> missing = new LinkedHashSet<>(p.missing());
        if (!h.usesFeed()) missing.add("not_fed");
        if (p.stockedKg() == null && h.usesFeed()) missing.add("no_stocked_weight");
        boolean harvested = Boolean.TRUE.equals(jdbc.queryForObject("select exists (select 1 from aqua_cohort_events e"
                        + " where e.cohort_id = ? and e.event_type in ('cutting_harvest', 'full_harvest')"
                        + " and not exists (select 1 from aqua_cohort_events n where n.corrects_event_id = e.id))",
                Boolean.class, cohortId));
        if (!harvested) {
            // closed by hand with nothing recorded: the empty totals are not a result
            missing.add("no_harvest");
        } else if (p.harvestedKg() == null) {
            missing.add("no_harvest_weight");
        }
        if (p.survivalPct() == null && !missing.contains("count_incomplete")) missing.add("no_stocked_count");

        return new CycleFacts(h.label(), "aqua", h.profileId(), h.versionId(), h.start(), h.end(),
                harvested ? p.harvestedKg() : null, harvested ? p.survivalPct() : null,
                harvested ? p.fcr() : null, missing, NOTES);
    }
}
