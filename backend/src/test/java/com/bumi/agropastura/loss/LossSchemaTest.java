package com.bumi.agropastura.loss;

import com.bumi.agropastura.loss.LossDtos.LossRuleDto;
import com.bumi.agropastura.loss.LossDtos.LossType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Migration 146: loss rules, reviews and decisions against the migrated database. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class LossSchemaTest {

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID MANAGER = UUID.fromString("b0000000-0000-0000-0000-000000000002");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired LossRuleService rules;

    @Test
    void savedRuleIsReadBackAndReplaced() {
        rules.save(MANAGER, ORG, new LossRuleDto(LossType.POND_MORTALITY, true, BigDecimal.TEN, null));
        rules.save(MANAGER, ORG, new LossRuleDto(LossType.POND_MORTALITY, false, null, new BigDecimal("2.5")));

        LossRuleDto pond = rules.farmRules(FARM).get(1);
        assertFalse(pond.enabled());
        assertNull(pond.minQuantity());
        assertEquals(0, new BigDecimal("2.5").compareTo(pond.minKg()));
    }

    @Test
    void databaseRefusesARuleSwitchedOnWithoutALimit() {
        refused("insert into loss_rules (organization_id, loss_type, enabled, updated_by)"
                + " values ('" + ORG + "', 'cold_spoilage', true, '" + MANAGER + "')");
    }

    @Test
    void reviewsAndDecisionsAreAppendOnlyAndOnePerRecord() {
        UUID review = UUID.randomUUID();
        String insert = "insert into loss_reviews (id, farm_id, loss_type, record_id, subject_id, loss_day, quantity,"
                + " recorded_by) values (?, ?, 'cattle_death', ?, ?, current_date, 1, ?)";
        UUID record = UUID.randomUUID();
        jdbc.update(insert, review, FARM, record, UUID.randomUUID(), MANAGER);
        jdbc.update("insert into loss_decisions (review_id, farm_id, decision, self_signed, decided_by)"
                + " values (?, ?, 'approved', true, ?)", review, FARM, MANAGER);

        refused("insert into loss_reviews (farm_id, loss_type, record_id, subject_id, loss_day, quantity, recorded_by)"
                + " values ('" + FARM + "', 'cattle_death', '" + record + "', '" + record + "', current_date, 1, '"
                + MANAGER + "')");
        refused("insert into loss_decisions (review_id, farm_id, decision, self_signed, decided_by) values ('"
                + review + "', '" + FARM + "', 'approved', false, '" + MANAGER + "')");
        for (String table : new String[]{"loss_reviews", "loss_decisions"}) {
            refused("update " + table + " set farm_id = farm_id");
            refused("delete from " + table);
        }
    }

    @Test
    void newSubjectAndMovementTypesAreAllowed() {
        String attachments = jdbc.queryForObject("select pg_get_constraintdef(oid) from pg_constraint"
                + " where conname = 'attachments_subject_type_check'", String.class);
        for (String type : new String[]{"goods_receipt", "trip_paper", "livestock_event", "aqua_event",
                "harvest_write_off", "cold_movement"}) {
            assertTrue(attachments.contains("'" + type + "'"), type);
        }
        assertTrue(jdbc.queryForObject("select pg_get_constraintdef(oid) from pg_constraint"
                + " where conname = 'cold_lot_movements_movement_type_check'", String.class).contains("SPOILAGE_OUT"));
    }

    @Test
    void pondPhotosNeedTheAquacultureScope() {
        assertTrue(jdbc.queryForObject("select qual from pg_policies where tablename = 'attachments'"
                + " and policyname = 'attachments_sel'", String.class).contains("aquaculture"));
    }

    @Test
    void apiRoleHasPoliciesAndSignedInUsersOnlyRead() {
        for (String table : new String[]{"loss_rules", "loss_reviews", "loss_decisions"}) {
            assertTrue(jdbc.queryForObject("select has_table_privilege('bumi_api', ?, 'insert')",
                    Boolean.class, table), table);
            assertTrue(jdbc.queryForObject("select has_table_privilege('authenticated', ?, 'select')",
                    Boolean.class, table), table);
            assertFalse(jdbc.queryForObject("select has_table_privilege('authenticated', ?, 'insert')",
                    Boolean.class, table), table);
        }
    }

    /** A savepoint keeps the test transaction usable after the expected failure. */
    private void refused(String sql) {
        jdbc.execute("savepoint s");
        assertThrows(DataAccessException.class, () -> jdbc.execute(sql), sql);
        jdbc.execute("rollback to savepoint s");
    }
}
