package com.bumi.agropastura.ops;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Exposes cached queue backlog and ingestion-lag details under {@code /actuator/health}
 * (visible only when authorized, since {@code show-details: when-authorized}).
 *
 * <p>Always reports {@code UP} so a failed background job alerts monitoring without taking
 * the API server out of readiness rotation.
 */
@Slf4j
@Component("operational")
public class OperationalHealthIndicator implements HealthIndicator {

    private final OperationalMetrics metrics;

    private final WorkerHealth workers;

    public OperationalHealthIndicator(OperationalMetrics metrics, WorkerHealth workers) {
        this.metrics = metrics;
        this.workers = workers;
    }

    @Override
    public Health health() {
        OperationalMetrics.Snapshot s = metrics.snapshot();
        String queueStatus = !s.available()
                ? "unavailable"
                : (s.hasFailuresOrStaleJobs() ? "degraded" : "ok");

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("queueStatus", queueStatus);
        details.put("calcJobs", Map.of(
                "pending", s.calcJobsPending(),
                "running", s.calcJobsRunning(),
                "stale", s.calcJobsStale(),
                "failed", s.calcJobsFailed()));
        details.put("domainEventsOutbox", Map.of(
                "pending", s.outboxPending(),
                "failed", s.outboxFailed()));
        details.put("spatialProcessingRuns", Map.of(
                "queued", s.spatialQueued(),
                "running", s.spatialRunning(),
                "stale", s.spatialStale(),
                "failed", s.spatialFailed()));
        details.put("notificationDeliveries", Map.of(
                "pending", s.notificationsPending(),
                "failed", s.notificationsFailed()));
        details.put("telemetry", Map.of(
                "activeDevices", s.activeDevices(),
                "ingestionLagSeconds", s.ingestionLagSeconds(),
                "aggregationLagSeconds", s.aggregationLagSeconds()));
        if (s.capturedAt() != null) {
            details.put("capturedAt", s.capturedAt().toString());
        }
        addWorkers(details);
        return Health.up().withDetails(details).build();
    }

    private void addWorkers(Map<String, Object> details) {
        try {
            List<WorkerHealth.WorkerStatus> statuses = workers.statuses();
            boolean degraded = statuses.stream()
                    .anyMatch(w -> w.state().equals("FAILING") || w.state().equals("OVERDUE"));
            details.put("workerStatus", degraded ? "degraded" : "ok");
            details.put("workers", statuses);
        } catch (RuntimeException e) {
            log.warn("Could not read worker health", e);
            details.put("workerStatus", "unavailable");
        }
    }
}
