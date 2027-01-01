package com.bumi.agropastura.livestock.parasite;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.livestock.parasite.ParasiteControlDtos.CueListDto;
import com.bumi.agropastura.livestock.parasite.ParasiteControlDtos.CueRowDto;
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
 * Deduplicated alert lifecycle for interval, post-paddock-move, and seasonal parasite control cues.
 * Vet follow-up dues continue to alert solely via {@code VetFollowUpAlerts} ({@code VET_FOLLOW_UP_DUE})
 * so there is never a duplicate alert for the same visit.
 */
@Slf4j
@Component
public class ParasiteControlAlerts {

    public static final String CODE = ParasiteControlMath.ALERT_CODE;
    private static final String MODULE = "livestock";

    private final ParasiteControlService service;
    private final AnomalyAlertMapper alerts;
    private final AlertPlanApplier applier;
    private final ModuleConfigService modules;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final boolean enabled;

    public ParasiteControlAlerts(ParasiteControlService service, AnomalyAlertMapper alerts, AlertPlanApplier applier,
                                 ModuleConfigService modules, JdbcTemplate jdbc,
                                 PlatformTransactionManager transactions,
                                 @Value("${bumi.jobs.enabled:true}") boolean enabled) {
        this.service = service;
        this.alerts = alerts;
        this.applier = applier;
        this.modules = modules;
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactions);
        this.enabled = enabled;
    }

    private record Target(UUID organizationId, UUID farmId) {
    }

    @Scheduled(cron = "0 45 * * * *")
    void scheduled() {
        if (enabled) sweep();
    }

    void sweep() {
        List<Target> targets = jdbc.query("select f.organization_id, f.id from farms f"
                        + " where exists (select 1 from lvs_parasite_schedules s where s.farm_id = f.id)"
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
                log.warn("parasite control check failed for farm {}", target.farmId(), e);
            }
        }
    }

    void check(UUID farmId, boolean moduleOn) {
        jdbc.queryForList("select id from farms where id = ? for no key update", farmId);
        Map<String, AnomalyAlert> live = alerts.selectList(new LambdaQueryWrapper<AnomalyAlert>()
                        .eq(AnomalyAlert::getFarmId, farmId)
                        .eq(AnomalyAlert::getCode, CODE)
                        .in(AnomalyAlert::getStatus, AlertLifecycle.OPEN, AlertLifecycle.ACKNOWLEDGED))
                .stream().collect(Collectors.toMap(AnomalyAlert::getDedupKey, Function.identity()));
        LocalDate today = service.today(farmId);
        Map<String, AlertDraft> fired = new HashMap<>();
        if (moduleOn) {
            CueListDto list = service.evaluate(farmId);
            for (CueRowDto cue : list.cues()) {
                if (ParasiteControlMath.TYPE_FOLLOW_UP.equals(cue.cueType())) continue;
                if (!ParasiteControlMath.STATE_OVERDUE.equals(cue.state())
                        && !ParasiteControlMath.STATE_DUE_SOON.equals(cue.state())) {
                    continue;
                }
                fired.put(cue.cueKey(), draft(cue));
            }
        }
        Set<String> keys = new TreeSet<>(live.keySet());
        keys.addAll(fired.keySet());
        for (String key : keys) {
            apply(farmId, today, key, live.get(key), fired.get(key));
        }
    }

    private void apply(UUID farmId, LocalDate today, String dedupKey, AnomalyAlert live, AlertDraft fired) {
        if (live != null && fired != null && live.getLastSeenDate().equals(today)
                && live.getSeverity().equals(fired.severity())) {
            return;
        }
        List<AlertLifecycle.LiveAlert> current = live == null ? List.of()
                : List.of(new AlertLifecycle.LiveAlert(live.getId(), CODE, live.getSeverity(), live.getStatus()));
        applier.apply(farmId, null, today, null,
                AlertLifecycle.plan(current, fired == null ? List.of() : List.of(fired), true), code -> dedupKey);
    }

    private static AlertDraft draft(CueRowDto cue) {
        String label = cue.groupName() != null ? cue.groupName()
                : (cue.groupCode() != null ? cue.groupCode() : cue.groupId().toString());
        boolean overdue = ParasiteControlMath.STATE_OVERDUE.equals(cue.state());
        String prefix = switch (cue.cueType()) {
            case ParasiteControlMath.TYPE_PADDOCK_MOVE -> "Post-paddock-move antiparasitic review";
            case ParasiteControlMath.TYPE_SEASONAL -> "Seasonal antiparasitic review";
            default -> "Antiparasitic review";
        };
        String message = overdue
                ? prefix + " overdue for herd " + label + " (due " + cue.nextDueDate() + ")."
                : (cue.nextDueDate() == null
                        ? prefix + " due soon for herd " + label + " (no prior treatment recorded)."
                        : prefix + " due soon for herd " + label + " (due " + cue.nextDueDate() + ").");
        Map<String, Object> details = new HashMap<>();
        details.put("groupId", cue.groupId().toString());
        details.put("groupName", label);
        details.put("cueType", cue.cueType());
        details.put("triggerSource", cue.triggerSource());
        details.put("state", cue.state());
        if (cue.nextDueDate() != null) details.put("nextDueDate", cue.nextDueDate().toString());
        if (cue.daysUntilDue() != null) details.put("daysUntilDue", cue.daysUntilDue());
        if (cue.intervalDays() != null) details.put("intervalDays", cue.intervalDays());
        if (cue.triggerDate() != null) details.put("triggerDate", cue.triggerDate().toString());
        if (cue.paddockLabel() != null) details.put("paddockLabel", cue.paddockLabel());
        if (cue.seasonLabel() != null) details.put("seasonLabel", cue.seasonLabel());
        if (cue.rotationHint() != null && cue.rotationHint().lastModeOfActionGroup() != null) {
            details.put("lastModeOfActionGroup", cue.rotationHint().lastModeOfActionGroup());
            details.put("consecutiveMoaCount", cue.rotationHint().consecutiveCount());
            details.put("rotationWarning", cue.rotationHint().warning());
        }
        return new AlertDraft(CODE, overdue ? AlertDraft.CRITICAL : AlertDraft.WARNING, message, details);
    }
}
