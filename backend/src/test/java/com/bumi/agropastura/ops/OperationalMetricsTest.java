package com.bumi.agropastura.ops;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.Status;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Unit tests for cached operational metrics and health indicator (no DB needed). */
class OperationalMetricsTest {

    private static ResultSet mockRow(
            long calcPending, long calcRunning, long calcStale, long calcFailed,
            long outboxPending, long outboxFailed,
            long spatialQueued, long spatialRunning, long spatialStale, long spatialFailed,
            long notifPending, long notifFailed,
            long activeDevices,
            Timestamp latestReceivedAt,
            Timestamp lastHourEnd) throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("calc_pending")).thenReturn(calcPending);
        when(rs.getLong("calc_running")).thenReturn(calcRunning);
        when(rs.getLong("calc_stale")).thenReturn(calcStale);
        when(rs.getLong("calc_failed")).thenReturn(calcFailed);
        when(rs.getLong("outbox_pending")).thenReturn(outboxPending);
        when(rs.getLong("outbox_failed")).thenReturn(outboxFailed);
        when(rs.getLong("spatial_queued")).thenReturn(spatialQueued);
        when(rs.getLong("spatial_running")).thenReturn(spatialRunning);
        when(rs.getLong("spatial_stale")).thenReturn(spatialStale);
        when(rs.getLong("spatial_failed")).thenReturn(spatialFailed);
        when(rs.getLong("notif_pending")).thenReturn(notifPending);
        when(rs.getLong("notif_failed")).thenReturn(notifFailed);
        when(rs.getLong("active_devices")).thenReturn(activeDevices);
        when(rs.getTimestamp("latest_received_at")).thenReturn(latestReceivedAt);
        when(rs.getTimestamp("last_hour_end")).thenReturn(lastHourEnd);
        return rs;
    }

    @Test
    void registersAllGauges_reportsBacklogFailuresAndLag_andCachesWithinTtl() throws Exception {
        Instant t0 = Instant.parse("2026-12-30T03:00:00Z");
        MutableClock clock = new MutableClock(t0);
        AtomicInteger queries = new AtomicInteger();

        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), any(RowMapper.class), any(), any()))
                .thenAnswer(inv -> {
                    queries.incrementAndGet();
                    @SuppressWarnings("unchecked")
                    RowMapper<OperationalMetrics.Snapshot> mapper = inv.getArgument(1);
                    ResultSet rs = mockRow(
                            4, 2, 1, 3,
                            7, 2,
                            5, 1, 0, 1,
                            9, 4,
                            12,
                            Timestamp.from(t0.minusSeconds(180)),
                            Timestamp.from(t0.minusSeconds(3600)));
                    return mapper.mapRow(rs, 0);
                });

        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        OperationalMetrics metrics = new OperationalMetrics(
                jdbc, registry, Duration.ofSeconds(30), Duration.ofMinutes(15), clock);

        assertEquals(4.0, registry.get("bumi.jobs.backlog").tags("queue", "calc_jobs", "status", "pending").gauge().value());
        assertEquals(2.0, registry.get("bumi.jobs.backlog").tags("queue", "calc_jobs", "status", "running").gauge().value());
        assertEquals(1.0, registry.get("bumi.jobs.backlog").tags("queue", "calc_jobs", "status", "stale").gauge().value());
        assertEquals(3.0, registry.get("bumi.jobs.backlog").tags("queue", "calc_jobs", "status", "failed").gauge().value());
        assertEquals(2.0, registry.get("bumi.jobs.backlog").tags("queue", "domain_events_outbox", "status", "failed").gauge().value());
        assertEquals(5.0, registry.get("bumi.jobs.backlog").tags("queue", "spatial_processing_runs", "status", "queued").gauge().value());
        assertEquals(4.0, registry.get("bumi.jobs.backlog").tags("queue", "notification_deliveries", "status", "failed").gauge().value());
        assertEquals(12.0, registry.get("bumi.telemetry.active_devices").gauge().value());
        assertEquals(180.0, registry.get("bumi.telemetry.ingestion_lag_seconds").gauge().value());
        assertEquals(3600.0, registry.get("bumi.telemetry.aggregation_lag_seconds").gauge().value());

        // Within 30s TTL, repeated scrapes reuse cached snapshot.
        assertEquals(1, queries.get());

        // After TTL expires, next scrape refreshes snapshot.
        clock.advance(Duration.ofSeconds(31));
        assertEquals(4.0, registry.get("bumi.jobs.backlog").tags("queue", "calc_jobs", "status", "pending").gauge().value());
        assertEquals(2, queries.get());

        // Health indicator stays UP (non-flapping readiness) with degraded queueStatus.
        Health health = new OperationalHealthIndicator(metrics, mock(WorkerHealth.class)).health();
        assertEquals(Status.UP, health.getStatus());
        assertEquals("degraded", health.getDetails().get("queueStatus"));
        assertEquals(2, queries.get());
    }

    @Test
    void returnsSentinelWhenNoActiveDevices() throws Exception {
        Instant t0 = Instant.parse("2026-12-30T03:00:00Z");
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), any(RowMapper.class), any(), any()))
                .thenAnswer(inv -> {
                    @SuppressWarnings("unchecked")
                    RowMapper<OperationalMetrics.Snapshot> mapper = inv.getArgument(1);
                    ResultSet rs = mockRow(
                            0, 0, 0, 0,
                            0, 0,
                            0, 0, 0, 0,
                            0, 0,
                            0,
                            Timestamp.from(t0.minusSeconds(999)),
                            null);
                    return mapper.mapRow(rs, 0);
                });

        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        OperationalMetrics metrics = new OperationalMetrics(
                jdbc, registry, Duration.ofSeconds(30), Duration.ofMinutes(15),
                Clock.fixed(t0, ZoneOffset.UTC));

        assertEquals(OperationalMetrics.NO_VALUE_SENTINEL,
                registry.get("bumi.telemetry.ingestion_lag_seconds").gauge().value());
        assertEquals(OperationalMetrics.NO_VALUE_SENTINEL,
                registry.get("bumi.telemetry.aggregation_lag_seconds").gauge().value());

        Health health = new OperationalHealthIndicator(metrics, mock(WorkerHealth.class)).health();
        assertEquals(Status.UP, health.getStatus());
        assertEquals("ok", health.getDetails().get("queueStatus"));
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        MutableClock(Instant initial) {
            this.current = initial;
        }

        void advance(Duration d) {
            current = current.plus(d);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
