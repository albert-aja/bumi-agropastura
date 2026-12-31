package com.bumi.agropastura.health;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.health.HealthDtos.VetFollowUpDto;
import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import com.bumi.agropastura.ops.WorkerRun;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * One warning per open follow-up, from its due date. It resolves once the follow-up is closed, a later visit
 * covers it, or the health module is switched off.
 */
@Slf4j
@Component
public class VetFollowUpAlerts {

    static final String CODE = "VET_FOLLOW_UP_DUE";
    private static final String MODULE = "health_biosecurity";

    private final VetFollowUpService followUps;
    private final AnomalyAlertMapper alerts;
    private final AlertPlanApplier applier;
    private final ModuleConfigService modules;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final boolean enabled;

    public VetFollowUpAlerts(VetFollowUpService followUps, AnomalyAlertMapper alerts, AlertPlanApplier applier,
                             ModuleConfigService modules, JdbcTemplate jdbc, PlatformTransactionManager transactions,
                             @Value("${bumi.jobs.enabled:true}") boolean enabled) {
        this.followUps = followUps;
        this.alerts = alerts;
        this.applier = applier;
        this.modules = modules;
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactions);
        this.enabled = enabled;
    }

    private record Target(UUID organizationId, UUID farmId) {
    }

    @Scheduled(cron = "0 50 * * * *")
    void scheduled() {
        if (enabled) sweep();
    }

    void sweep() {
        // a farm with a live alert is checked too, so it can resolve
        List<Target> targets = jdbc.query("select f.organization_id, f.id from farms f where exists"
                        + " (select 1 from vet_visits v where v.farm_id = f.id and v.follow_up_date is not null)"
                        + " or exists (select 1 from anomaly_alerts a where a.farm_id = f.id and a.code = ?"
                        + " and a.status in (?, ?))",
                (rs, i) -> new Target(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)),
                CODE, AlertLifecycle.OPEN, AlertLifecycle.ACKNOWLEDGED);
        for (Target target : targets) {
            try {
                boolean on = modules.isEnabled(target.organizationId(), MODULE);
                tx.executeWithoutResult(s -> check(target.farmId(), on));
            } catch (RuntimeException e) {
                WorkerRun.failed(e);
                log.warn("vet follow-up check failed for farm {}", target.farmId(), e);
            }
        }
    }

    private void check(UUID farmId, boolean moduleOn) {
        // one instance at a time per farm; "no key" lets rows that refer to the farm still be written
        jdbc.queryForList("select id from farms where id = ? for no key update", farmId);
        Map<String, AnomalyAlert> live = alerts.selectList(new LambdaQueryWrapper<AnomalyAlert>()
                        .eq(AnomalyAlert::getFarmId, farmId)
                        .eq(AnomalyAlert::getCode, CODE)
                        .in(AnomalyAlert::getStatus, AlertLifecycle.OPEN, AlertLifecycle.ACKNOWLEDGED))
                .stream().collect(Collectors.toMap(AnomalyAlert::getDedupKey, Function.identity()));
        LocalDate today = followUps.today(farmId);
        Map<String, AlertDraft> fired = new HashMap<>();
        if (moduleOn) {
            for (VetFollowUpDto due : followUps.open(farmId, today, 0)) {
                fired.put(farmId + ":" + CODE + ":" + due.visitId(), draft(due));
            }
        }
        Set<String> keys = new TreeSet<>(live.keySet());
        keys.addAll(fired.keySet());
        for (String key : keys) {
            apply(farmId, today, key, live.get(key), fired.get(key));
        }
    }

    private void apply(UUID farmId, LocalDate today, String dedupKey, AnomalyAlert live, AlertDraft fired) {
        // seen today already: hourly runs do not inflate the count
        if (live != null && fired != null && live.getLastSeenDate().equals(today)) return;
        List<AlertLifecycle.LiveAlert> current = live == null ? List.of()
                : List.of(new AlertLifecycle.LiveAlert(live.getId(), CODE, live.getSeverity(), live.getStatus()));
        applier.apply(farmId, null, today, null,
                AlertLifecycle.plan(current, fired == null ? List.of() : List.of(fired), true), code -> dedupKey);
    }

    private static AlertDraft draft(VetFollowUpDto due) {
        String target = due.animalTag() != null ? due.animalTag() : due.groupCode();
        String message = (target == null ? "A vet follow-up" : "Follow-up for " + target)
                + " was due on " + due.followUpDate() + ": " + due.reason() + ".";
        Map<String, Object> details = new HashMap<>();
        details.put("visitId", due.visitId().toString());
        details.put("followUpDate", due.followUpDate().toString());
        details.put("reason", due.reason());
        if (target != null) details.put("target", target);
        return new AlertDraft(CODE, AlertDraft.WARNING, message, details);
    }
}
