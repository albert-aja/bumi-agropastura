package com.bumi.agropastura.fertilizer;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.fertilizer.FertilizerDtos.*;
import com.bumi.agropastura.fertilizer.entity.QaLog;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * Season nutrient plans and how far they are covered: what already reached the block inside the season
 * (homemade credits and purchased fertilizer) plus what is still held for it.
 */
@Service
@RequiredArgsConstructor
public class NutrientPlanService {

    private record Plan(UUID id, UUID farmId, UUID organizationId, UUID blockId, String season, LocalDate startsOn,
                        LocalDate endsOn, String status, Npk planned, String pkUnit) {
        boolean active() {
            return status.equals("active");
        }
    }

    /** An active block hold, with the estimated nutrients still to come (nitrogen before loss). */
    private record Hold(UUID blockId, LocalDate neededBy, String form, Npk raw) {
    }

    private static final String PLANS = "select p.*, f.organization_id from block_nutrient_plans p"
            + " join farms f on f.id = p.farm_id";

    private static final RowMapper<Plan> PLAN = (rs, i) -> new Plan(rs.getObject("id", UUID.class),
            rs.getObject("farm_id", UUID.class), rs.getObject("organization_id", UUID.class),
            rs.getObject("block_id", UUID.class), rs.getString("season"),
            rs.getObject("starts_on", LocalDate.class), rs.getObject("ends_on", LocalDate.class),
            rs.getString("status"),
            new Npk(rs.getBigDecimal("n_kg"), rs.getBigDecimal("p_kg"), rs.getBigDecimal("k_kg")),
            rs.getString("pk_unit"));

    private final JdbcTemplate jdbc;
    private final NutrientBalanceService balances;
    private final FertilizerPolicyService policies;

    @Transactional
    public IdDto create(UUID farmId, NutrientPlanRequest r, UUID user) {
        if (r.endsOn().isBefore(r.startsOn())) throw new IllegalArgumentException("season ends before it starts");
        if (r.nKg().add(r.pKg()).add(r.kKg()).signum() == 0) {
            throw new IllegalArgumentException("plan at least one nutrient");
        }
        if (jdbc.queryForObject("select count(*) from blocks where id = ? and farm_id = ?",
                Integer.class, r.blockId(), farmId) == 0) {
            throw new AccessDeniedException("access denied");
        }
        if (jdbc.queryForObject("select count(*) from block_nutrient_plans where block_id = ? and status = 'active'"
                + " and starts_on <= ? and ends_on >= ?", Integer.class, r.blockId(), r.endsOn(), r.startsOn()) > 0) {
            throw overlap();
        }
        UUID id = UUID.randomUUID();
        String pkUnit = r.pkUnit() == null ? "oxide" : r.pkUnit();
        try {
            jdbc.update("insert into block_nutrient_plans (id, farm_id, block_id, season, starts_on, ends_on, n_kg,"
                            + " p_kg, k_kg, pk_unit, created_by) values (?,?,?,?,?,?,?,?,?,?,?)",
                    id, farmId, r.blockId(), r.season().trim(), r.startsOn(), r.endsOn(), r.nKg(), r.pKg(), r.kKg(),
                    pkUnit, user);
        } catch (DataIntegrityViolationException e) {
            throw overlap(); // two requests at once: the exclusion constraint caught the second
        }
        return new IdDto(id);
    }

    private static ConflictException overlap() {
        return new ConflictException("this block already has a plan in those dates");
    }

    @Transactional
    public IdDto cancel(UUID farmId, UUID id) {
        Plan p = find(id);
        if (!p.farmId().equals(farmId)) throw new AccessDeniedException("access denied");
        jdbc.update("update block_nutrient_plans set status = 'cancelled', updated_at = now()"
                + " where id = ? and status = 'active'", id);
        return new IdDto(id);
    }

    public List<PlanCoverageDto> plans(UUID farmId, UUID organizationId, LocalDate asOf) {
        List<Plan> plans = jdbc.query(PLANS + " where p.farm_id = ? order by p.starts_on desc, p.block_id",
                PLAN, farmId);
        List<Hold> holds = holds(farmId, asOf);
        return plans.stream().map(p -> cover(p, plans, holds, organizationId, asOf)).toList();
    }

    PlanCoverageDto coverage(UUID planId, LocalDate asOf) {
        Plan p = find(planId);
        List<Plan> ofFarm = jdbc.query(PLANS + " where p.farm_id = ?", PLAN, p.farmId());
        return cover(p, ofFarm, holds(p.farmId(), asOf), p.organizationId(), asOf);
    }

    private Plan find(UUID id) {
        List<Plan> found = jdbc.query(PLANS + " where p.id = ?", PLAN, id);
        if (found.isEmpty()) throw new AccessDeniedException("access denied");
        return found.get(0);
    }

    private PlanCoverageDto cover(Plan p, List<Plan> ofFarm, List<Hold> holds, UUID organizationId, LocalDate asOf) {
        requireConsistentPkUnit(p);
        Npk supplied = balances.netCredits(p.farmId(), organizationId, p.blockId(), p.startsOn(), p.endsOn())
                .plus(balances.entries(p.farmId(), p.blockId(), "purchased_input", p.startsOn(), p.endsOn()));
        Npk held = Npk.ZERO;
        if (p.active()) {
            FertilizerPolicy policy = policies.inForce(organizationId, asOf);
            // an undated hold goes to the block's earliest plan that is not over yet, and only there
            boolean takesUndated = ofFarm.stream()
                    .filter(o -> o.active() && o.blockId().equals(p.blockId()) && !o.endsOn().isBefore(asOf))
                    .min(Comparator.comparing(Plan::startsOn))
                    .map(o -> o.id().equals(p.id())).orElse(false);
            for (Hold h : holds) {
                if (!h.blockId().equals(p.blockId())) continue;
                boolean counts = h.neededBy() == null ? takesUndated
                        : !h.neededBy().isBefore(p.startsOn()) && !h.neededBy().isAfter(p.endsOn());
                if (counts) {
                    BigDecimal n = FertilizerMath.afterLoss(h.raw().n(), policy.nLossPct(h.form()));
                    held = held.plus(new Npk(n, h.raw().p(), h.raw().k()));
                }
            }
        }
        Npk shortfall = p.active() ? positive(p.planned().minus(supplied).minus(held)) : Npk.ZERO;
        boolean covered = shortfall.n().signum() == 0 && shortfall.p().signum() == 0 && shortfall.k().signum() == 0;
        return new PlanCoverageDto(p.id(), p.blockId(), p.season(), p.startsOn(), p.endsOn(), p.status(),
                p.planned(), supplied, held, shortfall, covered, p.pkUnit());
    }

    /** Blocks mixed-basis (element vs. oxide) P/K arithmetic unless explicitly converted. */
    private void requireConsistentPkUnit(Plan p) {
        if (p.pkUnit() == null) return;
        Set<String> units = new LinkedHashSet<>();
        units.addAll(balances.entryPkUnits(p.farmId(), p.blockId(), "purchased_input", p.startsOn(), p.endsOn()));
        units.addAll(balances.creditPkUnits(p.farmId(), p.blockId(), p.startsOn(), p.endsOn()));
        for (String u : units) {
            if (!p.pkUnit().equals(u)) {
                throw new ConflictException("MIXED_PK_UNIT_BASIS: nutrient plan uses '" + p.pkUnit()
                        + "' basis but ledger contains '" + u + "' entries; convert explicitly before comparing");
            }
        }
    }

    private static Npk positive(Npk v) {
        return new Npk(v.n().max(BigDecimal.ZERO), v.p().max(BigDecimal.ZERO), v.k().max(BigDecimal.ZERO));
    }

    public List<BlockHoldDto> activeHolds(UUID farmId) {
        return jdbc.query("select r.id, r.batch_id, b.batch_code, r.block_id, r.quantity - r.fulfilled_quantity"
                        + " as outstanding, b.uom_code, r.needed_by from fertilizer_reservations r"
                        + " join fertilizer_batches b on b.id = r.batch_id where r.farm_id = ?"
                        + " and r.type = 'internal_block' and r.status = 'active' order by r.created_at",
                (rs, n) -> new BlockHoldDto(rs.getObject("id", UUID.class), rs.getObject("batch_id", UUID.class),
                        rs.getString("batch_code"), rs.getObject("block_id", UUID.class),
                        rs.getBigDecimal("outstanding"), rs.getString("uom_code"),
                        rs.getObject("needed_by", LocalDate.class)), farmId);
    }

    /** Holds on a batch that is used up or past its shelf life cover nothing. */
    private List<Hold> holds(UUID farmId, LocalDate asOf) {
        List<Hold> holds = new ArrayList<>();
        jdbc.query("select r.block_id, r.needed_by, r.quantity - r.fulfilled_quantity as outstanding, b.form,"
                        + " b.est_n_pct, b.est_p_pct, b.est_k_pct, (select q.expires_on from fertilizer_qa_logs q"
                        + " where q.batch_id = b.id order by q.created_at desc limit 1) as expires_on"
                        + " from fertilizer_reservations r join fertilizer_batches b on b.id = r.batch_id"
                        + " where r.farm_id = ? and r.type = 'internal_block' and r.status = 'active'"
                        + " and b.disposition <> 'DEPLETED'",
                rs -> {
                    QaLog log = new QaLog();
                    log.setExpiresOn(rs.getObject("expires_on", LocalDate.class));
                    if (QaPolicy.expired(log, asOf)) return;
                    BigDecimal quantity = rs.getBigDecimal("outstanding");
                    holds.add(new Hold(rs.getObject("block_id", UUID.class),
                            rs.getObject("needed_by", LocalDate.class), rs.getString("form"),
                            new Npk(FertilizerMath.share(quantity, rs.getBigDecimal("est_n_pct")),
                                    FertilizerMath.share(quantity, rs.getBigDecimal("est_p_pct")),
                                    FertilizerMath.share(quantity, rs.getBigDecimal("est_k_pct")))));
                }, farmId);
        return holds;
    }
}
