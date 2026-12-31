package com.bumi.agropastura.fertilizer;

import com.bumi.agropastura.ops.WorkerRun;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.fertilizer.entity.FertilizerBatch;
import com.bumi.agropastura.fertilizer.entity.QaLog;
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

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * Farm-level alerts for batches that still hold stock near the end of their shelf life, so it is used first.
 * One live alert per batch; it resolves once the stock is gone or a newer QA log moves the date out.
 */
@Slf4j
@Component
public class FertilizerExpiryAlerts {

    static final String CODE = "FERTILIZER_EXPIRY";
    private static final int CRITICAL_DAYS = 7;

    private final FertilizerBatchService batches;
    private final AnomalyAlertMapper alerts;
    private final AlertPlanApplier applier;
    private final ModuleConfigService modules;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final int warningDays;
    private final boolean enabled;

    public FertilizerExpiryAlerts(FertilizerBatchService batches, AnomalyAlertMapper alerts,
                                  AlertPlanApplier applier, ModuleConfigService modules, JdbcTemplate jdbc,
                                  PlatformTransactionManager transactions,
                                  @Value("${bumi.fertilizer.expiry-warning-days:30}") int warningDays,
                                  @Value("${bumi.jobs.enabled:true}") boolean enabled) {
        this.batches = batches;
        this.alerts = alerts;
        this.applier = applier;
        this.modules = modules;
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactions);
        this.warningDays = warningDays;
        this.enabled = enabled;
    }

    private record Target(UUID organizationId, UUID farmId, UUID batchId, String timezone) {
    }

    @Scheduled(cron = "0 20 * * * *")
    void scheduled() {
        if (enabled) sweep(Instant.now());
    }

    /** Each farm is checked against its own calendar day. */
    void sweep(Instant now) {
        sweepFarms(timezone -> farmDate(now, timezone));
    }

    /** One date for every farm; used by tests. */
    void sweep(LocalDate today) {
        sweepFarms(timezone -> today);
    }

    /** Today at the farm, or null when its timezone is unusable. */
    static LocalDate farmDate(Instant now, String timezone) {
        try {
            return timezone == null ? null : LocalDate.ofInstant(now, ZoneId.of(timezone));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private void sweepFarms(Function<String, LocalDate> todayIn) {
        // every batch that may still hold stock, plus any with a live alert that may now clear
        List<Target> targets = jdbc.query("select b.organization_id, b.farm_id, b.id, f.timezone from fertilizer_batches b"
                        + " join farms f on f.id = b.farm_id"
                        + " where b.disposition <> 'DEPLETED' or exists (select 1 from anomaly_alerts a"
                        + " where a.code = ? and a.status <> 'RESOLVED' and a.details->>'batchId' = b.id::text)",
                (rs, i) -> new Target(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getString(4)), CODE);
        for (Target t : targets) {
            try {
                LocalDate today = todayIn.apply(t.timezone());
                if (today == null) {
                    log.warn("expiry check skipped for batch {}: bad farm timezone", t.batchId());
                } else if (modules.isEnabled(t.organizationId(), "inventory")) {
                    tx.executeWithoutResult(s -> check(t, today));
                }
            } catch (RuntimeException e) {
                WorkerRun.failed(e);
                log.warn("expiry check failed for batch {}", t.batchId(), e);
            }
        }
    }

    private void check(Target t, LocalDate today) {
        FertilizerBatch b = batches.lock(t.farmId(), t.batchId()); // no double raise across instances
        String dedupKey = t.farmId() + ":" + CODE + ":" + b.getId();
        AnomalyAlert live = alerts.selectOne(new LambdaQueryWrapper<AnomalyAlert>()
                .eq(AnomalyAlert::getDedupKey, dedupKey)
                .in(AnomalyAlert::getStatus, AlertLifecycle.OPEN, AlertLifecycle.ACKNOWLEDGED));
        List<AlertDraft> fired = draft(b, today);
        if (live == null && fired.isEmpty()) return;
        // seen today with the same severity: leave it, so hourly runs do not inflate the count
        if (live != null && !fired.isEmpty() && live.getLastSeenDate().equals(today)
                && live.getSeverity().equals(fired.get(0).severity())) {
            return;
        }
        List<AlertLifecycle.LiveAlert> current = live == null ? List.of()
                : List.of(new AlertLifecycle.LiveAlert(live.getId(), CODE, live.getSeverity(), live.getStatus()));
        applier.apply(t.farmId(), null, today, null, AlertLifecycle.plan(current, fired, true), code -> dedupKey);
    }

    private List<AlertDraft> draft(FertilizerBatch b, LocalDate today) {
        QaLog qa = batches.latestLog(b.getId());
        if (qa == null || qa.getExpiresOn() == null) return List.of();
        long days = ChronoUnit.DAYS.between(today, qa.getExpiresOn());
        if (days > warningDays || !hasStock(b.getId())) return List.of();
        String severity = days <= CRITICAL_DAYS ? AlertDraft.CRITICAL : AlertDraft.WARNING;
        String message = "Fertilizer batch " + b.getBatchCode()
                + (days <= 0 ? " is past its shelf life (" : " reaches the end of its shelf life on ")
                + qa.getExpiresOn() + (days <= 0 ? ")" : "") + "; stock is still on hand";
        return List.of(new AlertDraft(CODE, severity, message, Map.of("batchId", b.getId().toString(),
                "batchCode", b.getBatchCode(), "expiresOn", qa.getExpiresOn().toString())));
    }

    private boolean hasStock(UUID batchId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists (select 1 from fertilizer_stock_movements"
                + " where batch_id = ? group by sku_id having sum(quantity) > 0 or sum(packs) > 0)",
                Boolean.class, batchId));
    }
}
