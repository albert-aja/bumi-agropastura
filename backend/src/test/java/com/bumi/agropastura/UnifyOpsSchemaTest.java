package com.bumi.agropastura;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

/** Migration 026: the columns and seed rows the web and mobile slices need. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class UnifyOpsSchemaTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;

    @Test
    void newColumnsAndSeedExist() {
        assertEquals(2, jdbc.queryForObject("select max(version) from field_report_templates"
                + " where code='PROBLEM' and organization_id is null", Integer.class));
        assertEquals("Hama", jdbc.queryForObject("select fields->0->'optionLabels'->'pest'->>'labelId'"
                + " from field_report_templates where code='PROBLEM' and version=2 and organization_id is null",
                String.class));
        jdbc.queryForList("select capacity from livestock_pens");
        jdbc.queryForList("select equipment_id, group_id from work_orders");
        jdbc.queryForList("select storage_provider, storage_key from attachments");
        assertEquals(4, jdbc.queryForObject("select count(*) from user_profiles where user_id::text like 'b0000000-%'",
                Integer.class));
    }

    @Test
    void workOrderTakesOneTargetOnly() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "update work_orders set equipment_id='00000000-0000-0000-0020-000000000001'"
                        + " where id='00000000-0000-0000-0010-000000000101'"));
    }
}
