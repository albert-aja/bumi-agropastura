package com.bumi.agropastura.fertilizer;

import com.bumi.agropastura.fertilizer.FertilizerDtos.PolicyDto;
import com.bumi.agropastura.fertilizer.FertilizerDtos.PolicyOverview;
import com.bumi.agropastura.fertilizer.FertilizerDtos.PolicyRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FertilizerPolicyService {

    private static final String SELECT = "select * from fertilizer_policy_versions where organization_id = ?";

    private static final RowMapper<PolicyDto> ROW = (rs, i) -> new PolicyDto(rs.getObject("id", UUID.class),
            rs.getInt("version"), rs.getObject("effective_from", LocalDate.class),
            rs.getInt("min_days_solid"), rs.getInt("min_days_liquid"), rs.getBigDecimal("max_temperature_c"),
            rs.getBigDecimal("max_moisture_pct"), rs.getBigDecimal("max_cn_ratio"),
            rs.getBigDecimal("n_loss_pct_solid"), rs.getBigDecimal("n_loss_pct_liquid"),
            rs.getString("reviewer_name"), rs.getObject("reviewed_on", LocalDate.class), rs.getString("note"),
            false, rs.getString("reviewer_name") != null);

    private final JdbcTemplate jdbc;

    private PolicyDto rowInForce(UUID organizationId, LocalDate on) {
        List<PolicyDto> rows = jdbc.query(SELECT + " and effective_from <= ?"
                + " order by effective_from desc, version desc limit 1", ROW, organizationId, on);
        return rows.isEmpty() ? null : rows.get(0);
    }

    FertilizerPolicy inForce(UUID organizationId, LocalDate on) {
        PolicyDto p = rowInForce(organizationId, on);
        return p == null ? FertilizerPolicy.DEFAULT : new FertilizerPolicy(p.id(), p.minDaysSolid(),
                p.minDaysLiquid(), p.maxTemperatureC(), p.maxMoisturePct(), p.maxCnRatio(),
                p.nLossPctSolid(), p.nLossPctLiquid());
    }

    /** Nitrogen loss as a fraction in [0, 0.9] for the policy in force on {@code on}. */
    public double nLossFraction(UUID organizationId, LocalDate on, String form) {
        return inForce(organizationId, on).nLossPct(form).doubleValue() / 100.0;
    }

    public PolicyOverview overview(UUID organizationId, LocalDate today, boolean canEdit) {
        PolicyDto current = rowInForce(organizationId, today);
        if (current == null) {
            FertilizerPolicy d = FertilizerPolicy.DEFAULT;
            current = new PolicyDto(null, null, null, d.minDaysSolid(), d.minDaysLiquid(), d.maxTemperatureC(),
                    d.maxMoisturePct(), d.maxCnRatio(), d.nLossPctSolid(), d.nLossPctLiquid(),
                    null, null, null, true, false);
        }
        return new PolicyOverview(current, jdbc.query(SELECT + " order by version desc", ROW, organizationId), canEdit);
    }

    @Transactional
    public UUID create(UUID organizationId, PolicyRequest r, UUID user) {
        String reviewer = r.reviewerName() == null || r.reviewerName().isBlank() ? null : r.reviewerName().trim();
        if ((reviewer == null) != (r.reviewedOn() == null)) {
            throw new IllegalArgumentException("send reviewerName and reviewedOn together");
        }
        // one writer per organization at a time, so version numbers do not collide
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> { },
                "fertilizer-policy:" + organizationId);
        UUID id = UUID.randomUUID();
        jdbc.update("insert into fertilizer_policy_versions (id, organization_id, version, effective_from,"
                        + " min_days_solid, min_days_liquid, max_temperature_c, max_moisture_pct, max_cn_ratio,"
                        + " n_loss_pct_solid, n_loss_pct_liquid, reviewer_name, reviewed_on, note, created_by)"
                        + " select ?,?,coalesce(max(version),0)+1,?,?,?,?,?,?,?,?,?,?,?,?"
                        + " from fertilizer_policy_versions where organization_id = ?",
                id, organizationId, r.effectiveFrom(), r.minDaysSolid(), r.minDaysLiquid(), r.maxTemperatureC(),
                r.maxMoisturePct(), r.maxCnRatio(), r.nLossPctSolid(), r.nLossPctLiquid(), reviewer,
                r.reviewedOn(), r.note(), user, organizationId);
        return id;
    }
}
