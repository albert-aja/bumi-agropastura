package com.bumi.agropastura.horticulture;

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
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Integration tests for H2 Slice 7: growing media, short crop cycles, and nutrient readings. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class HorticultureApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    private UUID orgA, orgB, farmA, farmB, zoneA, managerA, supervisorA, operatorA, livestockOnlyA, outsiderB;

    @BeforeEach
    void fixtures() {
        orgA = UUID.randomUUID();
        orgB = UUID.randomUUID();
        farmA = UUID.randomUUID();
        farmB = UUID.randomUUID();
        zoneA = UUID.randomUUID();
        managerA = UUID.randomUUID();
        supervisorA = UUID.randomUUID();
        operatorA = UUID.randomUUID();
        livestockOnlyA = UUID.randomUUID();
        outsiderB = UUID.randomUUID();

        for (UUID u : new UUID[]{managerA, supervisorA, operatorA, livestockOnlyA, outsiderB}) {
            jdbc.update("insert into auth.users (id) values (?)", u);
        }
        jdbc.update("insert into organizations (id, name) values (?, 'Org A'), (?, 'Org B')", orgA, orgB);
        jdbc.update("insert into farms (id, organization_id, code, name) values (?, ?, 'FA', 'Farm A'), (?, ?, 'FB', 'Farm B')",
                farmA, orgA, farmB, orgB);

        UUID blockA = UUID.randomUUID();
        jdbc.update("insert into blocks (id, farm_id, code, name) values (?, ?, 'B1', 'Block 1')", blockA, farmA);
        UUID soilProfile = jdbc.queryForObject("select id from soil_profile_versions limit 1", UUID.class);
        jdbc.update("insert into zones (id, farm_id, block_id, code, name, area_m2, soil_profile_version_id)"
                + " values (?, ?, ?, 'Z1', 'Hydro Bay 1', 120, ?)", zoneA, farmA, blockA, soilProfile);

        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'manager')", orgA, managerA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgA, supervisorA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgA, operatorA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgA, livestockOnlyA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'manager')", orgB, outsiderB);

        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['crop'])", farmA, supervisorA);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['crop'])", farmA, operatorA);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['livestock'])", farmA, livestockOnlyA);
    }

    @Test
    void lifecycleMediaCycleReadingsAndAdvisoryFlags() throws Exception {
        String mediaJson = mvc.perform(get("/api/v1/farms/" + farmA + "/horticulture/media")
                        .with(jwt().jwt(j -> j.subject(operatorA.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.code == 'nft_leafy')]").exists())
                .andReturn().getResponse().getContentAsString();
        String nftVersionId = java.util.stream.StreamSupport.stream(json.readTree(mediaJson).spliterator(), false)
                .filter(m -> m.get("code").asText().equals("nft_leafy"))
                .findFirst().orElseThrow().get("versionId").asText();

        mvc.perform(post("/api/v1/farms/" + farmA + "/horticulture/media")
                        .with(jwt().jwt(j -> j.subject(managerA.toString())))
                        .header("Idempotency-Key", "med-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "code", "custom_perlite",
                                "name", "Perlite Mix",
                                "mediumKind", "perlite_mix",
                                "targetEcMin", 1.5,
                                "targetEcMax", 2.2,
                                "targetPhMin", 5.6,
                                "targetPhMax", 6.4))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("custom_perlite"));

        String cycleBody = json.writeValueAsString(Map.of(
                "zoneId", zoneA.toString(),
                "cycleCode", "HYD-001",
                "cropName", "Butterhead Lettuce",
                "systemKind", "nft",
                "growingMediumVersionId", nftVersionId,
                "sownOn", LocalDate.now().minusDays(14).toString(),
                "plantCount", 400));
        String cycleRes = mvc.perform(post("/api/v1/farms/" + farmA + "/horticulture/cycles")
                        .with(jwt().jwt(j -> j.subject(supervisorA.toString())))
                        .header("Idempotency-Key", "cyc-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cycleBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.targetEcMin").value(1.2))
                .andReturn().getResponse().getContentAsString();
        String cycleId = json.readTree(cycleRes).get("id").asText();

        // Idempotent replay returns same cycle
        mvc.perform(post("/api/v1/farms/" + farmA + "/horticulture/cycles")
                        .with(jwt().jwt(j -> j.subject(supervisorA.toString())))
                        .header("Idempotency-Key", "cyc-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cycleBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(cycleId));

        // Out-of-range EC reading triggers advisory flag
        String readingRes = mvc.perform(post("/api/v1/farms/" + farmA + "/horticulture/readings")
                        .with(jwt().jwt(j -> j.subject(operatorA.toString())))
                        .header("Idempotency-Key", "rd-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "zoneId", zoneA.toString(),
                                "cycleId", cycleId,
                                "observedAt", Instant.now().toString(),
                                "ecMsCm", 2.9,
                                "ph", 6.0,
                                "reservoirAction", "reading"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ecOutOfRange").value(true))
                .andExpect(jsonPath("$.phOutOfRange").value(false))
                .andReturn().getResponse().getContentAsString();
        String readingId = json.readTree(readingRes).get("id").asText();

        // Append-only void + duplicate void conflict
        String voidPayload = json.writeValueAsString(Map.of(
                "zoneId", zoneA.toString(),
                "cycleId", cycleId,
                "observedAt", Instant.now().toString(),
                "correctsId", readingId,
                "voided", true));
        mvc.perform(post("/api/v1/farms/" + farmA + "/horticulture/readings")
                        .with(jwt().jwt(j -> j.subject(operatorA.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voidPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.voided").value(true));

        // Complete cycle with yield
        mvc.perform(patch("/api/v1/farms/" + farmA + "/horticulture/cycles/" + cycleId)
                        .with(jwt().jwt(j -> j.subject(supervisorA.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("status", "completed", "yieldKg", 64.5))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("completed"))
                .andExpect(jsonPath("$.yieldKg").value(64.5));

        mvc.perform(get("/api/v1/farms/" + farmA + "/horticulture/summary")
                        .with(jwt().jwt(j -> j.subject(operatorA.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.completedCycles").value(1))
                .andExpect(jsonPath("$.totalYieldKg").value(64.5));

        // refused calls go last: a failed insert aborts the shared test transaction
        mvc.perform(post("/api/v1/farms/" + farmA + "/horticulture/readings")
                        .with(jwt().jwt(j -> j.subject(operatorA.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(voidPayload))
                .andExpect(status().isConflict());
    }

    @Test
    void enforcesTenantRoleScopeAndModuleFlag() throws Exception {
        // Cross-farm denied
        mvc.perform(get("/api/v1/farms/" + farmA + "/horticulture/cycles")
                        .with(jwt().jwt(j -> j.subject(outsiderB.toString()))))
                .andExpect(status().isForbidden());

        // Missing crop scope denied
        mvc.perform(get("/api/v1/farms/" + farmA + "/horticulture/cycles")
                        .with(jwt().jwt(j -> j.subject(livestockOnlyA.toString()))))
                .andExpect(status().isForbidden());

        // Field operator cannot create cycles
        mvc.perform(post("/api/v1/farms/" + farmA + "/horticulture/cycles")
                        .with(jwt().jwt(j -> j.subject(operatorA.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "zoneId", zoneA.toString(),
                                "cycleCode", "HYD-DENY",
                                "cropName", "Kale",
                                "systemKind", "dwc",
                                "sownOn", LocalDate.now().toString()))))
                .andExpect(status().isForbidden());

        // Disabled module flag returns 403
        jdbc.update("update org_module_configs set enabled = false where organization_id = ? and module_key = 'horticulture_hydroponics'", orgA);
        mvc.perform(get("/api/v1/farms/" + farmA + "/horticulture/cycles")
                        .with(jwt().jwt(j -> j.subject(managerA.toString()))))
                .andExpect(status().isForbidden());
    }
}
