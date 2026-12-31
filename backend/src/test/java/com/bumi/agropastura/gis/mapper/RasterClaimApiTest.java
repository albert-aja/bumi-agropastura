package com.bumi.agropastura.gis.mapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/** Claiming terrain and satellite runs against the real table (PostGIS). */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = "jdbc:postgresql:.*")
@Transactional
class RasterClaimApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired SpatialQueryDao dao;
    @Autowired JdbcTemplate jdbc;

    UUID farmId;

    @BeforeEach
    void fixtures() {
        UUID org = jdbc.queryForObject("insert into organizations (name) values ('PT Claim') returning id", UUID.class);
        farmId = jdbc.queryForObject("insert into farms (organization_id, code, name, timezone)"
                        + " values (?, ?, 'Farm Claim', 'UTC') returning id",
                UUID.class, org, "CL-" + UUID.randomUUID().toString().substring(0, 6));
        jdbc.update("update spatial_processing_runs set status = 'cancelled' where status in ('queued', 'running')");
    }

    private UUID run(String pipeline, String status, Integer startedMinutesAgo) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into spatial_processing_runs (id, farm_id, pipeline_key, status, idempotency_key, started_at)"
                        + " values (?, ?, ?, ?, ?, now() - make_interval(mins => ?::int))",
                id, farmId, pipeline, status, "claim-" + id, startedMinutesAgo);
        return id;
    }

    private void claimsQueuedAndStaleRuns(String pipeline, Supplier<Optional<SpatialQueryDao.ClaimedRun>> claim) {
        run(pipeline, "running", 5);
        assertThat(claim.get()).as("a run started 5 minutes ago is still being worked on").isEmpty();

        UUID stale = run(pipeline, "running", 20);
        assertThat(claim.get()).map(SpatialQueryDao.ClaimedRun::runId).contains(stale);

        jdbc.update("update spatial_processing_runs set status = 'cancelled' where id = ?", stale);
        UUID queued = run(pipeline, "queued", null);
        assertThat(claim.get()).map(SpatialQueryDao.ClaimedRun::runId).contains(queued);
    }

    @Test
    void terrainRuns() {
        claimsQueuedAndStaleRuns("terrain_zonal_v1", dao::claimNextQueuedTerrainRun);
    }

    @Test
    void satelliteRuns() {
        claimsQueuedAndStaleRuns("sentinel2_indices_v1", dao::claimNextQueuedSatelliteRun);
    }
}
