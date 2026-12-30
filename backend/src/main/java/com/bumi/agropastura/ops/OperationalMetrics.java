package com.bumi.agropastura.ops;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

/**
 * On-demand Micrometer gauges for operational queues and sensor ingestion lag.
 *
 * <p>Uses a short in-memory TTL cache so repeated scrapes never hammer PostgreSQL,
 * and registers zero {@code @Scheduled} threads (preserving scheduler pool parity).
 */
@Slf4j
@Component
public class OperationalMetrics {

    public static final double NO_VALUE_SENTINEL = -1.0;

    private final JdbcTemplate jdbc;
    private final Duration cacheTtl;
    private final Duration staleAfter;
    private final Clock clock;
    private final AtomicReference<CachedSnapshot> cache = new AtomicReference<>();

    @Autowired
    public OperationalMetrics(
            JdbcTemplate jdbc,
            MeterRegistry registry,
            @Value("${bumi.ops.metrics-cache-ttl:PT30S}") Duration cacheTtl,
            @Value("${bumi.ops.stale-job-after:PT15M}") Duration staleAfter) {
        this(jdbc, registry, cacheTtl, staleAfter, Clock.systemUTC());
    }

    OperationalMetrics(
            JdbcTemplate jdbc,
            MeterRegistry registry,
            Duration cacheTtl,
            Duration staleAfter,
            Clock clock) {
        this.jdbc = jdbc;
        this.cacheTtl = cacheTtl;
        this.staleAfter = staleAfter;
        this.clock = clock;
        registerGauges(registry);
    }

    private void registerGauges(MeterRegistry registry) {
        registerQueueGauge(registry, "calc_jobs", "pending", s -> s.calcJobsPending);
        registerQueueGauge(registry, "calc_jobs", "running", s -> s.calcJobsRunning);
        registerQueueGauge(registry, "calc_jobs", "stale", s -> s.calcJobsStale);
        registerQueueGauge(registry, "calc_jobs", "failed", s -> s.calcJobsFailed);

        registerQueueGauge(registry, "domain_events_outbox", "pending", s -> s.outboxPending);
        registerQueueGauge(registry, "domain_events_outbox", "failed", s -> s.outboxFailed);

        registerQueueGauge(registry, "spatial_processing_runs", "queued", s -> s.spatialQueued);
        registerQueueGauge(registry, "spatial_processing_runs", "running", s -> s.spatialRunning);
        registerQueueGauge(registry, "spatial_processing_runs", "stale", s -> s.spatialStale);
        registerQueueGauge(registry, "spatial_processing_runs", "failed", s -> s.spatialFailed);

        registerQueueGauge(registry, "notification_deliveries", "pending", s -> s.notificationsPending);
        registerQueueGauge(registry, "notification_deliveries", "failed", s -> s.notificationsFailed);

        Gauge.builder("bumi.telemetry.active_devices", this, m -> m.snapshot().activeDevices)
                .description("Count of active IoT devices")
                .register(registry);

        Gauge.builder("bumi.telemetry.ingestion_lag_seconds", this, m -> m.snapshot().ingestionLagSeconds)
                .description("Seconds since latest telemetry_readings.received_at (-1 if no active devices or readings)")
                .register(registry);

        Gauge.builder("bumi.telemetry.aggregation_lag_seconds", this, m -> m.snapshot().aggregationLagSeconds)
                .description("Seconds since aggregation_state.last_hour_end (-1 if no active devices or watermark)")
                .register(registry);
    }

    private void registerQueueGauge(
            MeterRegistry registry,
            String queue,
            String status,
            java.util.function.ToLongFunction<Snapshot> extractor) {
        Gauge.builder("bumi.jobs.backlog", this, m -> extractor.applyAsLong(m.snapshot()))
                .tag("queue", queue)
                .tag("status", status)
                .description("Operational queue row count by queue and status")
                .register(registry);
    }

    /** Returns a cached snapshot, refreshing at most once per {@link #cacheTtl}. */
    public Snapshot snapshot() {
        Instant now = clock.instant();
        CachedSnapshot existing = cache.get();
        if (existing != null && Duration.between(existing.capturedAt, now).compareTo(cacheTtl) < 0) {
            return existing.snapshot;
        }
        synchronized (this) {
            existing = cache.get();
            if (existing != null && Duration.between(existing.capturedAt, now).compareTo(cacheTtl) < 0) {
                return existing.snapshot;
            }
            Snapshot fresh = querySnapshot(now, existing == null ? Snapshot.empty() : existing.snapshot);
            cache.set(new CachedSnapshot(now, fresh));
            return fresh;
        }
    }

    private Snapshot querySnapshot(Instant now, Snapshot fallback) {
        Instant staleCutoff = now.minus(staleAfter);
        try {
            Snapshot row = jdbc.queryForObject("""
                select
                  (select count(*) from calc_jobs where status = 'pending') as calc_pending,
                  (select count(*) from calc_jobs where status = 'running') as calc_running,
                  (select count(*) from calc_jobs where status = 'running' and started_at is not null and started_at < ?) as calc_stale,
                  (select count(*) from calc_jobs where status = 'failed') as calc_failed,
                  (select count(*) from domain_events_outbox where status = 'pending') as outbox_pending,
                  (select count(*) from domain_events_outbox where status = 'failed') as outbox_failed,
                  (select count(*) from spatial_processing_runs where status = 'queued') as spatial_queued,
                  (select count(*) from spatial_processing_runs where status = 'running') as spatial_running,
                  (select count(*) from spatial_processing_runs where status = 'running' and started_at is not null and started_at < ?) as spatial_stale,
                  (select count(*) from spatial_processing_runs where status = 'failed') as spatial_failed,
                  (select count(*) from notification_deliveries where status = 'pending') as notif_pending,
                  (select count(*) from notification_deliveries where status = 'failed') as notif_failed,
                  (select count(*) from devices where status = 'active') as active_devices,
                  (select max(received_at) from telemetry_readings) as latest_received_at,
                  (select last_hour_end from aggregation_state where id = 1) as last_hour_end
                """,
                (rs, rowNum) -> {
                    long activeDevices = rs.getLong("active_devices");
                    Timestamp latestReceived = rs.getTimestamp("latest_received_at");
                    Timestamp lastHourEnd = rs.getTimestamp("last_hour_end");
                    double ingestionLag = activeDevices > 0 && latestReceived != null
                            ? Math.max(0.0, Duration.between(latestReceived.toInstant(), now).toSeconds())
                            : NO_VALUE_SENTINEL;
                    double aggregationLag = activeDevices > 0 && lastHourEnd != null
                            ? Math.max(0.0, Duration.between(lastHourEnd.toInstant(), now).toSeconds())
                            : NO_VALUE_SENTINEL;
                    return new Snapshot(
                            rs.getLong("calc_pending"),
                            rs.getLong("calc_running"),
                            rs.getLong("calc_stale"),
                            rs.getLong("calc_failed"),
                            rs.getLong("outbox_pending"),
                            rs.getLong("outbox_failed"),
                            rs.getLong("spatial_queued"),
                            rs.getLong("spatial_running"),
                            rs.getLong("spatial_stale"),
                            rs.getLong("spatial_failed"),
                            rs.getLong("notif_pending"),
                            rs.getLong("notif_failed"),
                            activeDevices,
                            ingestionLag,
                            aggregationLag,
                            now,
                            true);
                },
                Timestamp.from(staleCutoff),
                Timestamp.from(staleCutoff));
            return row != null ? row : fallback;
        } catch (RuntimeException ex) {
            log.warn("Failed to refresh operational metrics snapshot: {}", ex.getMessage());
            return fallback.withCollectionError();
        }
    }

    private record CachedSnapshot(Instant capturedAt, Snapshot snapshot) {}

    public record Snapshot(
            long calcJobsPending,
            long calcJobsRunning,
            long calcJobsStale,
            long calcJobsFailed,
            long outboxPending,
            long outboxFailed,
            long spatialQueued,
            long spatialRunning,
            long spatialStale,
            long spatialFailed,
            long notificationsPending,
            long notificationsFailed,
            long activeDevices,
            double ingestionLagSeconds,
            double aggregationLagSeconds,
            Instant capturedAt,
            boolean available) {

        static Snapshot empty() {
            return new Snapshot(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
                    NO_VALUE_SENTINEL, NO_VALUE_SENTINEL, null, false);
        }

        Snapshot withCollectionError() {
            return new Snapshot(
                    calcJobsPending, calcJobsRunning, calcJobsStale, calcJobsFailed,
                    outboxPending, outboxFailed,
                    spatialQueued, spatialRunning, spatialStale, spatialFailed,
                    notificationsPending, notificationsFailed,
                    activeDevices, ingestionLagSeconds, aggregationLagSeconds,
                    capturedAt, false);
        }

        public boolean hasFailuresOrStaleJobs() {
            return calcJobsFailed > 0
                    || calcJobsStale > 0
                    || outboxFailed > 0
                    || spatialFailed > 0
                    || spatialStale > 0
                    || notificationsFailed > 0;
        }
    }
}
