package com.bumi.agropastura.setup;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class ZoneSetupApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    UUID owner, farmManager, supervisor, orgId, otherOrgId, farmId, otherFarmId, soilVerId, otherOrgSoilVerId, otherBlockId;

    private static final String POLY_A = "{\"type\":\"Polygon\",\"coordinates\":[[[115.0,-2.0],[115.001,-2.0],[115.001,-2.001],[115.0,-2.001],[115.0,-2.0]]]}";
    private static final String POLY_B = "{\"type\":\"Polygon\",\"coordinates\":[[[115.002,-2.0],[115.003,-2.0],[115.003,-2.001],[115.002,-2.001],[115.002,-2.0]]]}";

    @BeforeEach
    void fixtures() {
        owner = UUID.randomUUID();
        farmManager = UUID.randomUUID();
        supervisor = UUID.randomUUID();
        for (UUID u : List.of(owner, farmManager, supervisor)) {
            jdbc.update("insert into auth.users(id) values (?)", u);
        }
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT ZoneA') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT ZoneB') returning id", UUID.class);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", orgId, owner);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, farmManager);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, supervisor);

        farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, 'ZA', 'Zone A', 'Asia/Jakarta') returning id",
                UUID.class, orgId);
        otherFarmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, 'ZB', 'Zone B', 'Asia/Jakarta') returning id",
                UUID.class, otherOrgId);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['crop'])", farmId, farmManager);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role) values (?, ?, 'supervisor')", farmId, supervisor);

        otherBlockId = jdbc.queryForObject(
                "insert into blocks (farm_id, code, name) values (?, 'OB-1', 'Other Block') returning id",
                UUID.class, otherFarmId);
        soilVerId = jdbc.queryForObject(
                "select spv.id from soil_profile_versions spv join soil_profiles sp on sp.id = spv.soil_profile_id"
                        + " where sp.organization_id is null order by sp.code, spv.version desc limit 1", UUID.class);
        UUID foreignSoil = jdbc.queryForObject(
                "insert into soil_profiles (organization_id, code, name) values (?, 'FOREIGN_SOIL', 'Foreign') returning id",
                UUID.class, otherOrgId);
        otherOrgSoilVerId = jdbc.queryForObject(
                "insert into soil_profile_versions (soil_profile_id, version, field_capacity_mm, wilting_point_mm,"
                        + " max_daily_drainage_rate_mm, readily_available_fraction, runoff_factor)"
                        + " values (?, 1, 120, 40, 10, 0.5, 0.2) returning id", UUID.class, foreignSoil);
    }

    @Test
    void options_onlyUsableTemplates() throws Exception {
        UUID ownSoil = jdbc.queryForObject(
                "insert into soil_profiles (organization_id, code, name) values (?, 'OWN_SOIL', 'Own') returning id",
                UUID.class, orgId);
        jdbc.update("insert into soil_profile_versions (soil_profile_id, version, field_capacity_mm, wilting_point_mm,"
                + " max_daily_drainage_rate_mm, readily_available_fraction, runoff_factor)"
                + " values (?, 1, 140, 50, 10, 0.5, 0.2)", ownSoil);

        UUID badCrop = jdbc.queryForObject(
                "insert into crop_profiles (organization_id, code, name, category) values (?, 'BAD_CROP', 'Bad', 'annual_row') returning id",
                UUID.class, orgId);
        jdbc.update("insert into crop_profile_versions (crop_profile_id, version, params)"
                + " values (?, 1, '{\"stages\":{\"a\":{\"kc\":0.5},\"b\":{}}}'::jsonb)", badCrop);

        String body = mvc.perform(get("/api/v1/farms/" + farmId + "/setup-options")
                        .with(jwt().jwt(j -> j.subject(owner.toString()))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode root = json.readTree(body);

        boolean hasOwnSoil = false, hasForeignSoil = false;
        for (JsonNode s : root.get("soils")) {
            if ("OWN_SOIL".equals(s.get("code").asText())) hasOwnSoil = true;
            if ("FOREIGN_SOIL".equals(s.get("code").asText())) hasForeignSoil = true;
        }
        assertTrue(hasOwnSoil);
        assertFalse(hasForeignSoil);

        JsonNode corn = null;
        boolean hasBadCrop = false;
        for (JsonNode c : root.get("crops")) {
            if ("CORN".equals(c.get("code").asText())) corn = c;
            if ("BAD_CROP".equals(c.get("code").asText())) hasBadCrop = true;
        }
        assertNotNull(corn);
        assertEquals(List.of("seedling", "growing", "harvest_ready"),
                List.of(corn.get("stages").get(0).asText(), corn.get("stages").get(1).asText(), corn.get("stages").get(2).asText()));
        assertFalse(hasBadCrop);
    }

    @Test
    void zone_typedArea() throws Exception {
        String idRes = mvc.perform(post("/api/v1/farms/" + farmId + "/zones")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"Z-1\",\"name\":\"North\",\"soilProfileVersionId\":\"" + soilVerId + "\",\"areaM2\":25000}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String zoneId = json.readTree(idRes).get("id").asText();

        mvc.perform(get("/api/v1/farms/" + farmId + "/zones")
                        .with(jwt().jwt(j -> j.subject(owner.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + zoneId + "')].code").value("Z-1"));
    }

    @Test
    void zone_border_and_borderWithTypedArea() throws Exception {
        // Border only -> synced metric area
        String idRes = mvc.perform(post("/api/v1/farms/" + farmId + "/zones")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"Z-POLY\",\"name\":\"Poly\",\"soilProfileVersionId\":\"" + soilVerId + "\",\"boundary\":" + POLY_A + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID zId = UUID.fromString(json.readTree(idRes).get("id").asText());
        BigDecimal zoneArea = jdbc.queryForObject("select area_m2 from zones where id = ?", BigDecimal.class, zId);
        BigDecimal featArea = jdbc.queryForObject(
                "select area_m2 from spatial_feature_versions where farm_id = ? and subject_type = 'zone' and subject_id = ? and is_current = true",
                BigDecimal.class, farmId, zId);
        assertEquals(0, featArea.compareTo(zoneArea));

        // Border + typed area -> typed area wins
        String idRes2 = mvc.perform(post("/api/v1/farms/" + farmId + "/zones")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"Z-BOTH\",\"name\":\"Both\",\"soilProfileVersionId\":\"" + soilVerId + "\",\"areaM2\":12345.5,\"boundary\":" + POLY_B + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID zId2 = UUID.fromString(json.readTree(idRes2).get("id").asText());
        BigDecimal zoneArea2 = jdbc.queryForObject("select area_m2 from zones where id = ?", BigDecimal.class, zId2);
        assertEquals(0, new BigDecimal("12345.5").compareTo(zoneArea2));
    }

    @Test
    void zone_neither_orPoint_refused() throws Exception {
        mvc.perform(post("/api/v1/farms/" + farmId + "/zones")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"Z-NONE\",\"name\":\"None\",\"soilProfileVersionId\":\"" + soilVerId + "\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ZONE_NEEDS_AREA"));

        mvc.perform(post("/api/v1/farms/" + farmId + "/zones")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"Z-PT\",\"name\":\"Point\",\"soilProfileVersionId\":\"" + soilVerId + "\","
                                + "\"boundary\":{\"type\":\"Point\",\"coordinates\":[115.0,-2.0]}}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ZONE_NEEDS_AREA"));
    }

    @Test
    void zone_overlap_leavesNothing() throws Exception {
        mvc.perform(post("/api/v1/farms/" + farmId + "/zones")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"Z-A\",\"name\":\"A\",\"soilProfileVersionId\":\"" + soilVerId + "\",\"boundary\":" + POLY_A + "}"))
                .andExpect(status().isCreated());

        // Real committed rollback count is verified in ZoneOverlapRollbackTest (no outer test @Transactional).
        mvc.perform(post("/api/v1/farms/" + farmId + "/zones")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"Z-OV\",\"name\":\"Overlap\",\"soilProfileVersionId\":\"" + soilVerId + "\",\"boundary\":" + POLY_A + "}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ZONE_OVERLAP"));
    }

    @Test
    void zone_foreignBlock_andForeignSoil_refused() throws Exception {
        mvc.perform(post("/api/v1/farms/" + farmId + "/zones")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"Z-FB\",\"name\":\"FB\",\"blockId\":\"" + otherBlockId + "\",\"soilProfileVersionId\":\"" + soilVerId + "\",\"areaM2\":1000}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/farms/" + farmId + "/zones")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"Z-FS\",\"name\":\"FS\",\"soilProfileVersionId\":\"" + otherOrgSoilVerId + "\",\"areaM2\":1000}"))
                .andExpect(status().isForbidden());
        assertEquals(0, jdbc.queryForObject("select count(*) from zones where farm_id = ?", Integer.class, farmId));
    }

    @Test
    void supervisor_and_wrongScope_cannot() throws Exception {
        mvc.perform(get("/api/v1/farms/" + farmId + "/setup-options")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/farms/" + farmId + "/blocks")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"B1\",\"name\":\"B1\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/farms/" + farmId + "/zones")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"Z1\",\"name\":\"Z1\",\"soilProfileVersionId\":\"" + soilVerId + "\",\"areaM2\":1000}"))
                .andExpect(status().isForbidden());

        // Refusal-then-grant for farm-level manager scope
        jdbc.update("update farm_memberships set scopes = array['livestock'] where farm_id = ? and user_id = ?",
                farmId, farmManager);
        mvc.perform(get("/api/v1/farms/" + farmId + "/setup-options")
                        .with(jwt().jwt(j -> j.subject(farmManager.toString()))))
                .andExpect(status().isForbidden());
        jdbc.update("update farm_memberships set scopes = array['crop'] where farm_id = ? and user_id = ?",
                farmId, farmManager);
        mvc.perform(get("/api/v1/farms/" + farmId + "/setup-options")
                        .with(jwt().jwt(j -> j.subject(farmManager.toString()))))
                .andExpect(status().isOk());
    }

    @Test
    void sameKey_twice() throws Exception {
        String body = "{\"code\":\"Z-IDEM\",\"name\":\"Idem\",\"soilProfileVersionId\":\"" + soilVerId + "\",\"areaM2\":5000}";
        String r1 = mvc.perform(post("/api/v1/farms/" + farmId + "/zones")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .header("Idempotency-Key", "zone-key-1")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String r2 = mvc.perform(post("/api/v1/farms/" + farmId + "/zones")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .header("Idempotency-Key", "zone-key-1")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertEquals(json.readTree(r1).get("id").asText(), json.readTree(r2).get("id").asText());
        assertEquals(1, jdbc.queryForObject("select count(*) from zones where farm_id = ? and code = 'Z-IDEM'", Integer.class, farmId));
    }

    @Test
    void import_createsMissingZones() throws Exception {
        jdbc.update("insert into zones (farm_id, code, name, area_m2, soil_profile_version_id)"
                + " values (?, 'Z-EX', 'Existing', 10000, ?)", farmId, soilVerId);

        String geojson = "{\"type\":\"FeatureCollection\",\"features\":["
                + "{\"type\":\"Feature\",\"properties\":{\"code\":\"Z-EX\",\"name\":\"Existing\"},\"geometry\":" + POLY_A + "},"
                + "{\"type\":\"Feature\",\"properties\":{\"code\":\"Z-NEW\",\"name\":\"Imported New\"},\"geometry\":" + POLY_B + "}"
                + "]}";
        MockMultipartFile file = new MockMultipartFile("file", "zones.geojson", "application/geo+json",
                geojson.getBytes(StandardCharsets.UTF_8));

        String uploadRes = mvc.perform(multipart("/api/v1/farms/" + farmId + "/gis/imports")
                        .file(file).param("targetType", "zone")
                        .with(jwt().jwt(j -> j.subject(owner.toString()))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String importId = json.readTree(uploadRes).get("id").asText();

        // Without soil id: 400 as before
        mvc.perform(post("/api/v1/farms/" + farmId + "/gis/imports/" + importId + "/commit")
                        .header("Idempotency-Key", "imp-no-soil")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codeField\":\"code\",\"nameField\":\"name\",\"linkExistingByCode\":true,\"updateExistingGeometry\":true}"))
                .andExpect(status().isBadRequest());

        // With soil id: creates Z-NEW with synced area and saves borders for both
        mvc.perform(post("/api/v1/farms/" + farmId + "/gis/imports/" + importId + "/commit")
                        .header("Idempotency-Key", "imp-with-soil")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codeField\":\"code\",\"nameField\":\"name\",\"linkExistingByCode\":true,"
                                + "\"updateExistingGeometry\":true,\"newZoneSoilProfileVersionId\":\"" + soilVerId + "\"}"))
                .andExpect(status().isOk());

        UUID newZoneId = jdbc.queryForObject("select id from zones where farm_id = ? and code = 'Z-NEW'", UUID.class, farmId);
        BigDecimal newArea = jdbc.queryForObject("select area_m2 from zones where id = ?", BigDecimal.class, newZoneId);
        BigDecimal featArea = jdbc.queryForObject(
                "select area_m2 from spatial_feature_versions where farm_id = ? and subject_type = 'zone' and subject_id = ? and is_current = true",
                BigDecimal.class, farmId, newZoneId);
        assertEquals(0, featArea.compareTo(newArea));
        assertEquals(2, jdbc.queryForObject(
                "select count(*) from spatial_feature_versions where farm_id = ? and subject_type = 'zone' and is_current = true",
                Integer.class, farmId));
    }
}
