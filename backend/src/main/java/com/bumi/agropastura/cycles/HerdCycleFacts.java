package com.bumi.agropastura.cycles;

import com.bumi.agropastura.livestock.LivestockDtos.PerformanceDto;
import com.bumi.agropastura.livestock.LivestockService;
import com.bumi.agropastura.service.ConflictException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/** Facts of a closed flock or herd. */
@Component
@RequiredArgsConstructor
public class HerdCycleFacts implements CycleFactsSource {

    private final JdbcTemplate jdbc;
    private final LivestockService livestock;

    private record Header(String label, LocalDate placedOn, LocalDate closedOn, BigDecimal soldWeightKg,
                          int initialHead) {}

    private record Heads(int incoming, int dead, int sold) {}

    private record Profile(UUID profileId, UUID versionId) {}

    @Override
    public CycleType type() {
        return CycleType.HERD;
    }

    @Override
    public CycleFacts load(UUID farmId, UUID groupId) {
        Header h = jdbc.query("select code || ' · ' || name as label, placed_on, closed_on, sold_weight_kg,"
                                + " initial_head from animal_groups where farm_id = ? and id = ?",
                        (rs, i) -> new Header(rs.getString("label"), rs.getObject("placed_on", LocalDate.class),
                                rs.getObject("closed_on", LocalDate.class), rs.getBigDecimal("sold_weight_kg"),
                                rs.getInt("initial_head")),
                        farmId, groupId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        if (h.closedOn() == null) {
            throw new ConflictException("the flock is not closed; there is no result yet");
        }

        // heads lost on a trip left as a transfer out; an adjustment that points at a death takes that death back
        Heads heads = jdbc.queryForObject("select"
                        + " coalesce(sum(e.head) filter (where e.event_type in ('birth', 'purchase', 'transfer_in')),"
                        + " 0) as incoming,"
                        + " coalesce(sum(e.head) filter (where e.event_type = 'mortality'), 0)"
                        + " + coalesce(sum(case when e.event_type = 'transfer_out' and e.trip_id is not null then"
                        + " case when e.animal_id is null then (select h.lost from lvs_trip_heads h"
                        + " where h.trip_id = e.trip_id and h.group_id = e.group_id)"
                        + " else (select count(*) from lvs_trip_animals a where a.trip_id = e.trip_id"
                        + " and a.animal_id = e.animal_id and a.outcome = 'died') end end), 0)"
                        + " - coalesce(sum(e.head) filter (where e.event_type = 'adjustment'"
                        + " and r.event_type in ('mortality', 'transfer_out')), 0) as dead,"
                        + " coalesce(sum(e.head) filter (where e.event_type = 'sale' or e.product = 'live_animal'),"
                        + " 0) as sold"
                        + " from livestock_events e left join livestock_events r on r.id = e.reference_id"
                        + " where e.farm_id = ? and e.group_id = ?",
                (rs, i) -> new Heads(rs.getInt("incoming"), rs.getInt("dead"), rs.getInt("sold")),
                farmId, groupId);
        PerformanceDto p = livestock.performance(farmId, groupId);

        Set<String> missing = new LinkedHashSet<>();
        Set<String> notes = new LinkedHashSet<>(List.of("labour_not_included", "equipment_not_included"));

        BigDecimal yield = h.soldWeightKg();
        if (yield == null) {
            if (heads.sold() == 0) {
                missing.add("no_sale");
            } else if (p.lastAvgKg() == null) {
                missing.add("no_sale_weight");
            } else {
                yield = p.lastAvgKg().multiply(BigDecimal.valueOf(heads.sold()));
                notes.add("yield_estimated");
            }
        }

        BigDecimal survival = null;
        int stocked = h.initialHead() + heads.incoming();
        if (stocked == 0) {
            missing.add("no_stocked_count");
        } else {
            survival = BigDecimal.valueOf(100L * (stocked - heads.dead()))
                    .divide(BigDecimal.valueOf(stocked), 2, RoundingMode.HALF_UP);
        }

        BigDecimal fcr = null;
        if (p.firstWeighedOn() == null || p.firstWeighedOn().equals(p.lastWeighedOn())) {
            missing.add("no_weighing");
        } else if (p.feedKg() == null || p.feedKg().signum() == 0) {
            missing.add("not_fed");
        } else if (p.fcr() == null) {
            missing.add("no_gain");
        } else {
            fcr = p.fcr();
        }

        // a herd may never have had a profile
        Profile profile = jdbc.query("select v.species_profile_id, v.id from herd_profile_assignments a"
                                + " join species_profile_versions v on v.id = a.species_profile_version_id"
                                + " where a.farm_id = ? and a.group_id = ? and a.effective_from <= ?"
                                + " order by a.effective_from desc, a.created_at desc, a.id desc limit 1",
                        (rs, i) -> new Profile(rs.getObject("species_profile_id", UUID.class),
                                rs.getObject("id", UUID.class)),
                        farmId, groupId, java.sql.Date.valueOf(h.closedOn()))
                .stream().findFirst().orElse(null);

        return new CycleFacts(h.label(), profile == null ? null : "species",
                profile == null ? null : profile.profileId(), profile == null ? null : profile.versionId(),
                h.placedOn(), h.closedOn(), yield, survival, fcr, missing, notes);
    }
}
