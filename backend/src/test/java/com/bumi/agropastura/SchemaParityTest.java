package com.bumi.agropastura;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Live PostgreSQL schema-parity guard against the migrated database (D1, D3, D25).
 * Runs whenever BUMI_IT_DB_URL is set. Prevents silent SQL drift against nonexistent tables/columns.
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class SchemaParityTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;

    private boolean tableExists(String name) {
        Integer n = jdbc.queryForObject(
                "select count(*) from information_schema.tables where table_schema = 'public' and table_name = ?",
                Integer.class, name);
        return n != null && n > 0;
    }

    private boolean columnExists(String table, String column) {
        Integer n = jdbc.queryForObject(
                "select count(*) from information_schema.columns"
                        + " where table_schema = 'public' and table_name = ? and column_name = ?",
                Integer.class, table, column);
        return n != null && n > 0;
    }

    @Test
    void wave1aTablesAndColumnsMatchMigratedSchema() {
        // D1 feeding views & status tables
        assertTrue(tableExists("current_lvs_feeding_stock"));
        assertTrue(tableExists("current_aqua_feeding_stock"));
        assertFalse(tableExists("livestock_feedings"), "livestock_feedings must not be assumed to exist");
        assertTrue(tableExists("anomaly_alerts"));
        assertFalse(tableExists("alerts"), "alerts table does not exist; use anomaly_alerts");
        assertTrue(tableExists("irrigation_plans"));

        // D3 columns
        assertTrue(columnExists("blocks", "is_active"));
        assertFalse(columnExists("animal_groups", "head_count"), "animal_groups has no head_count column");
        assertTrue(columnExists("inv_lots", "id"));
        assertFalse(columnExists("inv_lots", "lot_id"), "inv_lots PK is id, not lot_id");

        // D26 org-wide nullable farm_id tables
        for (String tbl : new String[]{"org_digest_schedules", "biogas_energy_rates", "domain_events_outbox"}) {
            assertTrue(columnExists(tbl, "organization_id"), tbl + " must have organization_id");
            String nullable = jdbc.queryForObject(
                    "select is_nullable from information_schema.columns"
                            + " where table_schema = 'public' and table_name = ? and column_name = 'farm_id'",
                    String.class, tbl);
            assertEquals("YES", nullable, tbl + ".farm_id should be nullable");
        }
    }

    @Test
    void traitContractColumnsMatchMigratedSchema() {
        for (String c : new String[]{"tracking_mode", "tracking_unit", "uses_feed", "feed_mode", "harvest_mode",
                "output_types", "enabled_calc_modules"}) {
            assertTrue(columnExists("species_profile_versions", c), c);
        }
        assertTrue(columnExists("aqua_profiles", "uses_feed"));
        assertTrue(columnExists("aqua_profile_versions", "stocking_unit"));
        assertTrue(columnExists("bioconversion_profile_versions", "tracking_unit"));
        assertTrue(columnExists("bioconversion_profile_versions", "harvest_mode"));
        // hooks: ownership is in place here; cohort lineage has its own check below, strata are not built
        assertTrue(columnExists("animal_groups", "ownership_mode"));
        assertTrue(columnExists("water_units", "ownership_mode"));
    }

    @Test
    void cohortLineageMatchesMigratedSchema() {
        for (String c : new String[]{"child_type", "child_id", "parent_type", "parent_id", "action"}) {
            assertTrue(columnExists("cohort_lineage_links", c), c);
        }
        assertTrue(tableExists("current_cohort_lineage"));
    }

    @Test
    void forageMatchesMigratedSchema() {
        for (String c : new String[]{"block_id", "measured_on", "forage_kg_dm_ha", "method", "corrects_id"}) {
            assertTrue(columnExists("forage_measurements", c), c);
        }
        for (String c : new String[]{"group_id", "effective_from", "kg_dm_head_day", "source_note"}) {
            assertTrue(columnExists("herd_forage_needs", c), c);
        }
        assertTrue(columnExists("blocks", "min_residual_kg_dm_ha"));
    }

    @Test
    void b2bDocumentPackMatchesMigratedSchema() {
        for (String tbl : new String[]{"com_loading_sheets", "com_loading_sheet_lines", "com_delivery_notes",
                "current_com_delivery_notes", "com_handover_receipts", "com_handover_receipt_lines", "com_handover_proof_waivers",
                "com_export_batch_labor_items", "com_export_batch_labor_sources"}) {
            assertTrue(tableExists(tbl), tbl);
        }
        assertEquals("YES", jdbc.queryForObject(
                "select is_nullable from information_schema.columns where table_schema = 'public'"
                        + " and table_name = 'com_export_batches' and column_name = 'total_amount_idr'",
                String.class));
        for (String tbl : new String[]{"com_delivery_notes", "com_handover_receipts", "com_handover_receipt_lines",
                "com_handover_proof_waivers",
                "com_export_batch_labor_items", "com_export_batch_labor_sources"}) {
            assertEquals(1, jdbc.queryForObject(
                    "select count(*) from pg_trigger t join pg_proc p on p.oid = t.tgfoid"
                            + " where t.tgrelid = to_regclass(?) and p.proname = 'forbid_mutation'",
                    Integer.class, "public." + tbl), tbl + " must be append-only");
        }
    }
}
