# Backend Operational Monitoring & Alerting Guide

Bumi Agropastura exposes lightweight, bounded operational metrics via Micrometer and Spring Boot Actuator without adding extra `@Scheduled` threads.

## 1. Exposed Endpoints & Security

| Endpoint | Auth | Purpose |
| --- | --- | --- |
| `/actuator/health` | Public (status-only) | Overall health status (`UP` / `DOWN`). Detailed breakdown is hidden unless authorized (`show-details: when-authorized`). |
| `/actuator/health/liveness` | Public (status-only) | Container liveness probe. |
| `/actuator/health/readiness` | Public (status-only) | Load-balancer readiness probe. |
| `/actuator/metrics` | Authenticated (JWT) | Micrometer metric index and individual metric values (e.g., `/actuator/metrics/bumi.jobs.backlog`). |

`OperationalHealthIndicator` (component name `operational`) always reports `UP` so a failed background job alerts monitoring without flapping `/actuator/health/readiness`. When authorized, its details include `queueStatus` (`ok` / `degraded` / `unavailable`), queue counts, and telemetry lag.

## 2. Metrics Catalog

All gauges read from a single in-memory snapshot cached for `bumi.ops.metrics-cache-ttl` (default `PT30S`). Repeated scrapes never hammer PostgreSQL.

| Metric | Tags | Description |
| --- | --- | --- |
| `bumi.jobs.backlog` | `queue="calc_jobs"`, `status="pending\|running\|stale\|failed"` | Calculation job queue counts (`stale` = `running` longer than `bumi.ops.stale-job-after`, default `PT15M`). |
| `bumi.jobs.backlog` | `queue="domain_events_outbox"`, `status="pending\|failed"` | Outbox event queue counts. |
| `bumi.jobs.backlog` | `queue="spatial_processing_runs"`, `status="queued\|running\|stale\|failed"` | GIS / raster processing pipeline run counts. |
| `bumi.jobs.backlog` | `queue="notification_deliveries"`, `status="pending\|failed"` | Push / WhatsApp delivery queue counts. |
| `bumi.telemetry.active_devices` | — | Count of `devices` with `status = 'active'`. |
| `bumi.telemetry.ingestion_lag_seconds` | — | Seconds since latest `telemetry_readings.received_at` (`-1` when no active devices or no readings exist). |
| `bumi.telemetry.aggregation_lag_seconds` | — | Seconds since `aggregation_state.last_hour_end` (`-1` when no active devices or watermark is null). |

### Configuration Environment Variables

| Variable | Default | Purpose |
| --- | --- | --- |
| `BUMI_OPS_METRICS_CACHE_TTL` | `PT30S` | Snapshot cache TTL before re-querying PostgreSQL. |
| `BUMI_OPS_STALE_JOB_AFTER` | `PT15M` | Threshold after which a `running` job is counted as `stale`. |

## 3. Prometheus / Alertmanager Rule Templates

If you scrape via a Prometheus exporter / Micrometer registry or sidecar translating `/actuator/metrics` into Prometheus format, use these baseline alert rules:

```yaml
groups:
  - name: bumi-agropastura-ops
    rules:
      - alert: BumiCalcJobsFailed
        expr: bumi_jobs_backlog{queue="calc_jobs",status="failed"} > 0
        for: 5m
        labels:
          severity: critical
        annotations:
          summary: "Failed calculation jobs detected"
          description: "{{ $value }} calc_jobs rows are in failed state."

      - alert: BumiOutboxDeadLetters
        expr: bumi_jobs_backlog{queue="domain_events_outbox",status="failed"} > 0
        for: 5m
        labels:
          severity: critical
        annotations:
          summary: "Domain event outbox failures detected"
          description: "{{ $value }} domain_events_outbox rows are in failed state."

      - alert: BumiJobsStaleRunning
        expr: bumi_jobs_backlog{status="stale"} > 0
        for: 15m
        labels:
          severity: warning
        annotations:
          summary: "Stale running job detected ({{ $labels.queue }})"
          description: "{{ $value }} rows in {{ $labels.queue }} have been running longer than 15 minutes."

      - alert: BumiNotificationBacklogGrowing
        expr: bumi_jobs_backlog{queue="notification_deliveries",status="pending"} > 100
        for: 15m
        labels:
          severity: warning
        annotations:
          summary: "Notification delivery backlog growing"
          description: "{{ $value }} pending notification deliveries for > 15m."

      - alert: BumiTelemetryIngestionLagHigh
        expr: bumi_telemetry_active_devices > 0 and bumi_telemetry_ingestion_lag_seconds > 900
        for: 10m
        labels:
          severity: warning
        annotations:
          summary: "Sensor ingestion lag exceeds 15m SLA"
          description: "Latest telemetry reading arrived {{ $value }}s ago while active devices exist."

      - alert: BumiBackendReadinessDown
        expr: probe_success{job="bumi-readiness"} == 0
        for: 2m
        labels:
          severity: critical
        annotations:
          summary: "Bumi backend readiness probe is down"
          description: "GET /actuator/health/readiness has been failing for 2 minutes."
```
