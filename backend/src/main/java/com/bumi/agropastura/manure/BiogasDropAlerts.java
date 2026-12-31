package com.bumi.agropastura.manure;

import com.bumi.agropastura.ops.WorkerRun;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.alert.AlertLifecycle;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import com.bumi.agropastura.platform.ConfigResolver;
import com.bumi.agropastura.service.AlertPlanApplier;
import com.bumi.agropastura.service.ModuleConfigService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * BIOGAS_OUTPUT_DROP: the average gas of the last few days is well below the days before them. Only logged or metered
 * days count; an unlogged day is not a zero. With too few days on either side nothing is raised and nothing is
 * resolved. Advisory: it names no cause and controls nothing.
 */
@Slf4j
@Component
public class BiogasDropAlerts {

    public static final String CODE = "BIOGAS_OUTPUT_DROP";

    private final BiogasValueService values;
    private final ManureLotService lots;
    private final AnomalyAlertMapper alerts;
    private final AlertPlanApplier applier;
    private final ConfigResolver configs;
    private final ModuleConfigService modules;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final boolean enabled;

    public BiogasDropAlerts(BiogasValueService values, ManureLotService lots, AnomalyAlertMapper alerts,
                            AlertPlanApplier applier, ConfigResolver configs, ModuleConfigService modules,
                            JdbcTemplate jdbc, PlatformTransactionManager transactions,
                            @Value("${bumi.jobs.enabled:true}") boolean enabled) {
        this.values = values;
        this.lots = lots;
        this.alerts = alerts;
        this.applier = applier;
        this.configs = configs;
        this.modules = modules;
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactions);
        this.enabled = enabled;
    }

    private record Target(UUID organizationId, UUID farmId, UUID digesterId) {
    }

    @Scheduled(cron = "0 35 * * * *")
    void scheduled() {
        if (enabled) sweep();
    }

    void sweep() {
        List<Target> targets = jdbc.query("select f.organization_id, d.farm_id, d.id from biogas_digesters d"
                        + " join farms f on f.id = d.farm_id",
                (rs, i) -> new Target(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class)));
        for (Target t : targets) {
            try {
                if (modules.isEnabled(t.organizationId(), "livestock")) check(t.farmId(), t.digesterId());
            } catch (RuntimeException e) {
                WorkerRun.failed(e);
                log.warn("biogas output check failed for digester {}", t.digesterId(), e);
            }
        }
    }

    /** Raises, refreshes or resolves the alert of one digester. */
    public void check(UUID farmId, UUID digesterId) {
        tx.executeWithoutResult(s -> evaluate(farmId, digesterId));
    }

    private void evaluate(UUID farmId, UUID digesterId) {
        // the row lock stops two instances from raising the same alert
        List<Map<String, Object>> rows = jdbc.queryForList("select code, retired_on from biogas_digesters"
                + " where id = ? and farm_id = ? for update", digesterId, farmId);
        if (rows.isEmpty()) return;
        String code = (String) rows.get(0).get("code");
        LocalDate today = lots.farmToday(farmId);
        String dedupKey = farmId + ":" + CODE + ":" + digesterId;
        AnomalyAlert live = alerts.selectOne(new LambdaQueryWrapper<AnomalyAlert>()
                .eq(AnomalyAlert::getDedupKey, dedupKey)
                .in(AnomalyAlert::getStatus, AlertLifecycle.OPEN, AlertLifecycle.ACKNOWLEDGED));

        List<AlertDraft> fired = List.of();
        if (rows.get(0).get("retired_on") == null) {
            Map<String, Object> cfg = configs.resolveForFarm("biogas_output_alert", today, farmId).getConfig();
            int recentDays = number(cfg, "recent_days");
            int baselineDays = number(cfg, "baseline_days");
            LocalDate recentFrom = today.minusDays(recentDays);
            Map<LocalDate, BigDecimal> gas = values.dailyGas(farmId, digesterId,
                    recentFrom.minusDays(baselineDays), today.minusDays(1));
            List<BigDecimal> recent = gas.entrySet().stream().filter(e -> !e.getKey().isBefore(recentFrom))
                    .map(Map.Entry::getValue).toList();
            List<BigDecimal> baseline = gas.entrySet().stream().filter(e -> e.getKey().isBefore(recentFrom))
                    .map(Map.Entry::getValue).toList();
            if (recent.size() < number(cfg, "min_recent_days") || baseline.size() < number(cfg, "min_baseline_days")) {
                return; // not enough readings to say anything either way
            }
            BigDecimal now = mean(recent);
            BigDecimal before = mean(baseline);
            if (before.signum() == 0) return;
            BigDecimal dropPct = before.subtract(now).multiply(BigDecimal.valueOf(100))
                    .divide(before, 1, RoundingMode.HALF_UP);
            if (dropPct.compareTo(BigDecimal.valueOf(number(cfg, "drop_pct"))) >= 0) {
                String message = "Gas from digester " + code + " averages " + now.toPlainString()
                        + " m³ a day, " + dropPct.toPlainString() + "% below the " + before.toPlainString()
                        + " m³ before; check feeding, leaks and the meter";
                fired = List.of(new AlertDraft(CODE, AlertDraft.WARNING, message,
                        Map.of("digesterId", digesterId.toString(), "digesterCode", code,
                                "recentAvgM3", now, "baselineAvgM3", before, "dropPct", dropPct)));
            }
        }
        if (live == null && fired.isEmpty()) return;
        // seen today with the same severity: leave it, so hourly runs do not inflate the count
        if (live != null && !fired.isEmpty() && live.getLastSeenDate().equals(today)) return;
        List<AlertLifecycle.LiveAlert> current = live == null ? List.of()
                : List.of(new AlertLifecycle.LiveAlert(live.getId(), CODE, live.getSeverity(), live.getStatus()));
        applier.apply(farmId, null, today, null, AlertLifecycle.plan(current, fired, true), c -> dedupKey);
    }

    private static int number(Map<String, Object> cfg, String key) {
        return ((Number) cfg.get(key)).intValue();
    }

    private static BigDecimal mean(List<BigDecimal> values) {
        return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(values.size()), 3, RoundingMode.HALF_UP);
    }
}
