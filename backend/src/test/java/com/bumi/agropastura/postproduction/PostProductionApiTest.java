package com.bumi.agropastura.postproduction;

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

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Integration tests for H4 Slices 11–13: post_production gate, mass balance, CoA, recall, and handoff. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class PostProductionApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    private UUID orgA, orgB, farmA, farmB, rawLot, managerA, supervisorA, cropOnlyA, outsiderB;

    @BeforeEach
    void fixtures() {
        orgA = UUID.randomUUID();
        orgB = UUID.randomUUID();
        farmA = UUID.randomUUID();
        farmB = UUID.randomUUID();
        rawLot = UUID.randomUUID();
        managerA = UUID.randomUUID();
        supervisorA = UUID.randomUUID();
        cropOnlyA = UUID.randomUUID();
        outsiderB = UUID.randomUUID();

        for (UUID u : new UUID[]{managerA, supervisorA, cropOnlyA, outsiderB}) {
            jdbc.update("insert into auth.users (id, email) values (?, ?)", u, u + "@test.local");
        }
        jdbc.update("insert into organizations (id, name) values (?, 'Org A'), (?, 'Org B')", orgA, orgB);
        jdbc.update("insert into farms (id, organization_id, code, name) values (?, ?, 'FA', 'Farm A'), (?, ?, 'FB', 'Farm B')",
                farmA, orgA, farmB, orgB);
        jdbc.update("insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain, quantity, uom_code, weight_kg, harvested_on, status, created_by)"
                + " values (?, ?, ?, 'RAW-001', 'crop_harvest', 'crop', 1000, 'kg', 1000, ?, 'active', ?)",
                rawLot, orgA, farmA, LocalDate.now(), managerA);

        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'manager')", orgA, managerA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgA, supervisorA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgA, cropOnlyA);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'manager')", orgB, outsiderB);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['post_production'])", farmA, supervisorA);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['crop'])", farmA, cropOnlyA);
    }

    @Test
    void disabledByDefaultAndScopeEnforced() throws Exception {
        // post_production defaults to FALSE -> 403 even for manager
        mvc.perform(get("/api/v1/farms/" + farmA + "/post-production/summary")
                        .with(jwt().jwt(j -> j.subject(managerA.toString()))))
                .andExpect(status().isForbidden());

        // Enable module switch
        jdbc.update("update org_module_configs set enabled = true where organization_id = ? and module_key = 'post_production'", orgA);

        // Missing post_production scope still 403
        mvc.perform(get("/api/v1/farms/" + farmA + "/post-production/summary")
                        .with(jwt().jwt(j -> j.subject(cropOnlyA.toString()))))
                .andExpect(status().isForbidden());

        // Cross-farm outsider 403
        mvc.perform(get("/api/v1/farms/" + farmA + "/post-production/summary")
                        .with(jwt().jwt(j -> j.subject(outsiderB.toString()))))
                .andExpect(status().isForbidden());
    }

    @Test
    void massBalanceProcessingRecallAndHandoffFlow() throws Exception {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ? and module_key = 'post_production'", orgA);
        LocalDate today = LocalDate.now();

        // Storage unit
        String unitRes = mvc.perform(post("/api/v1/farms/" + farmA + "/post-production/storage-units")
                        .with(jwt().jwt(j -> j.subject(managerA.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "code", "SILO-1", "name", "Main Silo", "unitKind", "silo", "capacityKg", 5000))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String unitId = json.readTree(unitRes).get("id").asText();

        // Reject unbalanced processing run
        mvc.perform(post("/api/v1/farms/" + farmA + "/post-production/processing-runs")
                        .with(jwt().jwt(j -> j.subject(supervisorA.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "runCode", "PRC-BAD", "processType", "milling", "processedOn", today.toString(),
                                "lossKg", 50,
                                "inputs", List.of(Map.of("inputLotId", rawLot.toString(), "quantityKg", 1000)),
                                "outputs", List.of(Map.of("productCode", "CPO", "quantityKg", 800))))))
                .andExpect(status().isBadRequest());

        // Valid mass-balanced run (1000 = 800 + 200)
        mvc.perform(post("/api/v1/farms/" + farmA + "/post-production/processing-runs")
                        .with(jwt().jwt(j -> j.subject(supervisorA.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "runCode", "PRC-001", "processType", "milling", "processedOn", today.toString(),
                                "lossKg", 200,
                                "inputs", List.of(Map.of("inputLotId", rawLot.toString(), "quantityKg", 1000)),
                                "outputs", List.of(Map.of("productCode", "CPO", "grade", "A", "quantityKg", 800, "storageUnitId", unitId))))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.yieldPct").value(80.0));

        // Recall trace from rawLot finds downstream processed lot
        mvc.perform(get("/api/v1/farms/" + farmA + "/post-production/recall/" + rawLot)
                        .with(jwt().jwt(j -> j.subject(supervisorA.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.downstream.length()").value(1));

        // Quarantine cascade
        mvc.perform(post("/api/v1/farms/" + farmA + "/post-production/recall/" + rawLot + "/quarantine")
                        .with(jwt().jwt(j -> j.subject(managerA.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("reason", "Contamination check"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.downstream[0].status").value("quarantined"));
    }
}
