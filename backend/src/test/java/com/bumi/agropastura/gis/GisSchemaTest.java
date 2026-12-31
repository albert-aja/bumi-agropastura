package com.bumi.agropastura.gis;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** DB-gated PostGIS schema & RLS verification test for 004_gis_foundation.sql. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class GisSchemaTest {

    static final UUID FARM_ALPHA = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID FARM_BRAVO = UUID.fromString("c0000000-0000-0000-0000-000000000002");
    static final UUID SUPERVISOR_ALPHA = UUID.fromString("b0000000-0000-0000-0000-000000000003");
    static final UUID SFV_ALPHA_FARM = UUID.fromString("96000000-0000-0000-0000-000000000001");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;

    @Test
    void postgisEnabled_andUtmSridFunctionMatchesIndonesiaZones() {
        String ver = jdbc.queryForObject("select postgis_version()", String.class);
        assertNotNull(ver);
        assertEquals(32748, jdbc.queryForObject("select utm_srid_for_point(107.606, -6.915)", Integer.class));
        assertEquals(32749, jdbc.queryForObject("select utm_srid_for_point(113.920, -2.210)", Integer.class));
        assertEquals(32647, jdbc.queryForObject("select utm_srid_for_point(98.670, 3.590)", Integer.class));
        assertEquals(32754, jdbc.queryForObject("select utm_srid_for_point(140.710, -2.530)", Integer.class));
    }

    @Test
    void sfv_rejectsInvalidGeometry() {
        assertThrows(DataAccessException.class, () -> jdbc.update("""
                insert into spatial_feature_versions (
                    farm_id, subject_type, subject_id, version, is_current, valid_during,
                    geom, geom_type, source_srid, source_type
                ) values (
                    ?, 'farm', ?, 99, false, tstzrange('2025-01-01+00', '2025-01-02+00', '[)'),
                    ST_SetSRID(ST_GeomFromText('POLYGON((0 0, 2 2, 2 0, 0 2, 0 0))'), 4326),
                    'Polygon', 4326, 'manual_draw'
                )
                """, FARM_ALPHA, FARM_ALPHA));
    }

    @Test
    void sfv_rejectsDelete() {
        assertThrows(DataAccessException.class,
                () -> jdbc.update("delete from spatial_feature_versions where id = ?", SFV_ALPHA_FARM));
    }

    @Test
    void sfv_rejectsDirectGeometryMutation() {
        assertThrows(DataAccessException.class,
                () -> jdbc.update("update spatial_feature_versions set change_reason = 'hack' where id = ?", SFV_ALPHA_FARM));
    }

    @Test
    void sfv_allowsDemoteAndCloseValidDuring_andPreventsOverlap() {
        jdbc.update("""
                update spatial_feature_versions
                   set is_current = false,
                       valid_during = tstzrange(lower(valid_during), '2026-06-01 00:00:00+00'::timestamptz, '[)')
                 where id = ?
                """, SFV_ALPHA_FARM);

        // Overlapping range with closed v1 must fail GiST exclusion constraint
        assertThrows(DataAccessException.class, () -> jdbc.update("""
                insert into spatial_feature_versions (
                    farm_id, subject_type, subject_id, version, is_current, valid_during,
                    geom, geom_type, source_srid, source_type
                ) values (
                    ?, 'farm', ?, 2, true, tstzrange('2026-05-01 00:00:00+00'::timestamptz, null, '[)'),
                    ST_SetSRID(ST_MakePoint(107.606, -6.915), 4326),
                    'Point', 4326, 'manual_draw'
                )
                """, FARM_ALPHA, FARM_ALPHA));
    }

    @Test
    void rls_isolatesSpatialRowsBetweenFarms() {
        // Test RLS under authenticated role as Farm ALPHA supervisor (no access to Farm BRAVO)
        jdbc.execute("grant select on spatial_feature_versions, spatial_assets, spatial_hierarchy_nodes, spatial_layers to authenticated");
        jdbc.execute("set local role authenticated");
        jdbc.execute("select set_config('request.jwt.claim.sub', '" + SUPERVISOR_ALPHA + "', true)");

        Integer alphaCount = jdbc.queryForObject(
                "select count(*) from spatial_feature_versions where farm_id = ?", Integer.class, FARM_ALPHA);
        Integer bravoCount = jdbc.queryForObject(
                "select count(*) from spatial_feature_versions where farm_id = ?", Integer.class, FARM_BRAVO);

        assertTrue(alphaCount != null && alphaCount > 0, "supervisor should see ALPHA spatial rows");
        assertEquals(0, bravoCount, "supervisor must NOT see BRAVO spatial rows under RLS");
    }

    @Test
    void newFarm_autoSeedsDefaultSpatialLayers() {
        UUID orgId = jdbc.queryForObject("select organization_id from farms where id = ?", UUID.class, FARM_ALPHA);
        UUID newFarmId = UUID.randomUUID();
        jdbc.update("""
                insert into farms (id, organization_id, code, name, timezone)
                values (?, ?, ?, 'Auto Layer Farm', 'Asia/Jakarta')
                """, newFarmId, orgId, "AUTO-" + newFarmId.toString().substring(0, 6));

        var codes = jdbc.queryForList(
                "select code from spatial_layers where farm_id = ? order by z_order",
                String.class, newFarmId);
        assertEquals(java.util.List.of("farms", "blocks", "zones", "flora_water", "terrain", "vegetation", "irrigation", "assets"), codes);
    }

    @Test
    void hydraulics_enforcesSelfLoopAndCrossFarmFk() {
        UUID hnWsAlpha = UUID.fromString("98000000-0000-0000-0000-000000000001");
        UUID hnWsBravo = UUID.fromString("98000000-0000-0000-0000-000000000011");

        // Self-loop rejected
        assertThrows(DataAccessException.class, () -> jdbc.update("""
                insert into hydraulic_edges (farm_id, code, name, edge_kind, from_node_id, to_node_id)
                values (?, 'SELF-1', 'Self loop', 'main_line', ?, ?)
                """, FARM_ALPHA, hnWsAlpha, hnWsAlpha));

        // Cross-farm edge FK rejected
        assertThrows(DataAccessException.class, () -> jdbc.update("""
                insert into hydraulic_edges (farm_id, code, name, edge_kind, from_node_id, to_node_id)
                values (?, 'X-FARM-1', 'Cross farm', 'main_line', ?, ?)
                """, FARM_ALPHA, hnWsAlpha, hnWsBravo));
    }

    @Test
    void hydraulics_rlsIsolatesBetweenFarms() {
        jdbc.execute("grant select on water_sources, hydraulic_nodes, hydraulic_edges to authenticated");
        jdbc.execute("set local role authenticated");
        jdbc.execute("select set_config('request.jwt.claim.sub', '" + SUPERVISOR_ALPHA + "', true)");

        assertTrue(jdbc.queryForObject("select count(*) from water_sources where farm_id = ?", Integer.class, FARM_ALPHA) > 0);
        assertEquals(0, jdbc.queryForObject("select count(*) from water_sources where farm_id = ?", Integer.class, FARM_BRAVO));
        assertTrue(jdbc.queryForObject("select count(*) from hydraulic_nodes where farm_id = ?", Integer.class, FARM_ALPHA) > 0);
        assertEquals(0, jdbc.queryForObject("select count(*) from hydraulic_nodes where farm_id = ?", Integer.class, FARM_BRAVO));
        assertTrue(jdbc.queryForObject("select count(*) from hydraulic_edges where farm_id = ?", Integer.class, FARM_ALPHA) > 0);
        assertEquals(0, jdbc.queryForObject("select count(*) from hydraulic_edges where farm_id = ?", Integer.class, FARM_BRAVO));
    }

    @Test
    void terrain_forbidsDeleteOnRunsAndStats() {
        UUID runAlpha = UUID.fromString("9b000000-0000-0000-0000-000000000001");
        UUID statAlpha = UUID.fromString("9c000000-0000-0000-0000-000000000001");
        assertThrows(DataAccessException.class,
                () -> jdbc.update("delete from spatial_processing_runs where id = ?", runAlpha));
        assertThrows(DataAccessException.class,
                () -> jdbc.update("delete from zone_terrain_stats where id = ?", statAlpha));
    }

    @Test
    void terrain_rlsIsolatesBetweenFarms() {
        jdbc.execute("grant select on terrain_datasets, spatial_processing_runs, zone_terrain_stats to authenticated");
        jdbc.execute("set local role authenticated");
        jdbc.execute("select set_config('request.jwt.claim.sub', '" + SUPERVISOR_ALPHA + "', true)");

        assertTrue(jdbc.queryForObject("select count(*) from terrain_datasets where farm_id = ?", Integer.class, FARM_ALPHA) > 0);
        assertEquals(0, jdbc.queryForObject("select count(*) from terrain_datasets where farm_id = ?", Integer.class, FARM_BRAVO));
        assertTrue(jdbc.queryForObject("select count(*) from spatial_processing_runs where farm_id = ?", Integer.class, FARM_ALPHA) > 0);
        assertEquals(0, jdbc.queryForObject("select count(*) from spatial_processing_runs where farm_id = ?", Integer.class, FARM_BRAVO));
        assertTrue(jdbc.queryForObject("select count(*) from zone_terrain_stats where farm_id = ?", Integer.class, FARM_ALPHA) > 0);
        assertEquals(0, jdbc.queryForObject("select count(*) from zone_terrain_stats where farm_id = ?", Integer.class, FARM_BRAVO));
    }

    @Test
    void satellite_enforcesCloudyNullCheck() {
        UUID obs = UUID.fromString("9d000000-0000-0000-0000-000000000002");
        UUID run = UUID.fromString("9e000000-0000-0000-0000-000000000002");
        UUID zone = UUID.fromString("e0000000-0000-0000-0000-000000000002");
        // Storing non-null NDVI with cloudy_masked MUST fail DB CHECK
        assertThrows(DataAccessException.class, () -> jdbc.update("""
                insert into vegetation_index_results (
                    farm_id, observation_id, run_id, zone_id, observation_date, is_latest,
                    observation_quality, ndvi_mean
                ) values (?, ?, ?, ?, '2026-02-26', false, 'cloudy_masked', 0.5)
                """, FARM_ALPHA, obs, run, zone));
    }

    @Test
    void satellite_forbidsDeleteAndIsolatesRls() {
        UUID vir = UUID.fromString("9f000000-0000-0000-0000-000000000001");
        assertThrows(DataAccessException.class,
                () -> jdbc.update("delete from vegetation_index_results where id = ?", vir));
    }

    @Test
    void satellite_rlsIsolatesBetweenFarms() {
        jdbc.execute("grant select on satellite_observations, vegetation_index_results to authenticated");
        jdbc.execute("set local role authenticated");
        jdbc.execute("select set_config('request.jwt.claim.sub', '" + SUPERVISOR_ALPHA + "', true)");

        assertTrue(jdbc.queryForObject("select count(*) from satellite_observations where farm_id = ?", Integer.class, FARM_ALPHA) > 0);
        assertEquals(0, jdbc.queryForObject("select count(*) from satellite_observations where farm_id = ?", Integer.class, FARM_BRAVO));
        assertTrue(jdbc.queryForObject("select count(*) from vegetation_index_results where farm_id = ?", Integer.class, FARM_ALPHA) > 0);
        assertEquals(0, jdbc.queryForObject("select count(*) from vegetation_index_results where farm_id = ?", Integer.class, FARM_BRAVO));
    }

    private static final String NODE = "insert into hydraulic_nodes (farm_id, node_kind, code, name, linked_table, linked_id) "
            + "values (?::uuid, 'pump', ?, 'x', 'pumps', ?::uuid)";

    @Test
    void anEntityIsLinkedToAtMostOneHydraulicNodePerFarm() {
        String alpha = "c0000000-0000-0000-0000-000000000001";
        String pumpOne = "f1000000-0000-0000-0000-000000000001";   // already HN-P-1 in the seed
        assertThrows(org.springframework.dao.DuplicateKeyException.class,
                () -> jdbc.update(NODE, alpha, "HN-P-1-COPY", pumpOne));
    }

    @Test
    void theLinkIsUniqueWithinAFarmOnly_andUnlinkedNodesAreFree() {
        String bravo = "c0000000-0000-0000-0000-000000000002";
        String junction = "insert into hydraulic_nodes (farm_id, node_kind, code, name) values (?::uuid, 'junction', ?, 'x')";
        assertEquals(1, jdbc.update(junction, bravo, "J1"));
        assertEquals(1, jdbc.update(junction, bravo, "J2"));
        // Cross-farm pump links are rejected by check_hydraulic_node_linked_farm() (migration 124).
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update(NODE, bravo, "HN-OTHER-FARM", "f1000000-0000-0000-0000-000000000001"));
    }
}
