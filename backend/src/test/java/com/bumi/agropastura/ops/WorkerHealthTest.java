package com.bumi.agropastura.ops;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.Status;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.scheduling.support.ScheduledMethodRunnable;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkerHealthTest {

    private static final Instant NOW = Instant.parse("2026-12-31T12:00:00Z");

    static class Sample {
        public void tick() {}
    }

    private WorkerHealth health(WorkerRunStore.Row... rows) throws Exception {
        ScheduledTask task = mock(ScheduledTask.class);
        when(task.getTask()).thenReturn(new CronTask(new ScheduledMethodRunnable(new Sample(), "tick"), "0 */15 * * * *"));
        ScheduledTaskHolder holder = () -> Set.of(task);
        WorkerRunStore store = mock(WorkerRunStore.class);
        when(store.all()).thenReturn(List.of(rows));
        return new WorkerHealth(store, () -> Stream.of(holder), new SimpleMeterRegistry(),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static WorkerRunStore.Row row(Duration sinceSuccess, Duration sinceFailure) {
        return new WorkerRunStore.Row("Sample.tick",
                sinceSuccess == null ? null : NOW.minus(sinceSuccess),
                sinceFailure == null ? null : NOW.minus(sinceFailure),
                sinceFailure == null ? null : "IllegalStateException", 0);
    }

    private static String state(WorkerHealth health) {
        return health.statuses().get(0).state();
    }

    @Test
    void overdueAfterTwiceTheIntervalPlusTenMinutes() throws Exception {
        assertEquals("OK", state(health(row(Duration.ofMinutes(40), null))));
        assertEquals("OVERDUE", state(health(row(Duration.ofMinutes(41), null))));
    }

    @Test
    void failingWhenTheLastFailureIsNewerThanTheLastSuccess() throws Exception {
        assertEquals("FAILING", state(health(row(Duration.ofMinutes(20), Duration.ofMinutes(5)))));
        assertEquals("OK", state(health(row(Duration.ofMinutes(5), Duration.ofMinutes(20)))));
        assertEquals("FAILING", state(health(row(null, Duration.ofMinutes(5)))));
    }

    @Test
    void waitingWhenTheWorkerHasNoRowYet() throws Exception {
        assertEquals("WAITING", state(health()));
    }

    @Test
    void healthStaysUpAndSaysDegradedWhenAWorkerFails() throws Exception {
        Health result = new OperationalHealthIndicator(mockMetrics(), health(row(null, Duration.ofMinutes(5)))).health();
        assertEquals(Status.UP, result.getStatus());
        assertEquals("degraded", result.getDetails().get("workerStatus"));
        assertTrue(result.getDetails().get("workers").toString().contains("Sample.tick"));
    }

    private static OperationalMetrics mockMetrics() {
        OperationalMetrics metrics = mock(OperationalMetrics.class);
        when(metrics.snapshot()).thenReturn(OperationalMetrics.Snapshot.empty());
        return metrics;
    }
}
