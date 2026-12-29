package com.bumi.agropastura.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * R3 retention worker: purges raw {@code telemetry_readings} and {@code device_positions} older than
 * {@code bumi.telemetry.retention-days} (default 180) in small batched transactions so locks stay tiny.
 * Setting {@code bumi.telemetry.retention-days <= 0} disables purging.
 */
@Slf4j
@Component
public class TelemetryRetentionWorker {

    public record PurgeResult(int readingsDeleted, int positionsDeleted) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate requiresNewTx;
    private final Clock clock;
    private final int retentionDays;
    private final int batchSize;
    private final int maxBatches;

    public TelemetryRetentionWorker(
            JdbcTemplate jdbc,
            PlatformTransactionManager txManager,
            Clock clock,
            @Value("${bumi.telemetry.retention-days:180}") int retentionDays,
            @Value("${bumi.telemetry.retention-batch-size:5000}") int batchSize,
            @Value("${bumi.telemetry.retention-max-batches:20}") int maxBatches) {
        this.jdbc = jdbc;
        this.requiresNewTx = new TransactionTemplate(txManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
        this.retentionDays = retentionDays;
        this.batchSize = Math.max(1, batchSize);
        this.maxBatches = Math.max(1, maxBatches);
    }

    @Scheduled(cron = "${bumi.telemetry.retention-cron:0 30 2 * * *}")
    public void scheduledPurge() {
        if (retentionDays <= 0) return;
        PurgeResult res = purgeExpired();
        if (res.readingsDeleted() > 0 || res.positionsDeleted() > 0) {
            log.info("telemetry retention purged {} readings and {} positions older than {} days",
                    res.readingsDeleted(), res.positionsDeleted(), retentionDays);
        }
    }

    public PurgeResult purgeExpired() {
        if (retentionDays <= 0) return new PurgeResult(0, 0);
        return purgeBefore(clock.instant().minus(retentionDays, ChronoUnit.DAYS));
    }

    public PurgeResult purgeBefore(Instant cutoff) {
        Timestamp ts = Timestamp.from(cutoff);
        int readings = deleteInBatches(
                "delete from telemetry_readings where id in ("
                        + "select id from telemetry_readings where received_at < ? order by received_at, id limit ?)",
                ts);
        int positions = deleteInBatches(
                "delete from device_positions where id in ("
                        + "select id from device_positions where received_at < ? order by received_at, id limit ?)",
                ts);
        return new PurgeResult(readings, positions);
    }

    private int deleteInBatches(String sql, Timestamp cutoff) {
        int total = 0;
        for (int i = 0; i < maxBatches; i++) {
            Integer deleted = requiresNewTx.execute(status -> {
                jdbc.execute("set local bumi.telemetry_retention_purge = 'on'");
                return jdbc.update(sql, cutoff, batchSize);
            });
            int count = deleted == null ? 0 : deleted;
            total += count;
            if (count < batchSize) break;
        }
        return total;
    }
}

