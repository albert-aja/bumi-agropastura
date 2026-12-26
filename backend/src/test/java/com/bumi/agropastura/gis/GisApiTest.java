package com.bumi.agropastura.gis;

import com.bumi.agropastura.gis.format.ExportFeatureRow;
import com.bumi.agropastura.gis.format.GeoPackageCodec;
import com.bumi.agropastura.gis.format.KmlCodec;
import com.bumi.agropastura.gis.service.GisSatelliteService;
import com.bumi.agropastura.gis.service.GisTerrainService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Full MockMvc + PostGIS integration tests for GIS Phase 1A endpoints, tenancy, MVT, import/export, and Flora provenance. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class GisApiTest {

    static final UUID FARM_ALPHA = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID FARM_BRAVO = UUID.fromString("c0000000-0000-0000-0000-000000000002");
    static final UUID ZONE_CORN_01 = UUID.fromString("e0000000-0000-0000-0000-000000000001");
    static final UUID ZONE_NAPIER_01 = UUID.fromString("e0000000-0000-0000-0000-000000000002");
    static final UUID ZONE_PALM_01 = UUID.fromString("e0000000-0000-0000-0000-000000000004");
    static final UUID MANAGER = UUID.fromString("b0000000-0000-0000-0000-000000000002");
    static final UUID SUPERVISOR_ALPHA = UUID.fromString("b0000000-0000-0000-0000-000000000003");
    static final UUID OPERATOR_ALPHA = UUID.fromString("b0000000-0000-0000-0000-000000000004");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired GisTerrainService terrainService;
    @Autowired GisSatelliteService satelliteService;

    private static RequestPostProcessor as(UUID user) {
        return jwt().jwt(j -> j.subject(user.toString()).audience(List.of("authenticated")));
    }

    @Test
    void gisRoutesRequireMapScope() throws Exception {
        jdbc.update("update farm_memberships set scopes = array['crop'] where farm_id = ? and user_id = ?",
                FARM_ALPHA, OPERATOR_ALPHA);
        mvc.perform(get("/api/v1/farms/{f}/gis/summary", FARM_ALPHA).with(as(OPERATOR_ALPHA)))
                .andExpect(status().isForbidden());

        jdbc.update("update farm_memberships set scopes = array['map'] where farm_id = ? and user_id = ?",
                FARM_ALPHA, OPERATOR_ALPHA);
        mvc.perform(get("/api/v1/farms/{f}/gis/summary", FARM_ALPHA).with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk());
    }

    @Test
    void summaryAndFeatures_returnSeededDataForBothIndonesianUtmZones() throws Exception {
        mvc.perform(get("/api/v1/farms/{f}/gis/summary", FARM_ALPHA).with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.utmSrid").value(32748))
                .andExpect(jsonPath("$.featureCounts.zone").value(3))
                .andExpect(jsonPath("$.layerCount").value(8));

        mvc.perform(get("/api/v1/farms/{f}/gis/summary", FARM_BRAVO).with(as(MANAGER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.utmSrid").value(32749))
                .andExpect(jsonPath("$.featureCounts.zone").value(1));

        mvc.perform(get("/api/v1/farms/{f}/gis/features", FARM_ALPHA)
                        .param("subjectType", "zone")
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("FeatureCollection"))
                .andExpect(jsonPath("$.features.length()").value(3));
    }

    @Test
    void tenantIsolation_alphaSupervisorCannotAccessBravoGisEndpoints() throws Exception {
        mvc.perform(get("/api/v1/farms/{f}/gis/summary", FARM_BRAVO).with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/{f}/gis/features", FARM_BRAVO).with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/{f}/gis/features/zone/{z}/history", FARM_BRAVO, ZONE_PALM_01).with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/{f}/gis/features/zone/{z}/history", FARM_ALPHA, ZONE_PALM_01).with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/{f}/gis/tiles/zones/16/53512/33158.mvt", FARM_BRAVO).with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/{f}/gis/search", FARM_BRAVO).param("q", "PALM").with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/{f}/gis/export", FARM_BRAVO).with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/{f}/gis/imports", FARM_BRAVO).with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isForbidden());
    }

    @Test
    void versionedGeometry_computesAccurateUtmArea_reportsDiscrepancy_andSyncAreaIsExplicit() throws Exception {
        BigDecimal origArea = jdbc.queryForObject("select area_m2 from zones where id = ?", BigDecimal.class, ZONE_CORN_01);
        assertEquals(0, new BigDecimal("1000").compareTo(origArea));

        // 50m x 30m = 1500 m2 in EPSG:32748 (sits inside B-NORTH, does not overlap Z-NAPIER-01)
        String body = """
                {
                  "geometry": {"type":"Polygon","coordinates":[[[788000,9235045],[788050,9235045],[788050,9235075],[788000,9235075],[788000,9235045]]]},
                  "sourceSrid": 32748,
                  "sourceType": "manual_draw",
                  "changeReason": "expand corn plot north by 10m"
                }
                """;
        MvcResult res = mvc.perform(post("/api/v1/farms/{f}/gis/features/zone/{z}/versions", FARM_ALPHA, ZONE_CORN_01)
                        .with(as(MANAGER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.current").value(true))
                .andExpect(jsonPath("$.calcSrid").value(32748))
                .andReturn();

        JsonNode created = json.readTree(res.getResponse().getContentAsString());
        double areaM2 = created.get("areaM2").asDouble();
        assertEquals(1500.0, areaM2, 1.5, "UTM area should be within 0.1% of 1500 m2");
        assertTrue(created.get("areaDiscrepancyPct").asDouble() > 49.0, "should report ~50% discrepancy vs 1000 m2");

        // zones.area_m2 MUST NOT be silently mutated
        BigDecimal stillOrig = jdbc.queryForObject("select area_m2 from zones where id = ?", BigDecimal.class, ZONE_CORN_01);
        assertEquals(0, new BigDecimal("1000").compareTo(stillOrig));

        // Explicit sync-area updates zones.area_m2
        mvc.perform(post("/api/v1/farms/{f}/gis/zones/{z}/sync-area", FARM_ALPHA, ZONE_CORN_01)
                        .with(as(MANAGER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.previousAreaM2").value(1000.0))
                .andExpect(jsonPath("$.newAreaM2").value(created.get("areaM2").asDouble()));

        // History retains both v1 and v2
        mvc.perform(get("/api/v1/farms/{f}/gis/features/zone/{z}/history", FARM_ALPHA, ZONE_CORN_01)
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].version").value(2))
                .andExpect(jsonPath("$[1].version").value(1))
                .andExpect(jsonPath("$[1].current").value(false));
    }

    @Test
    void zoneOverlapRejected_whileTouchingBorderAllowed() throws Exception {
        // Overlaps Z-NAPIER-01 (788000..788050, 9234980..9235030)
        String overlap = """
                {
                  "geometry": {"type":"Polygon","coordinates":[[[788040,9234990],[788060,9234990],[788060,9235020],[788040,9235020],[788040,9234990]]]},
                  "sourceSrid": 32748
                }
                """;
        mvc.perform(post("/api/v1/farms/{f}/gis/features/zone/{z}/versions", FARM_ALPHA, ZONE_CORN_01)
                        .with(as(MANAGER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(overlap))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("ZONE_OVERLAP")));

        // Touches Z-NAPIER-01 exactly along y=9235030 without interior overlap -> allowed
        String touching = """
                {
                  "geometry": {"type":"Polygon","coordinates":[[[788000,9235030],[788050,9235030],[788050,9235050],[788000,9235050],[788000,9235030]]]},
                  "sourceSrid": 32748
                }
                """;
        mvc.perform(post("/api/v1/farms/{f}/gis/features/zone/{z}/versions", FARM_ALPHA, ZONE_CORN_01)
                        .with(as(MANAGER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(touching))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.version").value(2));
    }

    @Test
    void mvtTile_returnsBinaryPayloadWithPrivateCacheControl_andRejectsInvalidCoords() throws Exception {
        // Compute a WebMercator tile covering Farm ALPHA centroid (~107.606, -6.915) at z=14
        int z = 14;
        double lon = 107.606, lat = -6.915;
        int x = (int) Math.floor((lon + 180.0) / 360.0 * (1 << z));
        double latRad = Math.toRadians(lat);
        int y = (int) Math.floor((1.0 - Math.log(Math.tan(latRad) + 1.0 / Math.cos(latRad)) / Math.PI) / 2.0 * (1 << z));

        MvcResult res = mvc.perform(get("/api/v1/farms/{f}/gis/tiles/zones/{z}/{x}/{y}.mvt", FARM_ALPHA, z, x, y)
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "private, max-age=60"))
                .andExpect(content().contentType("application/vnd.mapbox-vector-tile"))
                .andReturn();
        assertTrue(res.getResponse().getContentAsByteArray().length > 0, "MVT tile must contain encoded bytes");

        // Invalid zoom / coords rejected
        mvc.perform(get("/api/v1/farms/{f}/gis/tiles/zones/25/0/0.mvt", FARM_ALPHA).with(as(OPERATOR_ALPHA)))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/farms/{f}/gis/tiles/unknown/1/0/0.mvt", FARM_ALPHA).with(as(OPERATOR_ALPHA)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void measureAndSearch_workInUtmAndPointInPolygon() throws Exception {
        String measureBody = """
                {
                  "geometry": {"type":"Polygon","coordinates":[[[788000,9235000],[788100,9235000],[788100,9235100],[788000,9235100],[788000,9235000]]]},
                  "sourceSrid": 32748
                }
                """;
        MvcResult mr = mvc.perform(post("/api/v1/farms/{f}/gis/measure", FARM_ALPHA)
                        .with(as(OPERATOR_ALPHA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(measureBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.method").value("utm"))
                .andExpect(jsonPath("$.calcSrid").value(32748))
                .andReturn();
        JsonNode mNode = json.readTree(mr.getResponse().getContentAsString());
        assertEquals(10000.0, mNode.get("areaM2").asDouble(), 10.0);
        assertEquals(1.0, mNode.get("areaHa").asDouble(), 0.001);

        // Text search
        mvc.perform(get("/api/v1/farms/{f}/gis/search", FARM_ALPHA).param("q", "CORN").with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        // Point-in-polygon search using Z-NAPIER-01 centroid from DB
        Double lon = jdbc.queryForObject(
                "select centroid_lon::float8 from spatial_feature_versions where farm_id=? and subject_type='zone' and subject_id=? and is_current",
                Double.class, FARM_ALPHA, ZONE_NAPIER_01);
        Double lat = jdbc.queryForObject(
                "select centroid_lat::float8 from spatial_feature_versions where farm_id=? and subject_type='zone' and subject_id=? and is_current",
                Double.class, FARM_ALPHA, ZONE_NAPIER_01);
        mvc.perform(get("/api/v1/farms/{f}/gis/search", FARM_ALPHA)
                        .param("lat", lat.toString()).param("lon", lon.toString())
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.code=='Z-NAPIER-01')]").exists());
    }

    @Test
    void importCommitIdempotencyRevertAndExport_endToEnd() throws Exception {
        String geojson = """
                {
                  "type": "FeatureCollection",
                  "features": [
                    {
                      "type": "Feature",
                      "properties": {"code": "WH-IMP-1", "name": "Imported Warehouse", "category": "warehouse"},
                      "geometry": {"type": "Point", "coordinates": [107.6065, -6.9152]}
                    }
                  ]
                }
                """;
        MockMultipartFile file = new MockMultipartFile(
                "file", "warehouses.geojson", "application/geo+json", geojson.getBytes(StandardCharsets.UTF_8));

        // Upload & validate
        MvcResult up = mvc.perform(multipart("/api/v1/farms/{f}/gis/imports", FARM_ALPHA)
                        .file(file)
                        .param("targetType", "spatial_asset")
                        .with(as(MANAGER)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("validated"))
                .andExpect(jsonPath("$.validCount").value(1))
                .andReturn();
        String importId = json.readTree(up.getResponse().getContentAsString()).get("id").asText();

        String commitBody = """
                {"codeField":"code","nameField":"name","categoryField":"category","linkExistingByCode":false,"updateExistingGeometry":false,"defaultCategory":"warehouse"}
                """;
        // Commit
        mvc.perform(post("/api/v1/farms/{f}/gis/imports/{id}/commit", FARM_ALPHA, importId)
                        .header("Idempotency-Key", "imp-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(commitBody)
                        .with(as(MANAGER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("committed"));

        // Idempotent replay succeeds with same status
        mvc.perform(post("/api/v1/farms/{f}/gis/imports/{id}/commit", FARM_ALPHA, importId)
                        .header("Idempotency-Key", "imp-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(commitBody)
                        .with(as(MANAGER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("committed"));

        // Export GeoJSON & CSV include imported asset
        mvc.perform(get("/api/v1/farms/{f}/gis/export", FARM_ALPHA)
                        .param("format", "geojson")
                        .param("subjectType", "spatial_asset")
                        .with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("WH-IMP-1")));

        mvc.perform(get("/api/v1/farms/{f}/gis/export", FARM_ALPHA)
                        .param("format", "csv")
                        .param("subjectType", "spatial_asset")
                        .with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("WH-IMP-1")));

        // Append-only revert marks rolled_back and demotes current version without deleting audit row
        mvc.perform(post("/api/v1/farms/{f}/gis/imports/{id}/revert", FARM_ALPHA, importId)
                        .with(as(MANAGER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("rolled_back"));

        Integer retained = jdbc.queryForObject(
                "select count(*) from spatial_feature_versions where import_id = ?::uuid", Integer.class, importId);
        Integer current = jdbc.queryForObject(
                "select count(*) from spatial_feature_versions where import_id = ?::uuid and is_current = true", Integer.class, importId);
        assertEquals(1, retained, "reverted version must remain in DB for audit");
        assertEquals(0, current, "reverted version must no longer be current");
    }

    @Test
    void floraRun_recordsSpatialFeatureVersionProvenance() throws Exception {
        String runBody = """
                {"zoneId":"%s","date":"2026-03-01"}
                """.formatted(ZONE_CORN_01);
        MvcResult res = mvc.perform(post("/api/v1/farms/{f}/runs", FARM_ALPHA)
                        .header("Idempotency-Key", "gis-prov-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(runBody)
                        .with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("completed"))
                .andReturn();
        String runId = json.readTree(res.getResponse().getContentAsString()).get("runId").asText();

        Integer refCount = jdbc.queryForObject("""
                select count(*) from run_input_refs
                 where run_id = ?::uuid and ref_type = 'spatial_feature_version'
                """, Integer.class, runId);
        assertEquals(1, refCount, "Flora run must record spatial_feature_version provenance when zone has a polygon");
    }

    @Test
    void hierarchyAndAssetsAndLayers_crudAndRbac() throws Exception {
        // Operator cannot mutate
        mvc.perform(post("/api/v1/farms/{f}/gis/hierarchy", FARM_ALPHA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nodeType\":\"estate\",\"code\":\"EST-1\",\"name\":\"Estate 1\"}")
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isForbidden());

        // Manager creates estate node
        mvc.perform(post("/api/v1/farms/{f}/gis/hierarchy", FARM_ALPHA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nodeType\":\"estate\",\"code\":\"EST-1\",\"name\":\"Estate 1\"}")
                        .with(as(MANAGER)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("EST-1"));

        // Manager creates spatial asset with initial Point geometry
        mvc.perform(post("/api/v1/farms/{f}/gis/assets", FARM_ALPHA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "assetCategory":"drainage_channel",
                                  "code":"DR-1",
                                  "name":"Drainage 1",
                                  "geometry":{"type":"LineString","coordinates":[[107.606,-6.915],[107.607,-6.915]]},
                                  "sourceSrid":4326
                                }
                                """)
                        .with(as(MANAGER)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assetCategory").value("drainage_channel"));

        // Manager upserts custom layer
        mvc.perform(post("/api/v1/farms/{f}/gis/layers", FARM_ALPHA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"drainage","nameKey":"gis.layer.drainage","layerGroup":"irrigation","sourceKind":"mvt_vector","zOrder":50,"defaultVisible":true,"minZoom":0,"maxZoom":20}
                                """)
                        .with(as(MANAGER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("drainage"));
    }

    @Test
    void phase1bFormats_gpkgKmlShpImportCommitRevertAndExportRoundTrip() throws Exception {
        // 1. GeoPackage (.gpkg)
        byte[] gpkgBytes = GeoPackageCodec.writeGeoPackage("assets", List.of(
                new ExportFeatureRow("spatial_asset", "g1", "WH-GPKG-1", "GPKG Warehouse", 1, 4326, 32748,
                        null, null, null, BigDecimal.valueOf(107.6061), BigDecimal.valueOf(-6.9151),
                        "POINT (107.6061 -6.9151)")
        ));
        String gpkgImportId = uploadCommitAssertSourceType(
                new MockMultipartFile("file", "assets.gpkg", "application/geopackage+sqlite3", gpkgBytes),
                "geopackage", 4326, "import_gpkg", "gpkg-imp-1", "WH-GPKG-1");

        // 2. KML (.kml)
        byte[] kmlBytes = KmlCodec.writeKml("assets", List.of(
                new ExportFeatureRow("spatial_asset", "k1", "WH-KML-1", "KML Warehouse", 1, 4326, 32748,
                        null, null, null, BigDecimal.valueOf(107.6062), BigDecimal.valueOf(-6.9152),
                        "POINT (107.6062 -6.9152)")
        ));
        String kmlImportId = uploadCommitAssertSourceType(
                new MockMultipartFile("file", "assets.kml", "application/vnd.google-earth.kml+xml", kmlBytes),
                "kml", 4326, "import_kml", "kml-imp-1", "WH-KML-1");

        // 3. Shapefile (.zip) in UTM Zone 48S (EPSG:32748) -> reprojected to canonical EPSG:4326
        byte[] shpZip = buildSinglePointUtm48sShpZip("WH-SHP-1", "SHP Warehouse", 788000.0, 9235000.0);
        String shpImportId = uploadCommitAssertSourceType(
                new MockMultipartFile("file", "assets.zip", "application/zip", shpZip),
                "shapefile", 32748, "import_shp", "shp-imp-1", "WH-SHP-1");

        // Verify UTM 48S point reprojected to West Java WGS84 bounds
        Double shpLon = jdbc.queryForObject(
                "select centroid_lon::float8 from spatial_feature_versions where import_id = ?::uuid",
                Double.class, shpImportId);
        Double shpLat = jdbc.queryForObject(
                "select centroid_lat::float8 from spatial_feature_versions where import_id = ?::uuid",
                Double.class, shpImportId);
        assertNotNull(shpLon);
        assertNotNull(shpLat);
        assertTrue(shpLon > 107.5 && shpLon < 107.7, "expected West Java lon, got " + shpLon);
        assertTrue(shpLat > -7.0 && shpLat < -6.8, "expected West Java lat, got " + shpLat);

        // Export ?format=gpkg round-trips cleanly
        MvcResult gpkgExport = mvc.perform(get("/api/v1/farms/{f}/gis/export", FARM_ALPHA)
                        .param("format", "gpkg")
                        .param("subjectType", "spatial_asset")
                        .with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, org.hamcrest.Matchers.containsString("application/geopackage+sqlite3")))
                .andReturn();
        ImportFileParser.ParseResult gpkgParsed = GeoPackageCodec.parse(gpkgExport.getResponse().getContentAsByteArray(), null);
        assertTrue(gpkgParsed.validCount() >= 3);
        assertTrue(gpkgParsed.features().stream().anyMatch(f -> "WH-SHP-1".equals(f.properties().get("code"))));

        // Export ?format=kml round-trips cleanly
        MvcResult kmlExport = mvc.perform(get("/api/v1/farms/{f}/gis/export", FARM_ALPHA)
                        .param("format", "kml")
                        .param("subjectType", "spatial_asset")
                        .with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, org.hamcrest.Matchers.containsString("application/vnd.google-earth.kml+xml")))
                .andReturn();
        ImportFileParser.ParseResult kmlParsed = KmlCodec.parse(kmlExport.getResponse().getContentAsByteArray(), null);
        assertTrue(kmlParsed.validCount() >= 3);
        assertTrue(kmlParsed.features().stream().anyMatch(f -> "WH-KML-1".equals(f.properties().get("code"))));

        // Revert all three imports (append-only)
        for (String id : List.of(gpkgImportId, kmlImportId, shpImportId)) {
            mvc.perform(post("/api/v1/farms/{f}/gis/imports/{id}/revert", FARM_ALPHA, id)
                            .with(as(MANAGER)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("rolled_back"));
        }
    }

    private String uploadCommitAssertSourceType(
            MockMultipartFile file, String expectedFormat, int expectedSrid,
            String expectedSourceType, String idemKey, String expectedCode
    ) throws Exception {
        MvcResult up = mvc.perform(multipart("/api/v1/farms/{f}/gis/imports", FARM_ALPHA)
                        .file(file)
                        .param("targetType", "spatial_asset")
                        .with(as(MANAGER)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.format").value(expectedFormat))
                .andExpect(jsonPath("$.detectedSrid").value(expectedSrid))
                .andExpect(jsonPath("$.status").value("validated"))
                .andExpect(jsonPath("$.validCount").value(1))
                .andReturn();
        String importId = json.readTree(up.getResponse().getContentAsString()).get("id").asText();

        String commitBody = """
                {"codeField":"%s","nameField":"%s","linkExistingByCode":false,"updateExistingGeometry":false,"defaultCategory":"warehouse"}
                """.formatted(
                "shapefile".equals(expectedFormat) ? "CODE" : "code",
                "shapefile".equals(expectedFormat) ? "NAME" : "name"
        );
        mvc.perform(post("/api/v1/farms/{f}/gis/imports/{id}/commit", FARM_ALPHA, importId)
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(commitBody)
                        .with(as(MANAGER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("committed"));

        String sourceType = jdbc.queryForObject(
                "select source_type from spatial_feature_versions where import_id = ?::uuid",
                String.class, importId);
        assertEquals(expectedSourceType, sourceType);

        Integer assetExists = jdbc.queryForObject(
                "select count(*) from spatial_assets where farm_id = ? and code = ?",
                Integer.class, FARM_ALPHA, expectedCode);
        assertEquals(1, assetExists);
        return importId;
    }

    private static byte[] buildSinglePointUtm48sShpZip(String code, String name, double x, double y) throws Exception {
        ByteBuffer shp = ByteBuffer.allocate(100 + 8 + 20);
        shp.order(ByteOrder.BIG_ENDIAN);
        shp.putInt(0, 9994);
        shp.putInt(24, shp.capacity() / 2);
        shp.order(ByteOrder.LITTLE_ENDIAN);
        shp.putInt(28, 1000);
        shp.putInt(32, 1);
        shp.order(ByteOrder.BIG_ENDIAN);
        shp.putInt(100, 1);
        shp.putInt(104, 10);
        shp.order(ByteOrder.LITTLE_ENDIAN);
        shp.putInt(108, 1);
        shp.putDouble(112, x);
        shp.putDouble(120, y);

        int headerLen = 32 + 2 * 32 + 1;
        int recLen = 1 + 10 + 20;
        ByteBuffer dbf = ByteBuffer.allocate(headerLen + recLen + 1).order(ByteOrder.LITTLE_ENDIAN);
        dbf.put(0, (byte) 0x03);
        dbf.putInt(4, 1);
        dbf.putShort(8, (short) headerLen);
        dbf.putShort(10, (short) recLen);
        String[] fn = {"CODE", "NAME"};
        int[] fl = {10, 20};
        for (int i = 0; i < 2; i++) {
            int off = 32 + i * 32;
            byte[] nb = fn[i].getBytes(StandardCharsets.US_ASCII);
            for (int j = 0; j < nb.length; j++) dbf.put(off + j, nb[j]);
            dbf.put(off + 11, (byte) 'C');
            dbf.put(off + 16, (byte) fl[i]);
        }
        dbf.put(32 + 64, (byte) 0x0D);
        dbf.put(headerLen, (byte) ' ');
        byte[] cb = code.getBytes(StandardCharsets.UTF_8);
        for (int j = 0; j < 10; j++) dbf.put(headerLen + 1 + j, j < cb.length ? cb[j] : (byte) ' ');
        byte[] nb = name.getBytes(StandardCharsets.UTF_8);
        for (int j = 0; j < 20; j++) dbf.put(headerLen + 11 + j, j < nb.length ? nb[j] : (byte) ' ');
        dbf.put(headerLen + recLen, (byte) 0x1A);

        String prj = "PROJCS[\"WGS_1984_UTM_Zone_48S\",GEOGCS[\"GCS_WGS_1984\"],PROJECTION[\"Transverse_Mercator\"]]";

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.putNextEntry(new ZipEntry("pt.shp"));
            zos.write(shp.array());
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("pt.dbf"));
            zos.write(dbf.array());
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("pt.prj"));
            zos.write(prj.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return baos.toByteArray();
    }

    @Test
    void phase3HydraulicsAndFloraSpatial_endToEnd() throws Exception {
        UUID hnWsAlpha = UUID.fromString("98000000-0000-0000-0000-000000000001");
        UUID hnP1 = UUID.fromString("98000000-0000-0000-0000-000000000002");
        UUID hnP2 = UUID.fromString("98000000-0000-0000-0000-000000000003");
        UUID hnM1 = UUID.fromString("98000000-0000-0000-0000-000000000004");
        UUID hnM2 = UUID.fromString("98000000-0000-0000-0000-000000000005");
        UUID hnZCorn02 = UUID.fromString("98000000-0000-0000-0000-000000000008");
        UUID zCorn02 = UUID.fromString("e0000000-0000-0000-0000-000000000003");

        // Operator cannot create water source; supervisor ALPHA cannot access BRAVO
        mvc.perform(post("/api/v1/farms/{f}/gis/water-sources", FARM_ALPHA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"WS-NEW\",\"name\":\"New Borehole\",\"sourceType\":\"borehole\"}")
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/farms/{f}/gis/hydraulics/network", FARM_BRAVO)
                        .with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isForbidden());

        // Manager creates water source, node, edge
        mvc.perform(post("/api/v1/farms/{f}/gis/water-sources", FARM_ALPHA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"WS-NEW\",\"name\":\"New Borehole\",\"sourceType\":\"borehole\",\"reliableFlowLMin\":120}")
                        .with(as(MANAGER)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("WS-NEW"));

        MvcResult nRes = mvc.perform(post("/api/v1/farms/{f}/gis/hydraulics/nodes", FARM_ALPHA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nodeKind\":\"junction\",\"code\":\"HN-J-TEST\",\"name\":\"Test Junction\"}")
                        .with(as(MANAGER)))
                .andExpect(status().isCreated())
                .andReturn();
        String newNodeId = json.readTree(nRes.getResponse().getContentAsString()).get("id").asText();

        mvc.perform(post("/api/v1/farms/{f}/gis/hydraulics/edges", FARM_ALPHA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"HE-TEST","name":"Test Feed","edgeKind":"distribution","fromNodeId":"%s","toNodeId":"%s","ratedFlowLMin":100}
                                """.formatted(hnWsAlpha, newNodeId))
                        .with(as(MANAGER)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("HE-TEST"));

        // M-1 downstream reaches Z-CORN-01 & Z-NAPIER-01, NOT geometrically adjacent Z-CORN-02
        MvcResult down = mvc.perform(get("/api/v1/farms/{f}/gis/hydraulics/trace/{n}", FARM_ALPHA, hnM1)
                        .param("direction", "downstream")
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode reachedDown = json.readTree(down.getResponse().getContentAsString()).get("reachedZoneIds");
        String reachedStr = reachedDown.toString();
        assertTrue(reachedStr.contains(ZONE_CORN_01.toString()));
        assertTrue(reachedStr.contains(ZONE_NAPIER_01.toString()));
        assertFalse(reachedStr.contains(zCorn02.toString()), "M-1 must NOT reach Z-CORN-02 despite proximity");

        // Z-CORN-02 upstream reaches M-2, P-1, P-2, WS-01
        MvcResult up = mvc.perform(get("/api/v1/farms/{f}/gis/hydraulics/trace/{n}", FARM_ALPHA, hnZCorn02)
                        .param("direction", "upstream")
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andReturn();
        String upStr = json.readTree(up.getResponse().getContentAsString()).get("upstreamNodeIds").toString();
        assertTrue(upStr.contains(hnM2.toString()));
        assertTrue(upStr.contains(hnP1.toString()));
        assertTrue(upStr.contains(hnP2.toString()));
        assertTrue(upStr.contains(hnWsAlpha.toString()));

        // Irrigation MVT tile returns non-empty bytes (use actual tile coordinates for Farm ALPHA bbox)
        int[] zxy = lonLatToTile(107.606, -6.915, 16);
        MvcResult mvt = mvc.perform(get("/api/v1/farms/{f}/gis/tiles/irrigation/{z}/{x}/{y}.mvt",
                        FARM_ALPHA, zxy[0], zxy[1], zxy[2])
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, org.hamcrest.Matchers.containsString("application/vnd.mapbox-vector-tile")))
                .andReturn();
        assertTrue(mvt.getResponse().getContentAsByteArray().length > 0, "irrigation MVT tile should be non-empty");

        // Run Flora on Z-NAPIER-01 (2026-03-01 has seeded 12 mm plan + 30,000 L metered event),
        // then verify /gis/flora-water-balance exposes snapshot + connectivity
        mvc.perform(post("/api/v1/farms/{f}/runs", FARM_ALPHA)
                        .header("Idempotency-Key", "p3-flora-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"zoneId\":\"%s\",\"date\":\"2026-03-01\"}".formatted(ZONE_NAPIER_01))
                        .with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("completed"));

        MvcResult floraRes = mvc.perform(get("/api/v1/farms/{f}/gis/flora-water-balance", FARM_ALPHA)
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalZones").value(3))
                .andExpect(jsonPath("$.connectedZones").value(3))
                .andReturn();
        JsonNode fRoot = json.readTree(floraRes.getResponse().getContentAsString());
        JsonNode cornNode = null;
        JsonNode napierNode = null;
        for (JsonNode z : fRoot.get("zones")) {
            if ("Z-CORN-01".equals(z.get("code").asText())) cornNode = z;
            if ("Z-NAPIER-01".equals(z.get("code").asText())) napierNode = z;
        }
        assertNotNull(cornNode);
        assertNotNull(napierNode);
        assertFalse(napierNode.get("waterStatus").isNull());
        assertFalse(napierNode.get("plannedIrrigationMm").isNull());
        assertFalse(napierNode.get("actualIrrigationMm").isNull());
        assertFalse(napierNode.get("effectiveIrrigationMm").isNull());
        assertTrue(napierNode.get("hydraulicallyConnected").asBoolean());
        assertEquals(1, napierNode.get("connectedWaterSourceCount").asInt());
        assertTrue(cornNode.get("waterStatus").isNull(), "unrun zone must remain null waterStatus");
    }

    private static int[] lonLatToTile(double lon, double lat, int z) {
        int n = 1 << z;
        int x = (int) Math.floor((lon + 180.0) / 360.0 * n);
        double latRad = Math.toRadians(lat);
        int y = (int) Math.floor((1.0 - Math.log(Math.tan(latRad) + 1.0 / Math.cos(latRad)) / Math.PI) / 2.0 * n);
        return new int[]{z, x, y};
    }

    @Test
    void phase4TerrainIntelligence_endToEnd() throws Exception {
        // RBAC & tenant isolation
        mvc.perform(get("/api/v1/farms/{f}/gis/terrain/datasets", FARM_BRAVO)
                        .with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isForbidden());

        String asc = """
                ncols         4
                nrows         4
                xllcorner     107.6048
                yllcorner     -6.9162
                cellsize      0.0008
                NODATA_value  -9999
                785 782 779 776
                781 778 775 772
                777 774 771 768
                773 770 767 764
                """;
        MockMultipartFile file = new MockMultipartFile(
                "file", "alpha_dem.asc", "text/plain", asc.getBytes(StandardCharsets.UTF_8));

        // Operator cannot upload DEM
        mvc.perform(multipart("/api/v1/farms/{f}/gis/terrain/datasets/upload", FARM_ALPHA)
                        .file(file)
                        .param("code", "DEM-IT-1")
                        .param("name", "IT Test DEM")
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isForbidden());

        // Manager uploads DEM
        MvcResult dsRes = mvc.perform(multipart("/api/v1/farms/{f}/gis/terrain/datasets/upload", FARM_ALPHA)
                        .file(file)
                        .param("code", "DEM-IT-1")
                        .param("name", "IT Test DEM")
                        .param("sourceProvider", "copernicus_glo30")
                        .with(as(MANAGER)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("DEM-IT-1"))
                .andExpect(jsonPath("$.minElevationM").value(764.0))
                .andExpect(jsonPath("$.maxElevationM").value(785.0))
                .andReturn();
        String dsId = json.readTree(dsRes.getResponse().getContentAsString()).get("id").asText();

        // Queue async run (202 Accepted, idempotent)
        String idemKey = "terrain-it-" + UUID.randomUUID();
        MvcResult q1 = mvc.perform(post("/api/v1/farms/{f}/gis/terrain/runs", FARM_ALPHA)
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetId\":\"%s\"}".formatted(dsId))
                        .with(as(MANAGER)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("queued"))
                .andReturn();
        String runId = json.readTree(q1.getResponse().getContentAsString()).get("id").asText();

        // Replay returns same run id
        mvc.perform(post("/api/v1/farms/{f}/gis/terrain/runs", FARM_ALPHA)
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetId\":\"%s\"}".formatted(dsId))
                        .with(as(MANAGER)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").value(runId));

        // Execute worker step and verify derived zonal terrain stats + history
        var done = terrainService.executeRun(FARM_ALPHA, UUID.fromString(runId));
        assertEquals("completed", done.status());

        mvc.perform(get("/api/v1/farms/{f}/gis/terrain/zones", FARM_ALPHA)
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalZones").value(3))
                .andExpect(jsonPath("$.analyzedZones").value(3))
                .andExpect(jsonPath("$.activeDatasetCode").value("DEM-IT-1"));

        mvc.perform(get("/api/v1/farms/{f}/gis/terrain/zones/{z}/history", FARM_ALPHA, ZONE_CORN_01)
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void phase5SatelliteIntelligence_endToEnd() throws Exception {
        // Tenant isolation
        mvc.perform(get("/api/v1/farms/{f}/gis/satellite/observations", FARM_BRAVO)
                        .with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isForbidden());

        String csv = """
                zone_code,b02,b03,b04,b08,scl
                Z-CORN-01,0.03,0.07,0.05,0.45,4
                Z-NAPIER-01,0.55,0.56,0.57,0.58,9
                Z-CORN-02,0.50,0.51,0.52,0.53,8
                """;
        MockMultipartFile file = new MockMultipartFile(
                "file", "s2_bands.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));

        // Operator cannot upload
        mvc.perform(multipart("/api/v1/farms/{f}/gis/satellite/observations/upload", FARM_ALPHA)
                        .file(file)
                        .param("sceneId", "S2A_IT_20260305")
                        .param("observationDate", "2026-03-05")
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isForbidden());

        // Manager uploads scene CSV
        MvcResult up = mvc.perform(multipart("/api/v1/farms/{f}/gis/satellite/observations/upload", FARM_ALPHA)
                        .file(file)
                        .param("sceneId", "S2A_IT_20260305")
                        .param("satelliteName", "sentinel_2a")
                        .param("observationDate", "2026-03-05")
                        .param("cloudCoverPct", "62.5")
                        .with(as(MANAGER)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sceneId").value("S2A_IT_20260305"))
                .andReturn();
        String obsId = json.readTree(up.getResponse().getContentAsString()).get("id").asText();

        // Queue async run (202 Accepted, idempotent)
        String key = "sat-it-" + UUID.randomUUID();
        MvcResult q = mvc.perform(post("/api/v1/farms/{f}/gis/satellite/runs", FARM_ALPHA)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"observationId\":\"%s\"}".formatted(obsId))
                        .with(as(MANAGER)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("queued"))
                .andReturn();
        String runId = json.readTree(q.getResponse().getContentAsString()).get("id").asText();

        mvc.perform(post("/api/v1/farms/{f}/gis/satellite/runs", FARM_ALPHA)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"observationId\":\"%s\"}".formatted(obsId))
                        .with(as(MANAGER)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").value(runId));

        // Execute worker
        var done = satelliteService.executeRun(FARM_ALPHA, UUID.fromString(runId));
        assertEquals("completed", done.status());

        // Verify valid vs cloudy_masked (null indices!)
        MvcResult idx = mvc.perform(get("/api/v1/farms/{f}/gis/satellite/indices", FARM_ALPHA)
                        .param("date", "2026-03-05")
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.validZones").value(1))
                .andExpect(jsonPath("$.unavailableZones").value(2))
                .andReturn();
        JsonNode root = json.readTree(idx.getResponse().getContentAsString());
        for (JsonNode z : root.get("zones")) {
            if ("Z-CORN-01".equals(z.get("code").asText())) {
                assertEquals("valid", z.get("observationQuality").asText());
                assertFalse(z.get("ndviMean").isNull());
            } else {
                assertEquals("cloudy_masked", z.get("observationQuality").asText());
                assertTrue(z.get("ndviMean").isNull(), "cloudy zone must have NULL ndviMean");
            }
        }

        // Compare clear 2026-02-15 vs cloudy 2026-02-25 -> only Z-CORN-01 (partial) comparable
        mvc.perform(get("/api/v1/farms/{f}/gis/satellite/compare", FARM_ALPHA)
                        .param("dateA", "2026-02-15")
                        .param("dateB", "2026-02-25")
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalZones").value(3))
                .andExpect(jsonPath("$.comparableZones").value(1));

        // Zone history returns seeded 3 dates + new 2026-03-05 = 4
        mvc.perform(get("/api/v1/farms/{f}/gis/satellite/zones/{z}/history", FARM_ALPHA, ZONE_CORN_01)
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4));
    }

    @Test
    void phase6DigitalTwin_endToEnd() throws Exception {
        // Tenant isolation
        mvc.perform(get("/api/v1/farms/{f}/gis/digital-twin/state", FARM_BRAVO)
                        .with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isForbidden());

        // Seed Flora snapshot for Z-NAPIER-01 on 2026-03-01
        mvc.perform(post("/api/v1/farms/{f}/runs", FARM_ALPHA)
                        .header("Idempotency-Key", "p6-twin-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"zoneId\":\"%s\",\"date\":\"2026-03-01\"}".formatted(ZONE_NAPIER_01))
                        .with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("completed"));

        // Unified state as of 2026-03-01 unites geometry, crop, Flora, hydraulics, terrain, satellite, IoT
        MvcResult stateRes = mvc.perform(get("/api/v1/farms/{f}/gis/digital-twin/state", FARM_ALPHA)
                        .param("asOf", "2026-03-01")
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalZones").value(3))
                .andExpect(jsonPath("$.mappedZones").value(3))
                .andExpect(jsonPath("$.connectedZones").value(3))
                .andExpect(jsonPath("$.zonesWithFlora").value(1))
                .andExpect(jsonPath("$.zonesWithTerrain").value(3))
                .andExpect(jsonPath("$.zonesWithValidSatellite").value(3))
                .andReturn();
        JsonNode sRoot = json.readTree(stateRes.getResponse().getContentAsString());
        assertTrue(sRoot.get("totalAttachedDevices").asInt() >= 1);
        assertFalse(sRoot.get("zones").isEmpty());

        // Timeline returns events + available dates across domains
        mvc.perform(get("/api/v1/farms/{f}/gis/digital-twin/timeline", FARM_ALPHA)
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events.length()").value(org.hamcrest.Matchers.greaterThan(0)))
                .andExpect(jsonPath("$.availableDates.length()").value(org.hamcrest.Matchers.greaterThan(0)));

        // Compare 2026-02-15 vs 2026-03-01 returns per-zone NDVI deltas
        MvcResult cmpRes = mvc.perform(get("/api/v1/farms/{f}/gis/digital-twin/compare", FARM_ALPHA)
                        .param("dateA", "2026-02-15")
                        .param("dateB", "2026-03-01")
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalZones").value(3))
                .andExpect(jsonPath("$.geometryChangedZones").value(0))
                .andReturn();
        JsonNode cmpZones = json.readTree(cmpRes.getResponse().getContentAsString()).get("zones");
        assertEquals(3, cmpZones.size());
        assertFalse(cmpZones.get(0).get("ndviDelta").isNull());
    }

    @Test
    void digitalTwinBenchmark_peersAreSameOrgAccessibleFarmsOnly() throws Exception {
        UUID owner = UUID.fromString("b0000000-0000-0000-0000-000000000001");
        UUID stranger = UUID.fromString("b0000000-0000-0000-0000-0000000000b9");
        UUID otherOrg = UUID.fromString("a0000000-0000-0000-0000-0000000000b9");
        UUID farmCharlie = UUID.fromString("c0000000-0000-0000-0000-0000000000b9");
        jdbc.update("insert into auth.users (id) values (?) on conflict (id) do nothing", stranger);
        jdbc.update("insert into organizations (id, name) values (?, 'Other Org')", otherOrg);
        jdbc.update("insert into farms (id, organization_id, code, name) values (?, ?, 'CHARLIE', 'Farm Charlie')", farmCharlie, otherOrg);
        // the demo-org owner also owns a second organization: its farm must never leak into the demo-org benchmark
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", otherOrg, owner);

        // org owner and org manager: both farms of the demo org, reference flagged, never the other org's farm
        for (UUID user : List.of(owner, MANAGER)) {
            MvcResult res = mvc.perform(get("/api/v1/farms/{f}/gis/digital-twin/benchmark", FARM_ALPHA)
                            .param("asOf", "2026-03-01")
                            .with(as(user)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.referenceFarmId").value(FARM_ALPHA.toString()))
                    .andExpect(jsonPath("$.asOfDate").value("2026-03-01"))
                    .andExpect(jsonPath("$.kpiOrder.length()").value(11))
                    .andExpect(jsonPath("$.kpiDirection.meanNdvi").value("higher"))
                    .andExpect(jsonPath("$.farms.length()").value(2))
                    .andExpect(jsonPath("$.totalPeerFarms").value(2))
                    .andExpect(jsonPath("$.truncated").value(false))
                    .andReturn();
            JsonNode farms = json.readTree(res.getResponse().getContentAsString()).get("farms");
            List<String> ids = new java.util.ArrayList<>();
            for (JsonNode f : farms) {
                ids.add(f.get("farmId").asText());
                assertEquals(f.get("farmId").asText().equals(FARM_ALPHA.toString()), f.get("reference").asBoolean());
                if (f.get("reference").asBoolean()) assertEquals(3, f.get("kpis").get("zones").asInt());
            }
            assertTrue(ids.contains(FARM_ALPHA.toString()) && ids.contains(FARM_BRAVO.toString()), "ids: " + ids);
            assertFalse(ids.contains(farmCharlie.toString()));
        }

        // farm-scoped field operator: only the farms they belong to
        mvc.perform(get("/api/v1/farms/{f}/gis/digital-twin/benchmark", FARM_ALPHA)
                        .param("asOf", "2026-03-01")
                        .with(as(OPERATOR_ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.farms.length()").value(1))
                .andExpect(jsonPath("$.farms[0].farmId").value(FARM_ALPHA.toString()))
                .andExpect(jsonPath("$.farms[0].reference").value(true));

        // the other org's owner view: only that org's farm; a zone-less farm reports null KPIs, not zero
        mvc.perform(get("/api/v1/farms/{f}/gis/digital-twin/benchmark", farmCharlie)
                        .param("asOf", "2026-03-01")
                        .with(as(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.farms.length()").value(1))
                .andExpect(jsonPath("$.farms[0].farmId").value(farmCharlie.toString()))
                .andExpect(jsonPath("$.farms[0].kpis.zones").value(0))
                .andExpect(jsonPath("$.farms[0].kpis.meanNdvi").isEmpty())
                .andExpect(jsonPath("$.farms[0].ranks.meanNdvi").isEmpty());

        // asOf optional: resolves like the state endpoint
        mvc.perform(get("/api/v1/farms/{f}/gis/digital-twin/benchmark", FARM_ALPHA).with(as(MANAGER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.asOfDate").isNotEmpty());

        // no access to the reference farm, stranger, unknown farm -> 403
        mvc.perform(get("/api/v1/farms/{f}/gis/digital-twin/benchmark", FARM_BRAVO).with(as(OPERATOR_ALPHA)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/{f}/gis/digital-twin/benchmark", FARM_ALPHA).with(as(stranger)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/{f}/gis/digital-twin/benchmark", UUID.randomUUID()).with(as(MANAGER)))
                .andExpect(status().isForbidden());
    }

    @Autowired com.bumi.agropastura.gis.service.GisDigitalTwinService digitalTwinService;
    @Autowired com.bumi.agropastura.mapper.FarmMapper farmMapper;

    @Test
    void digitalTwinBenchmark_serviceFailsClosedOnCrossOrganizationPeer_andCapsFarms() {
        UUID otherOrg = UUID.fromString("a0000000-0000-0000-0000-0000000000c9");
        jdbc.update("insert into organizations (id, name) values (?, 'Other Org C')", otherOrg);
        UUID foreign = UUID.fromString("c0000000-0000-0000-0000-0000000000c9");
        jdbc.update("insert into farms (id, organization_id, code, name) values (?, ?, 'FOREIGN', 'Foreign')", foreign, otherOrg);
        var peers = List.of(farmMapper.selectById(FARM_ALPHA), farmMapper.selectById(foreign));
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> digitalTwinService.benchmark(FARM_ALPHA, java.time.LocalDate.of(2026, 3, 1), peers));

        // 30 extra farms in the demo org: capped at 25 shown, reference included, total reported
        UUID demoOrg = UUID.fromString("a0000000-0000-0000-0000-000000000001");
        for (int i = 1; i <= 30; i++) {
            jdbc.update("insert into farms (id, organization_id, code, name) values (?, ?, ?, ?)",
                    UUID.fromString("c0000000-0000-0000-0000-0000000010%02d".formatted(i)), demoOrg,
                    "CAP%02d".formatted(i), "Cap farm " + i);
        }
        var all = farmMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.bumi.agropastura.entity.Farm>()
                .eq(com.bumi.agropastura.entity.Farm::getOrganizationId, demoOrg));
        var dto = digitalTwinService.benchmark(FARM_BRAVO, java.time.LocalDate.of(2026, 3, 1), all);
        assertEquals(25, dto.farms().size());
        assertEquals(32, dto.totalPeerFarms());
        assertTrue(dto.truncated());
        assertTrue(dto.farms().stream().anyMatch(f -> f.reference() && f.farmId().equals(FARM_BRAVO)));
    }

    private void liveAlert(String code, UUID zone, String details) {
        jdbc.update("insert into anomaly_alerts (farm_id, zone_id, dedup_key, code, severity, message, details, "
                        + "first_seen_date, last_seen_date) values (?, ?, ?, ?, 'WARNING', 'm', ?::jsonb, "
                        + "date '2026-03-10', date '2026-03-10')",
                FARM_ALPHA, zone, "gis-test:" + UUID.randomUUID(), code, details);
    }

    private com.fasterxml.jackson.databind.JsonNode network() throws Exception {
        return new com.fasterxml.jackson.databind.ObjectMapper().readTree(mvc.perform(
                get("/api/v1/farms/{f}/gis/hydraulics/network", FARM_ALPHA).with(as(SUPERVISOR_ALPHA)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    /** code of each node or edge that carries the alert code */
    private static java.util.Set<String> carrying(com.fasterxml.jackson.databind.JsonNode list, String alert) {
        java.util.Set<String> out = new java.util.TreeSet<>();
        list.forEach(x -> x.path("alerts").forEach(a -> {
            if (alert.equals(a.path("code").asText())) out.add(x.path("code").asText());
        }));
        return out;
    }

    private static final String LINE_A = "f3000000-0000-0000-0000-00000000000a";

    @Test
    void lineAlertsAreProjectedOntoTheLinkedEdgesAndTheirZoneIntakes() throws Exception {
        liveAlert("CLOGGED_LINE", null, "{\"lineId\": \"" + LINE_A + "\"}");
        liveAlert("PIPE_BURST_LEAK", null, "{\"lineId\": \"f3000000-0000-0000-0000-00000000000c\"}");
        var net = network();
        assertEquals(java.util.Set.of("HE-M1-LA-C1", "HE-M1-LA-N1"), carrying(net.path("edges"), "CLOGGED_LINE"));
        assertEquals(java.util.Set.of("HN-Z-CORN-01", "HN-Z-NAPIER-01"), carrying(net.path("nodes"), "CLOGGED_LINE"));
        assertEquals(java.util.Set.of("HE-M2-LC-C2"), carrying(net.path("edges"), "PIPE_BURST_LEAK"));
    }

    @Test
    void aZoneSuspicionMarksItsOwnIntakeAndTheEdgesOfItsLines() throws Exception {
        liveAlert("SUSPECT_CLOG_OR_LEAK", ZONE_CORN_01, "{\"lineIds\": [\"" + LINE_A + "\"]}");
        var net = network();
        assertEquals(java.util.Set.of("HE-M1-LA-C1", "HE-M1-LA-N1"), carrying(net.path("edges"), "SUSPECT_CLOG_OR_LEAK"));
        assertEquals(java.util.Set.of("HN-Z-CORN-01"), carrying(net.path("nodes"), "SUSPECT_CLOG_OR_LEAK"));
    }

    @Test
    void capacityAlertsAreProjectedOntoThePumpNodes_andResolvedOnesAreNot() throws Exception {
        liveAlert("PUMP_CAPACITY_EXCEEDED", null, "{\"exceeded\": [{\"pumps\": \"P-1+P-2\"}]}");
        var net = network();
        assertEquals(java.util.Set.of("HN-P-1", "HN-P-2"), carrying(net.path("nodes"), "PUMP_CAPACITY_EXCEEDED"));
        assertEquals(java.util.Set.of(), carrying(net.path("edges"), "PUMP_CAPACITY_EXCEEDED"));

        UUID supply = UUID.randomUUID();
        jdbc.update("insert into power_supplies (id, farm_id, code, name) values (?, ?, 'PLN-T', 't')", supply, FARM_ALPHA);
        jdbc.update("insert into pump_power_versions (farm_id, pump_id, power_supply_id, effective_from, rated_power_w) "
                + "values (?, 'f1000000-0000-0000-0000-000000000002', ?, date '2026-01-01', 750)", FARM_ALPHA, supply);
        liveAlert("POWER_CAP_EXCEEDED", null, "{\"exceeded\": [{\"supply\": \"PLN-T\"}]}");
        assertEquals(java.util.Set.of("HN-P-2"), carrying(network().path("nodes"), "POWER_CAP_EXCEEDED"));

        jdbc.update("insert into alert_transitions (alert_id, from_status, to_status, actor_type, reason) "
                + "select id, 'OPEN', 'RESOLVED', 'system', 't' from anomaly_alerts where dedup_key like 'gis-test:%'");
        assertEquals(java.util.Set.of(), carrying(network().path("nodes"), "PUMP_CAPACITY_EXCEEDED"));
    }
}
