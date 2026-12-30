package com.bumi.agropastura.ops;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Exposes cached queue backlog and ingestion-lag details under {@code /actuator/health}
 * (visible only when authorized, since {@code show-details: when-authorized}).
 *
 * <p>Always reports {@code UP} so a failed background job alerts monitoring without taking
 * the API server out of readiness rotation.
 */
@Component("operational")
public class OperationalHealthIndicator implements HealthIndicator {

    private final OperationalMetrics metrics;

    public OperationalHealthIndicator(OperationalMetrics metrics) {
        this.metrics = metrics;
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
        return Health.up().withDetails(details).build();
    }
}
