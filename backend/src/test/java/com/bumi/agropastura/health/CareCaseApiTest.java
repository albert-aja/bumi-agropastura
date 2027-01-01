package com.bumi.agropastura.health;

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
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Sick Animal Care Plans & Worker Treatment Guides integration tests (PostGIS). */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class CareCaseApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    UUID supervisor, operator, stranger, vet, orgId, otherOrgId, farmId, otherFarmId;
    UUID penId, herdId, animalId, otherAnimalId;

    @BeforeEach
    void fixtures() {
        supervisor = UUID.randomUUID();
        operator = UUID.randomUUID();
        stranger = UUID.randomUUID();
        for (UUID u : List.of(supervisor, operator, stranger)) {
            jdbc.update("insert into auth.users(id) values (?)", u);
        }
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT Care') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT OtherCare') returning id", UUID.class);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, supervisor);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgId, operator);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", otherOrgId, stranger);

        farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Farm Care', 'UTC') returning id",
                UUID.class, orgId, "FC-" + UUID.randomUUID().toString().substring(0, 6));
        otherFarmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Other Farm', 'UTC') returning id",
                UUID.class, otherOrgId, "FO-" + UUID.randomUUID().toString().substring(0, 6));

        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['livestock'])", farmId, supervisor);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['livestock'])", farmId, operator);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])", otherFarmId, stranger);

        penId = jdbc.queryForObject("insert into livestock_pens (farm_id, code, name, is_quarantine) values (?, 'P1', 'Pen 1', false) returning id", UUID.class, farmId);
        UUID otherPenId = jdbc.queryForObject("insert into livestock_pens (farm_id, code, name, is_quarantine) values (?, 'OP1', 'Other Pen', false) returning id", UUID.class, otherFarmId);
        herdId = jdbc.queryForObject("insert into animal_groups (farm_id, code, name, species, pen_id, initial_head) values (?, 'H1', 'Herd 1', 'cattle', ?, 10) returning id", UUID.class, farmId, penId);
        UUID otherHerdId = jdbc.queryForObject("insert into animal_groups (farm_id, code, name, species, pen_id, initial_head) values (?, 'OH1', 'Other Herd', 'cattle', ?, 5) returning id", UUID.class, otherFarmId, otherPenId);

        vet = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?)", vet);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgId, vet);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'vet', array['livestock'])", farmId, vet);

        animalId = jdbc.queryForObject(
                "insert into lvs_animals (organization_id, farm_id, group_id, tag, sex, created_by)"
                        + " values (?, ?, ?, 'TAG-CARE-01', 'female', ?) returning id",
                UUID.class, orgId, farmId, herdId, supervisor);
        otherAnimalId = jdbc.queryForObject(
                "insert into lvs_animals (organization_id, farm_id, group_id, tag, sex, created_by)"
                        + " values (?, ?, ?, 'TAG-OTHER-01', 'male', ?) returning id",
                UUID.class, otherOrgId, otherFarmId, otherHerdId, stranger);
    }

    @Test
    void createListTransitionAndPassportEnrichment() throws Exception {
        String createBody = """
                {
                  "animalId": "%s",
                  "conditionName": "Mastitis",
                  "severity": "critical",
                  "careInstructions": "Clean udder and apply vet-prescribed ointment twice daily.",
                  "isolationRequired": true,
                  "openedOn": "%s",
                  "createWorkOrder": true,
                  "checklistItems": [
                    {"label": "Clean udder with warm water", "required": true},
                    {"label": "Apply prescribed ointment", "required": true, "watchOut": "Wear gloves and discard milk"}
                  ]
                }
                """.formatted(animalId, LocalDate.now());

        String res = mvc.perform(post("/api/v1/farms/{farmId}/health/care-cases", farmId)
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .header("Idempotency-Key", "care-create-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.conditionName").value("Mastitis"))
                .andExpect(jsonPath("$.severity").value("critical"))
                .andExpect(jsonPath("$.status").value("active"))
                .andExpect(jsonPath("$.isolationRequired").value(true))
                .andExpect(jsonPath("$.animalTag").value("TAG-CARE-01"))
                .andExpect(jsonPath("$.penName").value("Pen 1"))
                .andExpect(jsonPath("$.workOrderId").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        JsonNode created = json.readTree(res);
        String caseId = created.get("id").asText();
        String woId = created.get("workOrderId").asText();

        // Verify work order checklist watch_out was written
        List<String> watchOuts = jdbc.queryForList(
                "select watch_out from work_order_checklist_items where work_order_id = ? order by position",
                String.class, UUID.fromString(woId));
        assertThat(watchOuts).hasSize(2);
        assertThat(watchOuts.get(0)).contains("Isolation required");
        assertThat(watchOuts.get(1)).isEqualTo("Wear gloves and discard milk");

        // Field operator can read active care cases
        mvc.perform(get("/api/v1/farms/{farmId}/health/care-cases", farmId)
                        .param("status", "active,recovering")
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(caseId));

        // Animal passport surfaces activeCareCases
        mvc.perform(get("/api/v1/farms/{farmId}/passport/animal/{animalId}", farmId, animalId)
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeCareCases[0].caseId").value(caseId))
                .andExpect(jsonPath("$.activeCareCases[0].conditionName").value("Mastitis"))
                .andExpect(jsonPath("$.activeCareCases[0].isolationRequired").value(true))
                .andExpect(jsonPath("$.activeCareCases[0].workOrderId").value(woId));

        // Herd passport also surfaces animal's group? Wait: herd passport shows herd-level or animal cases
        mvc.perform(get("/api/v1/farms/{farmId}/passport/herd/{groupId}", farmId, herdId)
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeCareCases[0].caseId").value(caseId));

        // Append-only transition -> recovering with updated instructions
        String eventBody = """
                {
                  "status": "recovering",
                  "note": "Swelling reduced after 24h",
                  "updatedInstructions": "Continue once daily for 3 more days."
                }
                """;
        mvc.perform(post("/api/v1/farms/{farmId}/health/care-cases/{caseId}/events", farmId, caseId)
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .header("Idempotency-Key", "care-event-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(eventBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("recovering"))
                .andExpect(jsonPath("$.careInstructions").value("Continue once daily for 3 more days."))
                .andExpect(jsonPath("$.latestNote").value("Swelling reduced after 24h"));

        // Close -> cleared, disappears from active,recovering filter & passport
        mvc.perform(post("/api/v1/farms/{farmId}/health/care-cases/{caseId}/events", farmId, caseId)
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .header("Idempotency-Key", "care-clear-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "cleared", "note": "Vet cleared animal"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("cleared"))
                .andExpect(jsonPath("$.careInstructions").value("Continue once daily for 3 more days."));

        mvc.perform(get("/api/v1/farms/{farmId}/health/care-cases", farmId)
                        .param("status", "active,recovering")
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());

        mvc.perform(get("/api/v1/farms/{farmId}/passport/animal/{animalId}", farmId, animalId)
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeCareCases").isEmpty());

        // Event history is append-only (3 rows: active -> recovering -> cleared)
        Integer eventCount = jdbc.queryForObject(
                "select count(*) from lvs_care_case_events where care_case_id = ?",
                Integer.class, UUID.fromString(caseId));
        assertThat(eventCount).isEqualTo(3);
    }

    @Test
    void rbacAndCrossFarmIsolation() throws Exception {
        String createBody = """
                {
                  "animalId": "%s",
                  "conditionName": "Foot Rot",
                  "severity": "moderate",
                  "careInstructions": "Clean hoof and keep dry."
                }
                """.formatted(animalId);

        // field_operator cannot create
        mvc.perform(post("/api/v1/farms/{farmId}/health/care-cases", farmId)
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isForbidden());

        // supervisor creates on own farm
        String res = mvc.perform(post("/api/v1/farms/{farmId}/health/care-cases", farmId)
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String caseId = json.readTree(res).get("id").asText();

        // field_operator cannot append event
        mvc.perform(post("/api/v1/farms/{farmId}/health/care-cases/{caseId}/events", farmId, caseId)
                        .with(jwt().jwt(j -> j.subject(operator.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "cleared"}
                                """))
                .andExpect(status().isForbidden());

        // cross-farm stranger cannot read or create
        mvc.perform(get("/api/v1/farms/{farmId}/health/care-cases", farmId)
                        .with(jwt().jwt(j -> j.subject(stranger.toString()))))
                .andExpect(status().isForbidden());

        // supervisor cannot link another farm's animal
        String crossAnimalBody = """
                {
                  "animalId": "%s",
                  "conditionName": "PMK",
                  "severity": "critical",
                  "careInstructions": "Should fail"
                }
                """.formatted(otherAnimalId);
        mvc.perform(post("/api/v1/farms/{farmId}/health/care-cases", farmId)
                        .with(jwt().jwt(j -> j.subject(supervisor.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(crossAnimalBody))
                .andExpect(status().isForbidden());
    }

    @Test
    void vetOpensACaseButCannotRaiseItsWorkOrder() throws Exception {
        String body = """
                {
                  "animalId": "%s",
                  "conditionName": "Mastitis",
                  "severity": "moderate",
                  "careInstructions": "Check the udder daily.",
                  "createWorkOrder": %s
                }
                """;
        mvc.perform(post("/api/v1/farms/{farmId}/health/care-cases", farmId)
                        .with(jwt().jwt(j -> j.subject(vet.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(animalId, true)))
                .andExpect(status().isForbidden());

        String created = mvc.perform(post("/api/v1/farms/{farmId}/health/care-cases", farmId)
                        .with(jwt().jwt(j -> j.subject(vet.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(animalId, false)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        mvc.perform(post("/api/v1/farms/{farmId}/health/care-cases/{caseId}/events", farmId,
                        com.jayway.jsonpath.JsonPath.<String>read(created, "$.id"))
                        .with(jwt().jwt(j -> j.subject(vet.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"active\", \"createWorkOrder\": true}"))
                .andExpect(status().isForbidden());
    }
}
