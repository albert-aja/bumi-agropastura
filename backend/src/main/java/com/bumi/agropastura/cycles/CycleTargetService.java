package com.bumi.agropastura.cycles;

import com.bumi.agropastura.cycles.CycleDtos.CycleTargets;
import com.bumi.agropastura.cycles.CycleDtos.CycleTargetsDto;
import com.bumi.agropastura.service.ConflictException;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Planned figures of one production cycle. Rows are only added; the newest one counts. */
@Service
@RequiredArgsConstructor
public class CycleTargetService {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    private record Cycle(LocalDate startOn, boolean closed) {}

    public CycleTargetsDto current(UUID farmId, CycleType type, UUID subjectId) {
        Cycle cycle = cycle(farmId, type, subjectId, "");
        return new CycleTargetsDto(latest(farmId, type, subjectId), suggested(farmId, type, subjectId),
                cycle.closed());
    }

    /** {@code t} replaces the current targets as a whole. */
    @Transactional
    public void save(UUID farmId, CycleType type, UUID subjectId, CycleTargets t, UUID user) {
        // the row lock keeps a close from slipping in between the check and the insert
        Cycle cycle = cycle(farmId, type, subjectId, " for update");
        if (cycle.closed()) throw new ConflictException("the cycle is closed; its targets are locked");
        if (t.endOn() != null && cycle.startOn() != null && t.endOn().isBefore(cycle.startOn())) {
            throw new IllegalArgumentException("endOn is before the cycle started");
        }
        if (type == CycleType.BATCH && (t.survivalPct() != null || t.fcr() != null)) {
            throw new IllegalArgumentException("a crop has no survival or FCR target");
        }
        jdbc.update("insert into cycle_targets (farm_id, subject_type, subject_id, target_end_on, target_yield_kg,"
                        + " target_survival_pct, target_fcr, target_unit_cost_idr, set_by) values (?,?,?,?,?,?,?,?,?)",
                farmId, type.dbValue(), subjectId, t.endOn() == null ? null : Date.valueOf(t.endOn()),
                t.yieldKg(), t.survivalPct(), t.fcr(), t.unitCostIdr(), user);
    }

    CycleTargets latest(UUID farmId, CycleType type, UUID subjectId) {
        return jdbc.query("select * from cycle_targets where farm_id = ? and subject_type = ? and subject_id = ?"
                                + " order by created_at desc, id desc limit 1",
                        (rs, i) -> new CycleTargets(rs.getObject("target_end_on", LocalDate.class),
                                rs.getBigDecimal("target_yield_kg"), rs.getBigDecimal("target_survival_pct"),
                                rs.getBigDecimal("target_fcr"), rs.getBigDecimal("target_unit_cost_idr")),
                        farmId, type.dbValue(), subjectId)
                .stream().findFirst().orElse(CycleTargets.NONE);
    }

    private Cycle cycle(UUID farmId, CycleType type, UUID subjectId, String lock) {
        String sql = switch (type) {
            case AQUA_COHORT -> "select start_date as started, status in ('harvested', 'cancelled') as closed"
                    + " from aqua_cohorts where farm_id = ? and id = ?";
            case BATCH -> "select start_date as started, status in ('closed', 'cancelled') as closed"
                    + " from batches where farm_id = ? and id = ?";
            case HERD -> "select placed_on as started, closed_on is not null as closed"
                    + " from animal_groups where farm_id = ? and id = ?";
            case HORT_CYCLE -> "select sown_on as started, status in ('completed', 'cancelled') as closed"
                    + " from hort_cycles where farm_id = ? and id = ?";
            case BIOCONVERSION_BATCH -> "select started_on as started, status in ('harvested', 'cancelled') as closed"
                    + " from bioconversion_batches where farm_id = ? and id = ?";
            case PALM_BLOCK -> "select created_at::date as started, false as closed"
                    + " from blocks where farm_id = ? and id = ?";
        };
        return jdbc.query(sql + lock,
                        (rs, i) -> new Cycle(rs.getObject("started", LocalDate.class), rs.getBoolean("closed")),
                        farmId, subjectId)
                .stream().findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    private CycleTargets suggested(UUID farmId, CycleType type, UUID subjectId) {
        return switch (type) {
            case AQUA_COHORT -> jdbc.query("select v.target_fcr from aqua_cohorts c"
                                    + " join aqua_profile_versions v on v.id = c.aqua_profile_version_id"
                                    + " where c.farm_id = ? and c.id = ?",
                            (rs, i) -> new CycleTargets(null, null, null, rs.getBigDecimal("target_fcr"), null),
                            farmId, subjectId)
                    .stream().findFirst().orElse(CycleTargets.NONE);
            case HERD -> jdbc.query("select g.placed_on, v.culling_days from animal_groups g"
                                    + " join herd_profile_assignments a on a.farm_id = g.farm_id and a.group_id = g.id"
                                    + " join species_profile_versions v on v.id = a.species_profile_version_id"
                                    + " where g.farm_id = ? and g.id = ? and a.effective_from <= ?"
                                    + " order by a.effective_from desc, a.created_at desc, a.id desc limit 1",
                            (rs, i) -> {
                                LocalDate placed = rs.getObject("placed_on", LocalDate.class);
                                Integer days = (Integer) rs.getObject("culling_days");
                                // the placement day is day 1 of the cycle
                                return placed == null || days == null ? CycleTargets.NONE
                                        : new CycleTargets(placed.plusDays(days - 1L), null, null, null, null);
                            },
                            farmId, subjectId, Date.valueOf(today(farmId)))
                    .stream().findFirst().orElse(CycleTargets.NONE);
            case BATCH, HORT_CYCLE, BIOCONVERSION_BATCH, PALM_BLOCK -> CycleTargets.NONE;
        };
    }

    private LocalDate today(UUID farmId) {
        String zone = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        return LocalDate.now(clock.withZone(ZoneId.of(zone)));
    }
}
