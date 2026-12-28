package com.bumi.agropastura.coldchain;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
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

/** Integration tests for Slice 4A (092_carcass_and_cold_lots.sql, no post_production/water_iot gate). */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class ColdChainApiTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BASE = "/api/v1/farms/" + FARM + "/cold-chain";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void worksWithoutPostProductionOrWaterIot_createsLot_movements_andCarcassRun() throws Exception {
        // Explicitly turn OFF post_production and water_iot to prove zero dependency.
        jdbc.update("update org_module_configs set enabled = false where organization_id = ?::uuid"
                + " and module_key in ('post_production', 'water_iot')", ORG);

        String profilesJson = mvc.perform(get(BASE + "/product-profiles")
                        .with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String beefVersionId = JsonPath.read(profilesJson, "$[?(@.code == 'BEEF_CARCASS')].versionId")
                .toString().replaceAll("[\\[\\]\"]", "");

        UUID lotId = UUID.randomUUID();
        mvc.perform(post(BASE + "/lots")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + lotId + "\",\"productProfileVersionId\":\"" + beefVersionId
                                + "\",\"slaughteredOrPackedOn\":\"" + LocalDate.now() + "\",\"liveWeightKg\":500}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(lotId.toString()));

        UUID movId = UUID.randomUUID();
        mvc.perform(post(BASE + "/lots/" + lotId + "/movements")
                        .with(jwt().jwt(j -> j.subject(OPERATOR)))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + movId + "\",\"movementType\":\"PROCESS_OUT\",\"movedAt\":\""
                                + OffsetDateTime.now() + "\",\"quantityKg\":260,"
                                + "\"cutBreakdown\":{\"hcw_kg\":268,\"ccw_kg\":260,\"saleable_kg\":180,\"bone_kg\":52,\"trim_kg\":28}}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.cutBreakdown.ccw_kg").value(260));

        mvc.perform(get(BASE + "/lots/" + lotId + "/carcass")
                        .with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shrunkLwKg").value(480.0))
                .andExpect(jsonPath("$.actualCcwKg").value(260.0))
                .andExpect(jsonPath("$.costPerKgHcw").doesNotExist());

        mvc.perform(post(BASE + "/lots/" + lotId + "/carcass/run")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("completed"));
    }
}
