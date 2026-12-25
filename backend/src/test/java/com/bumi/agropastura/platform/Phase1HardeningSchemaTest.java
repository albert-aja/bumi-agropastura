package com.bumi.agropastura.platform;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** DB-gated schema test for 038_phase1_hardening.sql. The expected failure comes last: it aborts the transaction. */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class Phase1HardeningSchemaTest {

    static final List<String> SUBJECTS =
            List.of("zone", "batch", "herd", "lot", "cold_room", "device", "irrigation_line", "pump", "farm");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;

    UUID org, farm;

    @BeforeEach
    void fixtures() {
        org = jdbc.queryForObject("insert into organizations (name) values ('T') returning id", UUID.class);
        farm = jdbc.queryForObject("insert into farms (organization_id, code, name) values (?, 'F', 'F') returning id",
                UUID.class, org);
    }

    private void config(int version, UUID organization, String from) {
        jdbc.update("""
                insert into calc_config_versions (module, version, config, organization_id, effective_from)
                values ('test.hardening', ?, '{}'::jsonb, ?, ?::date)""", version, organization, from);
    }

    @Test
    void config_oneGlobalRowPerModuleAndDate() {
        config(1, null, "2026-01-01");
        config(2, null, "2026-01-02");
        config(3, org, "2026-01-01");   // an organization's own config may start on the same day
        assertThrows(DuplicateKeyException.class, () -> config(4, null, "2026-01-01"));
    }

    @Test
    void config_oneRowPerOrganizationModuleAndDate() {
        config(1, org, "2026-01-01");
        assertThrows(DuplicateKeyException.class, () -> config(2, org, "2026-01-01"));
    }

    private void job(String subjectType, UUID run) {
        jdbc.update("""
                insert into calc_jobs (farm_id, module_key, subject_type, subject_id, period_date, origin_date, reason, run_id)
                values (?, 'm', ?, ?, '2026-03-01', '2026-03-01', 'manual', ?)""", farm, subjectType, UUID.randomUUID(), run);
    }

    private UUID run() {
        return jdbc.queryForObject("""
                insert into calculation_runs (farm_id, subject_type, subject_id, calc_date, module, calc_config_version_id,
                                              idempotency_key, status)
                select ?, 'farm', ?, '2026-03-01', 'm', id, ?, 'completed' from calc_config_versions
                where module = 'water_balance' and version = 1 returning id""",
                UUID.class, farm, farm, "k-" + UUID.randomUUID());
    }

    @Test
    void job_runMustExist() {
        job("farm", null);
        job("farm", run());
        assertThrows(DataIntegrityViolationException.class, () -> job("farm", UUID.randomUUID()));
    }

    @Test
    void job_subjectTypeIsListed() {
        SUBJECTS.forEach(s -> job(s, null));
        assertThrows(DataIntegrityViolationException.class, () -> job("tank", null));
    }

    private void result(String subjectType) {
        jdbc.update("""
                insert into calculation_results (run_id, farm_id, module_key, subject_type, subject_id, period_start,
                                                 period_end, acceptance_status)
                values (?, ?, 'm', ?, ?, '2026-03-01T00:00:00Z', '2026-03-02T00:00:00Z', 'accepted')""",
                run(), farm, subjectType, UUID.randomUUID());
    }

    @Test
    void result_subjectTypeIsListed() {
        SUBJECTS.forEach(this::result);
        assertThrows(DataIntegrityViolationException.class, () -> result("tank"));
    }

    private void feature(String quality, String column, Integer value) {
        jdbc.update("""
                insert into telemetry_features (farm_id, subject_type, subject_id, channel, period_type, period_start,
                                                period_end, sample_count, completeness, quality, %s)
                values (?, 'zone', ?, 'temp_c', 'hour', '2026-03-01T00:00:00Z', '2026-03-01T01:00:00Z', 3, 0.25, ?, ?)"""
                .formatted(column), farm, UUID.randomUUID(), quality, value);
    }

    @Test
    void feature_missingHasNoValues() {
        for (String column : List.of("min_value", "max_value", "mean_value", "sum_value", "time_above_min")) {
            feature("measured", column, 0);
            feature("missing", column, null);
            jdbc.execute("savepoint s");
            assertThrows(DataIntegrityViolationException.class, () -> feature("missing", column, 0), column);
            jdbc.execute("rollback to savepoint s");
        }
    }

    @Test
    void readings_haveTheKeysetIndex() {
        assertTrue(jdbc.queryForObject("select indexdef from pg_indexes where indexname = 'idx_telemetry_readings_received_id'",
                String.class).endsWith("(received_at, id)"));
    }
}
