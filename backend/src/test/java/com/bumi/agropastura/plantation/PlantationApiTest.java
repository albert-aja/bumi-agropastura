package com.bumi.agropastura.plantation;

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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** H2 Slice 6: plantation stands, age groups, palm counts, nursery batches, and replanting plans. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class PlantationApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    UUID manager, supervisor, operator, stranger, orgId, otherOrgId, farmId, otherFarmId, blockId;

    @BeforeEach
    void fixtures() {
        manager = UUID.randomUUID();
        supervisor = UUID.randomUUID();
        operator = UUID.randomUUID();
        stranger = UUID.randomUUID();
        for (UUID u : List.of(manager, supervisor, operator, stranger)) {
            jdbc.update("insert into auth.users(id) values (?)", u);
        }
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT Plantation') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT OtherPlant') returning id", UUID.class);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", orgId, manager);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, supervisor);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgId, operator);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", otherOrgId, stranger);

        farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Farm Plant', 'UTC') returning id",
                UUID.class, orgId, "FP-" + UUID.randomUUID().toString().substring(0, 6));
        otherFarmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Other Farm', 'UTC') returning id",
                UUID.class, otherOrgId, "FO-" + UUID.randomUUID().toString().substring(0, 6));

        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])", farmId, manager);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['crop'])", farmId, supervisor);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['crop'])", farmId, operator);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])", otherFarmId, stranger);

        blockId = jdbc.queryForObject("insert into blocks (farm_id, code, name) values (?, 'B-A1', 'Block A1') returning id", UUID.class, farmId);
        assertThat(otherFarmId).isNotEqualTo(farmId);
    }

    private ResultActions postJson(UUID user, String path, String body) throws Exception {
        return mvc.perform(post("/api/v1/farms/" + farmId + path)
                .with(jwt().jwt(j -> j.subject(user.toString())))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions getPath(UUID user, String path) throws Exception {
        return mvc.perform(get("/api/v1/farms/" + farmId + path)
                .with(jwt().jwt(j -> j.subject(user.toString()))));
    }

    @Test
    void standsPalmCounts_andAtomicNurseryTransplant() throws Exception {
        int currentYear = LocalDate.now().getYear();
        String standRes = postJson(supervisor, "/plantation/stands", """
                {"blockId":"%s","standCode":"S1","plantingYear":%d,"cropVariety":"Tenera DxP","areaHa":2.5,"initialPalmCount":300,"status":"mature"}
                """.formatted(blockId, currentYear - 10))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ageGroup").value("prime"))
                .andExpect(jsonPath("$.currentPalmCount").value(300))
                .andReturn().getResponse().getContentAsString();
        UUID standId = UUID.fromString(json.readTree(standRes).get("id").asText());

        // Mortality & census & negative refusal
        postJson(supervisor, "/plantation/stands/" + standId + "/counts", """
                {"id":"%s","countedOn":"%s","eventType":"mortality","count":10,"reason":"Storm"}
                """.formatted(UUID.randomUUID(), LocalDate.now()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.currentPalmCount").value(290));
        postJson(supervisor, "/plantation/stands/" + standId + "/counts", """
                {"id":"%s","countedOn":"%s","eventType":"mortality","count":500}
                """.formatted(UUID.randomUUID(), LocalDate.now()))
                .andExpect(status().isConflict());

        // Nursery batch -> transfer_main -> cull -> transplant_out to stand (atomic infill!)
        String batchRes = postJson(supervisor, "/plantation/nursery/batches", """
                {"batchCode":"NB-1","variety":"DxP","sownOn":"%s","initialSeedlings":100,"unitCostIdr":45000}
                """.formatted(LocalDate.now().minusMonths(6)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.liveSeedlings").value(100))
                .andReturn().getResponse().getContentAsString();
        UUID batchId = UUID.fromString(json.readTree(batchRes).get("id").asText());

        postJson(supervisor, "/plantation/nursery/batches/" + batchId + "/movements", """
                {"id":"%s","movedOn":"%s","movementType":"transfer_main"}
                """.formatted(UUID.randomUUID(), LocalDate.now()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stage").value("main_nursery"));
        postJson(supervisor, "/plantation/nursery/batches/" + batchId + "/movements", """
                {"id":"%s","movedOn":"%s","movementType":"cull","quantity":10,"reason":"Weak"}
                """.formatted(UUID.randomUUID(), LocalDate.now()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.liveSeedlings").value(90));
        postJson(supervisor, "/plantation/nursery/batches/" + batchId + "/movements", """
                {"id":"%s","movedOn":"%s","movementType":"transplant_out","quantity":90,"destBlockId":"%s","destStandId":"%s"}
                """.formatted(UUID.randomUUID(), LocalDate.now(), blockId, standId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.liveSeedlings").value(0))
                .andExpect(jsonPath("$.stage").value("depleted"));

        // Stand now reflects 290 + 90 = 380 palms!
        getPath(operator, "/plantation/stands")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].currentPalmCount").value(380));
    }

    @Test
    void replantingPlans_shortfallMissingCost_andRoles() throws Exception {
        String batchRes = postJson(supervisor, "/plantation/nursery/batches", """
                {"batchCode":"NB-2","variety":"DxP","sownOn":"%s","initialSeedlings":120}
                """.formatted(LocalDate.now()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID batchId = UUID.fromString(json.readTree(batchRes).get("id").asText());

        // Supervisor cannot create replanting plans
        postJson(supervisor, "/plantation/replanting-plans", """
                {"blockId":"%s","planCode":"RP-1","plannedYear":2028,"targetSeedlings":200,"nurseryBatchId":"%s"}
                """.formatted(blockId, batchId))
                .andExpect(status().isForbidden());

        // Manager creates unpriced plan -> shortfall = 80, costIncomplete = true
        String planRes = postJson(manager, "/plantation/replanting-plans", """
                {"blockId":"%s","planCode":"RP-1","plannedYear":2028,"areaHa":1.5,"targetSeedlings":200,"nurseryBatchId":"%s"}
                """.formatted(blockId, batchId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.seedlingShortfall").value(80))
                .andExpect(jsonPath("$.estimatedCostIdr").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        UUID planId = UUID.fromString(json.readTree(planRes).get("id").asText());

        // Summary flags incomplete cost for manager and hides cost from operator
        getPath(manager, "/plantation/summary")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.costIncomplete").value(true))
                .andExpect(jsonPath("$.unpricedPlanCount").value(1));
        getPath(operator, "/plantation/summary")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.knownEstimatedCostIdr").doesNotExist());

        // Manager approves plan and sets cost -> incomplete false
        mvc.perform(patch("/api/v1/farms/" + farmId + "/plantation/replanting-plans/" + planId)
                        .with(jwt().jwt(j -> j.subject(manager.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"approved\",\"estimatedCostIdr\":50000000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("approved"));

        JsonNode summary = json.readTree(getPath(manager, "/plantation/summary").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(summary.get("costIncomplete").asBoolean()).isFalse();
        getPath(stranger, "/plantation/summary").andExpect(status().isForbidden());
    }
}
