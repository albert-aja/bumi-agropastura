package com.bumi.agropastura.fire;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

/** Migration 043: fire watch tables, one row per hot spot, and read-only access for users. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class FireSchemaTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;

    private UUID farm() {
        return jdbc.queryForObject("select id from farms order by id limit 1", UUID.class);
    }

    @Test
    void sameHotspotIsStoredOnce() {
        String sql = "insert into fire_hotspots (farm_id, source, acquired_at, latitude, longitude, confidence,"
                + " distance_km, bearing) values (?, 'VIIRS_SNPP_NRT', '2026-09-01T06:00:00Z', 1.5, 102.1,"
                + " 'high', 3.2, 'NE')";
        jdbc.update(sql, farm());
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(sql, farm()));
    }

    @Test
    void usersCannotWritePatrols() {
        jdbc.execute("set local role authenticated");
        assertThrows(DataAccessException.class, () -> jdbc.update(
                "insert into fire_patrols (id, farm_id, started_by, started_at) values (?, ?, ?, now())",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));
    }

    @Test
    void outsiderSeesNoPatrols() {
        jdbc.update("insert into fire_patrols (id, farm_id, started_by, started_at) values (?, ?, ?, now())",
                UUID.randomUUID(), farm(), UUID.randomUUID());
        jdbc.queryForObject("select set_config('request.jwt.claim.sub', ?, true)", String.class,
                UUID.randomUUID().toString());
        jdbc.execute("set local role authenticated");
        assertEquals(0, jdbc.queryForObject("select count(*) from fire_patrols", Integer.class));
    }

    @Test
    void photosMayBelongToAStop() {
        assertEquals(true, jdbc.queryForObject("select pg_get_constraintdef(oid) like '%fire_stop%'"
                + " from pg_constraint where conname = 'attachments_subject_type_check'", Boolean.class));
    }
}
