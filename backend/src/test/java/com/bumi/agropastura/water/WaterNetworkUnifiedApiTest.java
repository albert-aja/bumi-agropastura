package com.bumi.agropastura.water;

import com.bumi.agropastura.service.HydraulicsCapacityService;
import com.bumi.agropastura.service.HydraulicsLineService;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class WaterNetworkUnifiedApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired HydraulicsLineService hydraulicsLine;
    @Autowired HydraulicsCapacityService hydraulicsCapacity;

    UUID supervisor, operator, orgId, otherOrgId, farmId, otherFarmId, zoneId, otherZoneId;

    @BeforeEach
    void fixtures() {
        supervisor = UUID.randomUUID();
        operator = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?), (?)", supervisor, operator);
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT WN1') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT WN2') returning id", UUID.class);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, supervisor);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgId, operator);

        farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone, utm_srid) values (?, 'WN1', 'WN One', 'Asia/Jakarta', 32748) returning id",
                UUID.class, orgId);
        otherFarmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone, utm_srid) values (?, 'WN2', 'WN Two', 'Asia/Jakarta', 32748) returning id",
                UUID.class, otherOrgId);

        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['water','map'])",
                farmId, supervisor);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['water','map'])",
                farmId, operator);

        UUID soilVerId = jdbc.queryForObject(
                "select spv.id from soil_profile_versions spv join soil_profiles sp on sp.id = spv.soil_profile_id"
                        + " where sp.organization_id is null order by sp.code, spv.version desc limit 1", UUID.class);
        zoneId = jdbc.queryForObject(
                "insert into zones (farm_id, code, name, area_m2, soil_profile_version_id)"
                        + " values (?, 'Z1', 'Zone 1', 1000, ?) returning id", UUID.class, farmId, soilVerId);
        otherZoneId = jdbc.queryForObject(
                "insert into zones (farm_id, code, name, area_m2, soil_profile_version_id)"
                        + " values (?, 'Z2', 'Zone 2', 1000, ?) returning id", UUID.class, otherFarmId, soilVerId);
    }

    @Test
    void unifiedCreateSyncsOperationalAndGisAndEvaluatesHydraulics() throws Exception {
        // 1. Water source with point geometry
        MvcResult wsRes = mvc.perform(post("/api/v1/farms/" + farmId + "/water-network/sources")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"WS-1","name":"Main Borehole","sourceType":"borehole",
                                 "capacityM3":500,"reliableFlowLMin":120,
                                 "geometry":{"type":"Point","coordinates":[107.60,-6.90]}}"""))
                .andExpect(status().isCreated())
                .andReturn();
        UUID wsId = UUID.fromString(json.readTree(wsRes.getResponse().getContentAsString()).get("id").asText());
        UUID wsNodeId = jdbc.queryForObject(
                "select id from hydraulic_nodes where farm_id = ? and linked_table = 'water_sources' and linked_id = ?",
                UUID.class, farmId, wsId);

        // 2. Pump node -> atomically creates pumps row
        MvcResult pumpRes = mvc.perform(post("/api/v1/farms/" + farmId + "/water-network/nodes")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nodeKind":"pump","code":"P-1","name":"Pump One","ratedFlowLMin":100,
                                 "geometry":{"type":"Point","coordinates":[107.601,-6.901]}}"""))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode pumpJson = json.readTree(pumpRes.getResponse().getContentAsString());
        UUID pumpNodeId = UUID.fromString(pumpJson.get("id").asText());
        UUID pumpId = UUID.fromString(pumpJson.get("linkedId").asText());
        assertEquals(1, jdbc.queryForObject("select count(*) from pumps where id = ? and farm_id = ?", Integer.class, pumpId, farmId));

        // 3. Manifold node -> atomically creates manifolds row
        MvcResult manRes = mvc.perform(post("/api/v1/farms/" + farmId + "/water-network/nodes")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nodeKind":"manifold","code":"M-1","name":"Manifold One"}"""))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode manJson = json.readTree(manRes.getResponse().getContentAsString());
        UUID manNodeId = UUID.fromString(manJson.get("id").asText());
        UUID manId = UUID.fromString(manJson.get("linkedId").asText());
        assertEquals(1, jdbc.queryForObject("select count(*) from manifolds where id = ? and farm_id = ?", Integer.class, manId, farmId));

        // 4. Zone intake node linked to zoneId
        MvcResult znRes = mvc.perform(post("/api/v1/farms/" + farmId + "/water-network/nodes")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nodeKind":"zone_intake","code":"ZI-1","name":"Zone 1 Intake",
                                 "linkedTable":"zones","linkedId":"%s"}""".formatted(zoneId)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID zoneNodeId = UUID.fromString(json.readTree(znRes.getResponse().getContentAsString()).get("id").asText());

        // 5. Edges: ws -> pump, pump -> manifold (creates pump_manifold_links), manifold -> zone (creates irrigation_line + links)
        mvc.perform(post("/api/v1/farms/" + farmId + "/water-network/edges")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"E-WS-P","name":"Intake","edgeKind":"intake_pipe",
                                 "fromNodeId":"%s","toNodeId":"%s"}""".formatted(wsNodeId, pumpNodeId)))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/farms/" + farmId + "/water-network/edges")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"E-P-M","name":"Main","edgeKind":"main_line",
                                 "fromNodeId":"%s","toNodeId":"%s"}""".formatted(pumpNodeId, manNodeId)))
                .andExpect(status().isCreated());
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from pump_manifold_links where farm_id = ? and pump_id = ? and manifold_id = ?",
                Integer.class, farmId, pumpId, manId));

        MvcResult lineEdgeRes = mvc.perform(post("/api/v1/farms/" + farmId + "/water-network/edges")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"E-M-Z1","name":"Lateral 1","edgeKind":"lateral_line",
                                 "fromNodeId":"%s","toNodeId":"%s",
                                 "createIrrigationLine":true,"ratedFlowLMin":80,"allocationFraction":1,
                                 "geometry":{"type":"LineString","coordinates":[[107.601,-6.901],[107.602,-6.901]]}}"""
                                .formatted(manNodeId, zoneNodeId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lengthM").isNumber())
                .andReturn();
        JsonNode lineEdgeJson = json.readTree(lineEdgeRes.getResponse().getContentAsString());
        UUID lineEdgeId = UUID.fromString(lineEdgeJson.get("id").asText());
        UUID lineId = UUID.fromString(lineEdgeJson.get("linkedIrrigationLineId").asText());
        double initialLength = lineEdgeJson.get("lengthM").asDouble();
        assertTrue(initialLength > 50, "UTM length should be computed in meters");

        assertEquals(1, jdbc.queryForObject(
                "select count(*) from manifold_line_links where farm_id = ? and manifold_id = ? and irrigation_line_id = ?",
                Integer.class, farmId, manId, lineId));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from zone_irrigation_lines where farm_id = ? and zone_id = ? and irrigation_line_id = ?",
                Integer.class, farmId, zoneId, lineId));

        // 6. Verify unified GET /water-network returns both operational + GIS projections
        mvc.perform(get("/api/v1/farms/" + farmId + "/water-network")
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pumps.length()").value(1))
                .andExpect(jsonPath("$.manifolds.length()").value(1))
                .andExpect(jsonPath("$.waterSources.length()").value(1))
                .andExpect(jsonPath("$.nodes.length()").value(4))
                .andExpect(jsonPath("$.edges.length()").value(3))
                .andExpect(jsonPath("$.zoneLinks.length()").value(1));

        // 7. Moving edge geometry appends spatial_feature_versions and updates UTM length
        UUID edgeAssetId = UUID.fromString(lineEdgeJson.get("spatialAssetId").asText());
        MvcResult movedRes = mvc.perform(put("/api/v1/farms/" + farmId + "/water-network/edges/" + lineEdgeId)
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"E-M-Z1","name":"Lateral 1 Extended","edgeKind":"lateral_line",
                                 "fromNodeId":"%s","toNodeId":"%s","ratedFlowLMin":80,
                                 "geometry":{"type":"LineString","coordinates":[[107.601,-6.901],[107.603,-6.901]]}}"""
                                .formatted(manNodeId, zoneNodeId)))
                .andExpect(status().isOk())
                .andReturn();
        double movedLength = json.readTree(movedRes.getResponse().getContentAsString()).get("lengthM").asDouble();
        assertTrue(movedLength > initialLength * 1.5, "extended edge should have larger UTM length");
        assertEquals(2, jdbc.queryForObject(
                "select count(*) from spatial_feature_versions where farm_id = ? and subject_type = 'spatial_asset' and subject_id = ?",
                Integer.class, farmId, edgeAssetId));

        // 8. Validate endpoint reports 0 drift, 0 cycles, 0 orphans, 0 disconnected zones
        mvc.perform(get("/api/v1/farms/" + farmId + "/water-network/validate")
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cycleCount").value(0))
                .andExpect(jsonPath("$.orphanNodeCount").value(0))
                .andExpect(jsonPath("$.orphanLineCount").value(0))
                .andExpect(jsonPath("$.disconnectedZoneCount").value(0))
                .andExpect(jsonPath("$.driftCount").value(0));

        // 9. hydraulics.line@1 & hydraulics.capacity@1 run cleanly against synced operational tables
        assertDoesNotThrow(() -> hydraulicsLine.run("hydraulics.line", farmId, lineId, LocalDate.of(2026, 6, 15),
                "wn-line-" + lineId, supervisor));
        assertDoesNotThrow(() -> hydraulicsCapacity.run("hydraulics.capacity", farmId, farmId, LocalDate.now().plusDays(1),
                "wn-cap-" + farmId, supervisor));

        // 10. Deleting an in-use line edge returns 409 IN_USE_RETIRE_INSTEAD; soft retire succeeds
        jdbc.update("""
                insert into irrigation_plans (farm_id, zone_id, irrigation_line_id, plan_date, planned_depth_mm, status)
                values (?, ?, ?, current_date + 1, 5.0, 'planned')
                """, farmId, zoneId, lineId);
        mvc.perform(delete("/api/v1/farms/" + farmId + "/water-network/edges/" + lineEdgeId)
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IN_USE_RETIRE_INSTEAD"));

        mvc.perform(delete("/api/v1/farms/" + farmId + "/water-network/edges/" + lineEdgeId + "?retire=true")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("retired"));
        assertEquals("retired", jdbc.queryForObject("select status from irrigation_lines where id = ?", String.class, lineId));
    }

    @Test
    void rbacAndCrossFarmIsolationAndValidationWarnings() throws Exception {
        // field_operator cannot write topology
        mvc.perform(post("/api/v1/farms/" + farmId + "/water-network/nodes")
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nodeKind":"pump","code":"P-DENY","name":"Denied"}"""))
                .andExpect(status().isForbidden());

        // Cross-farm zone link rejected with 403
        mvc.perform(post("/api/v1/farms/" + farmId + "/water-network/nodes")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nodeKind":"zone_intake","code":"ZI-X","name":"Cross",
                                 "linkedTable":"zones","linkedId":"%s"}""".formatted(otherZoneId)))
                .andExpect(status().isForbidden());

        // Create two junction nodes with a cycle and no water source -> validation detects cycle & orphans & unplaced
        UUID j1 = UUID.fromString(json.readTree(mvc.perform(post("/api/v1/farms/" + farmId + "/water-network/nodes")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nodeKind":"junction","code":"J1","name":"J1"}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText());
        UUID j2 = UUID.fromString(json.readTree(mvc.perform(post("/api/v1/farms/" + farmId + "/water-network/nodes")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nodeKind":"junction","code":"J2","name":"J2"}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText());

        mvc.perform(post("/api/v1/farms/" + farmId + "/water-network/edges")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"EC1","name":"C1","edgeKind":"main_line","fromNodeId":"%s","toNodeId":"%s"}"""
                                .formatted(j1, j2)))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/farms/" + farmId + "/water-network/edges")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"EC2","name":"C2","edgeKind":"main_line","fromNodeId":"%s","toNodeId":"%s"}"""
                                .formatted(j2, j1)))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/farms/" + farmId + "/water-network/validate")
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cycleCount").value(2))
                .andExpect(jsonPath("$.orphanNodeCount").value(2))
                .andExpect(jsonPath("$.unplacedAssetCount").value(4));
    }

    @Test
    void setupWaterLineAppearsInUnifiedGraphUnplaced() throws Exception {
        jdbc.update("update farm_memberships set role = 'manager', scopes = array['water','map'] where farm_id = ? and user_id = ?",
                farmId, supervisor);

        mvc.perform(post("/api/v1/farms/" + farmId + "/water-lines")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pumpCode":"SP1","pumpName":"Setup Pump","manifoldCode":"SM1","manifoldName":"Setup Manifold",
                                 "code":"SL1","name":"Setup Line","flowRateLMin":45,
                                 "zones":[{"zoneId":"%s","share":1}]}""".formatted(zoneId)))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/farms/" + farmId + "/water-network")
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pumps.length()").value(1))
                .andExpect(jsonPath("$.manifolds.length()").value(1))
                .andExpect(jsonPath("$.nodes.length()").value(3))
                .andExpect(jsonPath("$.edges.length()").value(2))
                .andExpect(jsonPath("$.zoneLinks.length()").value(1));
    }
}
