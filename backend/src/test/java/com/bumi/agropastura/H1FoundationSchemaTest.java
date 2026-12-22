package com.bumi.agropastura;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** DB-gated schema & RLS verification test for 009_h1_foundation_hooks.sql. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class H1FoundationSchemaTest {

    static final UUID ORG_A = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID FARM_ALPHA = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID USER_OP_ALPHA = UUID.fromString("b0000000-0000-0000-0000-000000000004");
    static final UUID USER_OWNER = UUID.fromString("b0000000-0000-0000-0000-000000000001");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;

    @Test
    void allNewTablesExist_withRlsEnabled() {
        List<String> tables = List.of(
                "growing_medium_profiles",
                "growing_medium_profile_versions",
                "org_module_configs",
                "uom_definitions",
                "trace_lots",
                "trace_lot_edges",
                "internal_transfers",
                "domain_events_outbox",
                "api_idempotency_keys"
        );
        for (String t : tables) {
            Boolean rls = jdbc.queryForObject(
                    "select relrowsecurity from pg_class where oid = to_regclass(?)",
                    Boolean.class, "public." + t);
            assertEquals(Boolean.TRUE, rls, "RLS must be enabled on " + t);
        }
    }

    @Test
    void universalPlantCategories_andHydroponicSoillessZoneConstraint() {
        UUID vegId = UUID.randomUUID();
        jdbc.update("insert into crop_profiles (id, code, name, category) values (?, ?, ?, ?)",
                vegId, "CHILI_TEST_" + vegId.toString().substring(0, 6), "Chili", "vegetable");
        UUID hydroId = UUID.randomUUID();
        jdbc.update("insert into crop_profiles (id, code, name, category) values (?, ?, ?, ?)",
                hydroId, "BASIL_NFT_" + hydroId.toString().substring(0, 6), "Basil NFT", "hydroponic_leafy");

        // Hydroponic zone allows null soil_profile_version_id
        jdbc.update("""
                insert into zones (id, farm_id, code, name, zone_type, area_m2, soil_profile_version_id)
                values (?, ?, ?, 'Hydro Bay 1', 'hydroponic', 120.00, null)""",
                UUID.randomUUID(), FARM_ALPHA, "HYD-" + UUID.randomUUID().toString().substring(0, 6));

        // Open-field zone rejects null soil_profile_version_id
        assertThrows(DataAccessException.class, () -> jdbc.update("""
                insert into zones (id, farm_id, code, name, zone_type, area_m2, soil_profile_version_id)
                values (?, ?, ?, 'Field No Soil', 'field', 1000.00, null)""",
                UUID.randomUUID(), FARM_ALPHA, "FLD-" + UUID.randomUUID().toString().substring(0, 6)));
    }

    @Test
    void extendedSpatialTaxonomy_acceptsGreenhouseAndLivestockBarn() {
        UUID ghId = UUID.randomUUID();
        jdbc.update("""
                insert into spatial_hierarchy_nodes (id, farm_id, code, name, node_type)
                values (?, ?, ?, 'Greenhouse A', 'greenhouse')""",
                ghId, FARM_ALPHA, "GH-" + ghId.toString().substring(0, 6));

        UUID barnId = UUID.randomUUID();
        jdbc.update("""
                insert into spatial_assets (id, farm_id, code, name, asset_category)
                values (?, ?, ?, 'Dairy Barn 1', 'livestock_barn')""",
                barnId, FARM_ALPHA, "BRN-" + barnId.toString().substring(0, 6));
    }

    @Test
    void orgModuleConfigs_seededWithCommerceAndPostProdOffByDefault() {
        Boolean cropEnabled = jdbc.queryForObject(
                "select enabled from org_module_configs where organization_id = ? and module_key = 'crop_plantation'",
                Boolean.class, ORG_A);
        Boolean commerceEnabled = jdbc.queryForObject(
                "select enabled from org_module_configs where organization_id = ? and module_key = 'commerce_b2b'",
                Boolean.class, ORG_A);
        Boolean postProdEnabled = jdbc.queryForObject(
                "select enabled from org_module_configs where organization_id = ? and module_key = 'post_production'",
                Boolean.class, ORG_A);
        assertEquals(Boolean.TRUE, cropEnabled);
        assertEquals(Boolean.FALSE, commerceEnabled);
        assertEquals(Boolean.FALSE, postProdEnabled);
    }

    @Test
    void authHasFarmScope_respectsScopesAndOrgManagerOverride() {
        // Restrict operator on Alpha to 'crop' only
        jdbc.update("update farm_memberships set scopes = array['crop']::text[] where farm_id = ? and user_id = ?",
                FARM_ALPHA, USER_OP_ALPHA);

        jdbc.execute("select set_config('request.jwt.claim.sub', '" + USER_OP_ALPHA + "', true)");
        assertEquals(Boolean.TRUE, jdbc.queryForObject(
                "select auth_has_farm_scope(?, 'crop')", Boolean.class, FARM_ALPHA));
        assertEquals(Boolean.FALSE, jdbc.queryForObject(
                "select auth_has_farm_scope(?, 'livestock')", Boolean.class, FARM_ALPHA));

        // Org owner overrides scopes
        jdbc.execute("select set_config('request.jwt.claim.sub', '" + USER_OWNER + "', true)");
        assertEquals(Boolean.TRUE, jdbc.queryForObject(
                "select auth_has_farm_scope(?, 'livestock')", Boolean.class, FARM_ALPHA));
    }

    @Test
    void appendOnlyTriggers_blockUpdateAndDeleteOnTraceEdges() {
        UUID lotA = UUID.randomUUID();
        UUID lotB = UUID.randomUUID();
        jdbc.update("""
                insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain, quantity, uom_code)
                values (?, ?, ?, ?, 'crop_harvest', 'crop', 100, 'kg')""",
                lotA, ORG_A, FARM_ALPHA, "LOT-A-" + lotA.toString().substring(0, 6));
        jdbc.update("""
                insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain, quantity, uom_code)
                values (?, ?, ?, ?, 'internal_transfer', 'crop', 50, 'kg')""",
                lotB, ORG_A, FARM_ALPHA, "LOT-B-" + lotB.toString().substring(0, 6));

        UUID edgeId = UUID.randomUUID();
        jdbc.update("""
                insert into trace_lot_edges (id, organization_id, farm_id, parent_lot_id, child_lot_id, relation_type, source_domain, quantity, uom_code)
                values (?, ?, ?, ?, ?, 'internal_transfer', 'crop', 50, 'kg')""",
                edgeId, ORG_A, FARM_ALPHA, lotA, lotB);

        assertThrows(DataAccessException.class,
                () -> jdbc.update("update trace_lot_edges set quantity = 99 where id = ?", edgeId));
    }

    @Test
    void appendOnlyTriggers_blockDeleteOnTraceEdges() {
        UUID lotA = UUID.randomUUID();
        UUID lotB = UUID.randomUUID();
        jdbc.update("""
                insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain, quantity, uom_code)
                values (?, ?, ?, ?, 'crop_harvest', 'crop', 100, 'kg')""",
                lotA, ORG_A, FARM_ALPHA, "LOT-C-" + lotA.toString().substring(0, 6));
        jdbc.update("""
                insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain, quantity, uom_code)
                values (?, ?, ?, ?, 'internal_transfer', 'crop', 50, 'kg')""",
                lotB, ORG_A, FARM_ALPHA, "LOT-D-" + lotB.toString().substring(0, 6));

        UUID edgeId = UUID.randomUUID();
        jdbc.update("""
                insert into trace_lot_edges (id, organization_id, farm_id, parent_lot_id, child_lot_id, relation_type, source_domain, quantity, uom_code)
                values (?, ?, ?, ?, ?, 'internal_transfer', 'crop', 50, 'kg')""",
                edgeId, ORG_A, FARM_ALPHA, lotA, lotB);

        assertThrows(DataAccessException.class,
                () -> jdbc.update("delete from trace_lot_edges where id = ?", edgeId));
    }

    @Test
    void appendOnlyTriggers_blockUpdateOnInternalTransfers() {
        UUID transferId = UUID.randomUUID();
        jdbc.update("""
                insert into internal_transfers (id, organization_id, farm_id, transfer_date, origin_domain, dest_domain, transfer_kind, item_label, quantity, uom_code)
                values (?, ?, ?, current_date, 'crop', 'livestock', 'residue_to_feed', 'Corn stover', 50, 'kg')""",
                transferId, ORG_A, FARM_ALPHA);

        assertThrows(DataAccessException.class,
                () -> jdbc.update("update internal_transfers set quantity = 10 where id = ?", transferId));
    }

    @Test
    void appendOnlyTriggers_blockDeleteOnInternalTransfers() {
        UUID transferId = UUID.randomUUID();
        jdbc.update("""
                insert into internal_transfers (id, organization_id, farm_id, transfer_date, origin_domain, dest_domain, transfer_kind, item_label, quantity, uom_code)
                values (?, ?, ?, current_date, 'crop', 'livestock', 'residue_to_feed', 'Corn stover', 50, 'kg')""",
                transferId, ORG_A, FARM_ALPHA);

        assertThrows(DataAccessException.class,
                () -> jdbc.update("delete from internal_transfers where id = ?", transferId));
    }

    @Test
    void devSeed007_loadedUniversalPlantAndGrowingMediumProfiles() {
        Integer tomato = jdbc.queryForObject(
                "select count(*) from crop_profiles where code = 'TOMATO_GARDEN' and category = 'vegetable'",
                Integer.class);
        Integer lettuce = jdbc.queryForObject(
                "select count(*) from crop_profiles where code = 'LETTUCE_NFT' and category = 'hydroponic_leafy'",
                Integer.class);
        Integer nft = jdbc.queryForObject(
                "select count(*) from growing_medium_profiles where code = 'NFT_SOLUTION' and medium_kind = 'nft_solution'",
                Integer.class);
        assertEquals(1, tomato);
        assertEquals(1, lettuce);
        assertEquals(1, nft);
    }
}
