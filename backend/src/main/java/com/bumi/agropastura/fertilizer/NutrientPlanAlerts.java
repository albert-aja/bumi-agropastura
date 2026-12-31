package com.bumi.agropastura.fertilizer;

import com.bumi.agropastura.ops.WorkerRun;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.fertilizer.FertilizerDtos.PlanCoverageDto;
import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import com.bumi.agropastura.service.AlertPlanApplier;
import com.bumi.agropastura.service.ModuleConfigService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Farm-level warning when what reached a block plus what is held for it falls short of the season plan.
 * One live alert per plan; it resolves once the plan is covered, cancelled or over.
 */
@Slf4j
@Component
public class NutrientPlanAlerts {

    static final String CODE = "NUTRIENT_PLAN_SHORT";

    private final NutrientPlanService plans;
    private final AnomalyAlertMapper alerts;
    private final AlertPlanApplier applier;
    private final ModuleConfigService modules;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final int warningDays;
    private final boolean enabled;

    public NutrientPlanAlerts(NutrientPlanService plans, AnomalyAlertMapper alerts, AlertPlanApplier applier,
                              ModuleConfigService modules, JdbcTemplate jdbc, PlatformTransactionManager transactions,
                              @Value("${bumi.fertilizer.plan-warning-days:30}") int warningDays,
                              @Value("${bumi.jobs.enabled:true}") boolean enabled) {
        this.plans = plans;
        this.alerts = alerts;
        this.applier = applier;
        this.modules = modules;
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactions);
        this.warningDays = warningDays;
        this.enabled = enabled;
    }

    private record Target(UUID organizationId, UUID farmId, UUID planId, String blockCode, String timezone) {
    }

    @Scheduled(cron = "0 40 5 * * *")
    void scheduled() {
        if (enabled) sweep(null);
    }

    void sweep(LocalDate overrideToday) {
        LocalDate windowAnchor = overrideToday != null ? overrideToday : LocalDate.now(java.time.ZoneId.of("UTC"));
        // plans inside their warning window, plus any with a live alert that may now clear
        List<Target> targets = jdbc.query("select f.organization_id, p.farm_id, p.id, b.code, f.timezone"
                        + " from block_nutrient_plans p join farms f on f.id = p.farm_id"
                        + " join blocks b on b.id = p.block_id"
                        + " where (p.status = 'active' and p.starts_on <= ? and p.ends_on >= ?)"
                        + " or exists (select 1 from anomaly_alerts a where a.code = ? and a.status <> 'RESOLVED'"
                        + " and a.details->>'planId' = p.id::text)",
                (rs, i) -> new Target(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5)),
                windowAnchor.plusDays(warningDays + 1), windowAnchor.minusDays(1), CODE);
        for (Target t : targets) {
            try {
                if (modules.isEnabled(t.organizationId(), "inventory")) {
                    LocalDate farmDay = overrideToday != null ? overrideToday : farmDay(t.timezone());
                    tx.executeWithoutResult(s -> check(t, farmDay));
                }
            } catch (RuntimeException e) {
                WorkerRun.failed(e);
                log.warn("nutrient plan check failed for plan {}", t.planId(), e);
            }
        }
    }

    private static LocalDate farmDay(String timezone) {
        String tz = (timezone != null && !timezone.isBlank()) ? timezone.trim() : "Asia/Jakarta";
        return LocalDate.now(java.time.ZoneId.of(tz));
    }

    private void check(Target t, LocalDate today) {
        // row lock: no double raise across instances
        jdbc.queryForList("select id from block_nutrient_plans where id = ? for update", t.planId());
        String dedupKey = t.farmId() + ":" + CODE + ":" + t.planId();
        AnomalyAlert live = alerts.selectOne(new LambdaQueryWrapper<AnomalyAlert>()
                .eq(AnomalyAlert::getDedupKey, dedupKey)
                .in(AnomalyAlert::getStatus, AlertLifecycle.OPEN, AlertLifecycle.ACKNOWLEDGED));
        List<AlertDraft> fired = draft(t, today);
        if (live == null && fired.isEmpty()) return;
        // already seen today: leave it, so a rerun does not inflate the count
        if (live != null && !fired.isEmpty() && live.getLastSeenDate().equals(today)) return;
        List<AlertLifecycle.LiveAlert> current = live == null ? List.of()
                : List.of(new AlertLifecycle.LiveAlert(live.getId(), CODE, live.getSeverity(), live.getStatus()));
        applier.apply(t.farmId(), null, today, null, AlertLifecycle.plan(current, fired, true), code -> dedupKey);
    }

    private List<AlertDraft> draft(Target t, LocalDate today) {
        PlanCoverageDto p = plans.coverage(t.planId(), today);
        boolean inWindow = !today.isBefore(p.startsOn().minusDays(warningDays)) && !today.isAfter(p.endsOn());
        if (!p.status().equals("active") || !inWindow || p.covered()) return List.of();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("planId", p.id().toString());
        details.put("blockId", p.blockId().toString());
        details.put("blockCode", t.blockCode());
        details.put("season", p.season());
        details.put("startsOn", p.startsOn().toString());
        details.put("shortN", p.shortfall().n());
        details.put("shortP", p.shortfall().p());
        details.put("shortK", p.shortfall().k());
        return List.of(new AlertDraft(CODE, AlertDraft.WARNING, "Block " + t.blockCode() + ", " + p.season()
                + ": fertilizer given and held falls short of the plan", details));
    }
}
