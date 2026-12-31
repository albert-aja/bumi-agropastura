package com.bumi.agropastura;

import com.bumi.agropastura.gis.service.SatelliteWorker;
import com.bumi.agropastura.gis.service.TerrainWorker;
import com.bumi.agropastura.service.TelemetryRetentionWorker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Non-transactional integration tests for R2 (TerrainWorker & SatelliteWorker attempt persistence
 * across uncaught job rollbacks) and R3 (TelemetryRetentionWorker batched purge + append-only guard).
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=true",
        "bumi.gis.satellite-worker-enabled=true",
        "bumi.gis.terrain-worker-delay-ms=3600000",
        "bumi.gis.satellite-worker-delay-ms=3600000",
        "bumi.telemetry.retention-days=180"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class WorkerResiliencePrBTest {

    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID MANAGER = UUID.fromString("b0000000-0000-0000-0000-000000000002");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired TerrainWorker terrainWorker;
    @Autowired SatelliteWorker satelliteWorker;
    @Autowired TelemetryRetentionWorker retentionWorker;

    /** The workers hand the run to the raster executor, so the result is not there when the poll returns. */
    private void awaitFinished(UUID runId) {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline && jdbc.queryForObject("select status in ('queued', 'running')"
                + " from spatial_processing_runs where id = ?", Boolean.class, runId)) {
            java.util.concurrent.locks.LockSupport.parkNanos(50_000_000);
        }
    }

    @Test
    void terrainWorker_preservesAttemptCountAndRecordsFailure_onUncaughtException() {
        UUID runId = UUID.randomUUID();
        UUID missingDataset = UUID.randomUUID();
        jdbc.update("""
                insert into spatial_processing_runs
                    (id, farm_id, pipeline_key, status, source_dataset_id, attempt_count, max_attempts, idempotency_key, requested_by)
                values (?, ?, 'terrain_zonal_v1', 'queued', ?, 0, 3, ?, ?)
                """, runId, FARM, missingDataset, "prb-ter-" + runId, MANAGER);
        terrainWorker.pollAndExecuteOne();
        awaitFinished(runId);

        Map<String, Object> row = jdbc.queryForMap(
                "select status, attempt_count, error_detail from spatial_processing_runs where id = ?", runId);
        assertThat(row.get("status")).isEqualTo("failed");
        assertThat(((Number) row.get("attempt_count")).intValue()).isEqualTo(1);
        assertThat((String) row.get("error_detail")).isNotBlank();
    }

    @Test
    void satelliteWorker_preservesAttemptCountAndRecordsFailure_onUncaughtException() {
        UUID runId = UUID.randomUUID();
        UUID missingObs = UUID.randomUUID();
        jdbc.update("""
                insert into spatial_processing_runs
                    (id, farm_id, pipeline_key, status, source_dataset_id, attempt_count, max_attempts, idempotency_key, requested_by)
                values (?, ?, 'sentinel2_indices_v1', 'queued', ?, 0, 3, ?, ?)
                """, runId, FARM, missingObs, "prb-sat-" + runId, MANAGER);
        satelliteWorker.pollAndExecuteOne();
        awaitFinished(runId);

        Map<String, Object> row = jdbc.queryForMap(
                "select status, attempt_count, error_detail from spatial_processing_runs where id = ?", runId);
        assertThat(row.get("status")).isEqualTo("failed");
        assertThat(((Number) row.get("attempt_count")).intValue()).isEqualTo(1);
        assertThat((String) row.get("error_detail")).isNotBlank();
    }

    @Test
    void telemetryRetentionWorker_purgesExpiredAndKeepsRecent_whileBlockingAdHocDeletes() {
        UUID deviceId = jdbc.queryForObject("select id from devices where farm_id = ? limit 1", UUID.class, FARM);
        Instant now = Instant.now();
        Instant oldTs = now.minus(210, ChronoUnit.DAYS);
        Instant freshTs = now.minus(2, ChronoUnit.DAYS);
        String channel = "prb_ret_" + UUID.randomUUID().toString().substring(0, 8);

        Long oldReadingId = jdbc.queryForObject("""
                insert into telemetry_readings (farm_id, device_id, channel, ts, seq, value, source, quality, received_at)
                values (?, ?, ?, ?, 0, 12.3, 'simulated', 'measured', ?) returning id
                """, Long.class, FARM, deviceId, channel, Timestamp.from(oldTs), Timestamp.from(oldTs));
        Long freshReadingId = jdbc.queryForObject("""
                insert into telemetry_readings (farm_id, device_id, channel, ts, seq, value, source, quality, received_at)
                values (?, ?, ?, ?, 0, 14.5, 'simulated', 'measured', ?) returning id
                """, Long.class, FARM, deviceId, channel, Timestamp.from(freshTs), Timestamp.from(freshTs));

        Long oldPosId = jdbc.queryForObject("""
                insert into device_positions (farm_id, device_id, ts, received_at, lat, lon, source)
                values (?, ?, ?, ?, -6.2, 106.8, 'simulated') returning id
                """, Long.class, FARM, deviceId, Timestamp.from(oldTs), Timestamp.from(oldTs));
        Long freshPosId = jdbc.queryForObject("""
                insert into device_positions (farm_id, device_id, ts, received_at, lat, lon, source)
                values (?, ?, ?, ?, -6.2, 106.8, 'simulated') returning id
                """, Long.class, FARM, deviceId, Timestamp.from(freshTs), Timestamp.from(freshTs));

        try {
            // Ad-hoc deletes without the retention setting must still fail (append-only guard intact)
            assertThatThrownBy(() -> jdbc.update("delete from telemetry_readings where id = ?", oldReadingId))
                    .isInstanceOf(DataAccessException.class);
            assertThatThrownBy(() -> jdbc.update("delete from device_positions where id = ?", oldPosId))
                    .isInstanceOf(DataAccessException.class);

            var res = retentionWorker.purgeExpired();
            assertThat(res.readingsDeleted()).isGreaterThanOrEqualTo(1);
            assertThat(res.positionsDeleted()).isGreaterThanOrEqualTo(1);

            assertThat(jdbc.queryForObject("select count(*) from telemetry_readings where id = ?", Integer.class, oldReadingId)).isZero();
            assertThat(jdbc.queryForObject("select count(*) from telemetry_readings where id = ?", Integer.class, freshReadingId)).isEqualTo(1);
            assertThat(jdbc.queryForObject("select count(*) from device_positions where id = ?", Integer.class, oldPosId)).isZero();
            assertThat(jdbc.queryForObject("select count(*) from device_positions where id = ?", Integer.class, freshPosId)).isEqualTo(1);
        } finally {
            // Clean up fresh test rows using the retention purge cutoff in the future
            retentionWorker.purgeBefore(now.plus(1, ChronoUnit.DAYS));
        }
    }
}

