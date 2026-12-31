package com.bumi.agropastura.loss;

import com.bumi.agropastura.loss.LossDtos.LossRuleDto;
import com.bumi.agropastura.loss.LossDtos.LossType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Per-organization rules that decide which losses need a sign-off. Off until switched on. */
@Service
@RequiredArgsConstructor
public class LossRuleService {

    private final JdbcTemplate jdbc;

    /** One rule per loss type; a type with no stored row is off, and cattle starts at one head. */
    public List<LossRuleDto> rules(UUID orgId) {
        List<LossRuleDto> stored = jdbc.query(
                "select loss_type, enabled, min_quantity, min_kg from loss_rules where organization_id = ?",
                (rs, i) -> new LossRuleDto(
                        LossType.fromDb(rs.getString("loss_type")),
                        rs.getBoolean("enabled"),
                        rs.getBigDecimal("min_quantity"),
                        rs.getBigDecimal("min_kg")),
                orgId);
        return Arrays.stream(LossType.values())
                .map(type -> stored.stream().filter(r -> r.lossType() == type).findFirst()
                        .orElseGet(() -> new LossRuleDto(type, false,
                                type == LossType.CATTLE_DEATH ? BigDecimal.ONE : null, null)))
                .toList();
    }

    public List<LossRuleDto> organizationRules(UUID userId, UUID orgId) {
        requireOrgManager(userId, orgId);
        return rules(orgId);
    }

    public List<LossRuleDto> farmRules(UUID farmId) {
        return rules(jdbc.queryForObject("select organization_id from farms where id = ?", UUID.class, farmId));
    }

    /** Changing a rule does not flag or clear losses already recorded. */
    @Transactional
    public LossRuleDto save(UUID userId, UUID orgId, LossRuleDto rule) {
        requireOrgManager(userId, orgId);
        validate(rule);
        jdbc.update("insert into loss_rules"
                        + " (organization_id, loss_type, enabled, min_quantity, min_kg, updated_at, updated_by)"
                        + " values (?, ?, ?, ?, ?, now(), ?)"
                        + " on conflict (organization_id, loss_type)"
                        + " do update set enabled = excluded.enabled, min_quantity = excluded.min_quantity,"
                        + " min_kg = excluded.min_kg, updated_at = now(), updated_by = excluded.updated_by",
                orgId, rule.lossType().db(), rule.enabled(), rule.minQuantity(), rule.minKg(), userId);
        return rule;
    }

    private static void validate(LossRuleDto rule) {
        LossType type = rule.lossType();
        if (type == null) throw new IllegalArgumentException("lossType is required");
        BigDecimal quantity = rule.minQuantity();
        BigDecimal kg = rule.minKg();
        if (quantity != null && !type.limitedByQuantity() || kg != null && !type.limitedByKg()) {
            throw new IllegalArgumentException("that limit does not apply to " + type.db());
        }
        if (quantity != null && (quantity.signum() <= 0 || quantity.stripTrailingZeros().scale() > 0)) {
            throw new IllegalArgumentException("minQuantity must be a whole number above zero");
        }
        if (kg != null && (kg.signum() <= 0 || kg.stripTrailingZeros().scale() > 3)) {
            throw new IllegalArgumentException("minKg must be above zero, with at most three decimals");
        }
        if (rule.enabled() && quantity == null && kg == null) {
            throw new IllegalArgumentException("set a limit before switching the rule on");
        }
    }

    private void requireOrgManager(UUID userId, UUID orgId) {
        if (jdbc.queryForList(
                "select 1 from organization_memberships"
                        + " where organization_id = ? and user_id = ?"
                        + " and revoked_at is null and role in ('owner', 'manager')",
                orgId, userId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
    }
}
