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
 * Nightly retention, in small batched transactions so locks stay tiny. Raw {@code telemetry_readings} and
 * {@code device_positions} older than {@code bumi.telemetry.retention-days} go, and so do finished technical rows
 * (calculation jobs, idempotency keys, published events, closed notification deliveries) older than
 * {@code bumi.technical-rows.retention-days}. Both default to 180; a value of 0 or less keeps the rows. A night that
 * reaches the batch limit is logged and the rest goes on later nights.
 */
@Slf4j
@Component
public class TelemetryRetentionWorker {

    public record PurgeResult(int readingsDeleted, int positionsDeleted) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate requiresNewTx;
    private final Clock clock;
    private final int retentionDays;
    private final int technicalDays;
    private final int batchSize;
    private final int maxBatches;

    public TelemetryRetentionWorker(
            JdbcTemplate jdbc,
            PlatformTransactionManager txManager,
            Clock clock,
            @Value("${bumi.telemetry.retention-days:180}") int retentionDays,
            @Value("${bumi.technical-rows.retention-days:180}") int technicalDays,
            @Value("${bumi.telemetry.retention-batch-size:5000}") int batchSize,
            @Value("${bumi.telemetry.retention-max-batches:20}") int maxBatches) {
        this.jdbc = jdbc;
        this.requiresNewTx = new TransactionTemplate(txManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
        this.retentionDays = retentionDays;
        this.technicalDays = technicalDays;
        this.batchSize = Math.max(1, batchSize);
        this.maxBatches = Math.max(1, maxBatches);
    }

    @Scheduled(cron = "${bumi.telemetry.retention-cron:0 30 2 * * *}")
    public void scheduledPurge() {
        purgeTechnicalRows();
        if (retentionDays <= 0) return;
        PurgeResult res = purgeExpired();
        if (res.readingsDeleted() > 0 || res.positionsDeleted() > 0) {
            log.info("telemetry retention purged {} readings and {} positions older than {} days",
                    res.readingsDeleted(), res.positionsDeleted(), retentionDays);
        }
    }

    /**
     * Pending work and failed events stay: an administrator can still retry them. The latest finished job of each
     * device stays too, because device health reads when it was last confirmed.
     */
    public void purgeTechnicalRows() {
        if (technicalDays <= 0) return;
        Timestamp cutoff = Timestamp.from(clock.instant().minus(technicalDays, ChronoUnit.DAYS));
        int jobs = deleteInBatches("calc_jobs", "delete from calc_jobs where id in ("
                + "select id from calc_jobs j where j.status in ('done', 'failed') and j.created_at < ?"
                + " and (j.subject_type <> 'device' or j.status <> 'done' or exists (select 1 from calc_jobs n"
                + " where n.module_key = j.module_key and n.subject_type = 'device' and n.subject_id = j.subject_id"
                + " and n.status = 'done' and n.id > j.id))"
                + " limit ?)", cutoff);
        int keys = deleteInBatches("api_idempotency_keys", "delete from api_idempotency_keys where id in ("
                + "select id from api_idempotency_keys where created_at < ? limit ?)", cutoff);
        int events = deleteInBatches("domain_events_outbox", "with gone as ("
                + "select id from domain_events_outbox where status = 'published' and published_at < ? limit ?),"
                + " consumed as (delete from domain_event_consumptions where event_id in (select id from gone))"
                + " delete from domain_events_outbox where id in (select id from gone)", cutoff);
        int deliveries = deleteInBatches("notification_deliveries", "delete from notification_deliveries where id in ("
                + "select id from notification_deliveries where status in ('sent', 'failed', 'expired')"
                + " and created_at < ? limit ?)", cutoff);
        if (jobs + keys + events + deliveries > 0) {
            log.info("retention purged {} jobs, {} idempotency keys, {} events and {} deliveries older than {} days",
                    jobs, keys, events, deliveries, technicalDays);
        }
    }

    public PurgeResult purgeExpired() {
        if (retentionDays <= 0) return new PurgeResult(0, 0);
        return purgeBefore(clock.instant().minus(retentionDays, ChronoUnit.DAYS));
    }

    public PurgeResult purgeBefore(Instant cutoff) {
        Timestamp ts = Timestamp.from(cutoff);
        int readings = deleteInBatches("telemetry_readings",
                "delete from telemetry_readings where id in ("
                        + "select id from telemetry_readings where received_at < ? order by received_at, id limit ?)",
                ts);
        int positions = deleteInBatches("device_positions",
                "delete from device_positions where id in ("
                        + "select id from device_positions where received_at < ? order by received_at, id limit ?)",
                ts);
        return new PurgeResult(readings, positions);
    }

    private int deleteInBatches(String table, String sql, Timestamp cutoff) {
        int total = 0;
        for (int i = 0; i < maxBatches; i++) {
            Integer deleted = requiresNewTx.execute(status -> {
                jdbc.execute("set local bumi.telemetry_retention_purge = 'on'");
                return jdbc.update(sql, cutoff, batchSize);
            });
            int count = deleted == null ? 0 : deleted;
            total += count;
            if (count < batchSize) return total;
        }
        log.warn("retention stopped at its nightly limit after {} rows of {}; older rows remain", total, table);
        return total;
    }
}

