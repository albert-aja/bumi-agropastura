package com.bumi.agropastura.palm;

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

import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class PalmHarvestApiTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BLOCK = "d0000000-0000-0000-0000-000000000001";
    static final String OTHER_FARM_BLOCK = "d0000000-0000-0000-0000-000000000003";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final String BASE = "/api/v1/farms/" + FARM + "/palm-harvest";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void enableModule() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key = 'crop_plantation'", ORG);
    }

    @Test
    void blockProfile_requiresSupervisorAndSameFarm() throws Exception {
        mvc.perform(post(BASE + "/blocks/" + BLOCK + "/profile")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plantingYear\":2016,\"targetRotationDays\":10}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plantingYear").value(2016))
                .andExpect(jsonPath("$.targetRotationDays").value(10));

        mvc.perform(post(BASE + "/blocks/" + BLOCK + "/profile")
                        .with(jwt().jwt(j -> j.subject(OPERATOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plantingYear\":2017,\"targetRotationDays\":7}"))
                .andExpect(status().isForbidden());

        mvc.perform(post(BASE + "/blocks/" + OTHER_FARM_BLOCK + "/profile")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plantingYear\":2017,\"targetRotationDays\":7}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void palmHarvestReadsRequireCropScope() throws Exception {
        jdbc.update("update farm_memberships set scopes = array['livestock'] where farm_id = ?::uuid"
                + " and user_id = ?::uuid", FARM, OPERATOR);
        mvc.perform(get(BASE + "/blocks").with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isForbidden());

        jdbc.update("update farm_memberships set scopes = array['crop'] where farm_id = ?::uuid"
                + " and user_id = ?::uuid", FARM, OPERATOR);
        mvc.perform(get(BASE + "/blocks").with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isOk());
    }

    @Test
    void recordAndSummary_areIdempotentAndPreserveNullVsZero() throws Exception {
        String id1 = UUID.randomUUID().toString();
        String key = "palm-" + id1;
        String payload = "{\"id\":\"" + id1 + "\",\"blockId\":\"" + BLOCK + "\","
                + "\"harvestDate\":\"2026-04-01\",\"bunchCount\":50,"
                + "\"totalWeightKg\":1000,\"unharvestedBunches\":2,\"uncollectedBunches\":0,"
                + "\"observedAt\":\"2026-04-01T08:00:00Z\"}";

        mvc.perform(post(BASE + "/entries")
                        .with(jwt().jwt(j -> j.subject(OPERATOR)))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(id1));

        mvc.perform(post(BASE + "/entries")
                        .with(jwt().jwt(j -> j.subject(OPERATOR)))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(id1));

        String id2 = UUID.randomUUID().toString();
        mvc.perform(post(BASE + "/entries")
                        .with(jwt().jwt(j -> j.subject(OPERATOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + id2 + "\",\"blockId\":\"" + BLOCK + "\","
                                + "\"harvestDate\":\"2026-04-11\",\"bunchCount\":0,"
                                + "\"observedAt\":\"2026-04-11T08:00:00Z\"}"))
                .andExpect(status().isCreated());

        mvc.perform(get(BASE + "/summary?from=2026-04-01&to=2026-04-15")
                        .with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalBunches").value(50))
                .andExpect(jsonPath("$.weighedBunches").value(50))
                .andExpect(jsonPath("$.avgBunchWeightKg").value(20.0))
                .andExpect(jsonPath("$.totalBunchLosses").value(2))
                .andExpect(jsonPath("$.looseFruitLossKg").doesNotExist());
    }

    @Test
    void onlySupervisorCorrectsPalm() throws Exception {
        String id1 = UUID.randomUUID().toString();
        mvc.perform(post(BASE + "/entries")
                        .with(jwt().jwt(j -> j.subject(OPERATOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + id1 + "\",\"blockId\":\"" + BLOCK + "\","
                                + "\"harvestDate\":\"2026-04-05\",\"bunchCount\":100,"
                                + "\"observedAt\":\"2026-04-05T08:00:00Z\"}"))
                .andExpect(status().isCreated());

        // OPERATOR cannot correct
        String id2 = UUID.randomUUID().toString();
        String fix = "{\"id\":\"" + id2 + "\",\"blockId\":\"" + BLOCK + "\","
                + "\"harvestDate\":\"2026-04-05\",\"bunchCount\":95,"
                + "\"observedAt\":\"2026-04-05T08:00:00Z\",\"correctsId\":\"" + id1 + "\"}";
        mvc.perform(post(BASE + "/entries")
                        .with(jwt().jwt(j -> j.subject(OPERATOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(fix))
                .andExpect(status().isForbidden());

        // voided without correctsId -> 400
        mvc.perform(post(BASE + "/entries")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + UUID.randomUUID() + "\",\"blockId\":\"" + BLOCK + "\","
                                + "\"harvestDate\":\"2026-04-05\",\"bunchCount\":100,"
                                + "\"observedAt\":\"2026-04-05T08:00:00Z\",\"voided\":true}"))
                .andExpect(status().isBadRequest());

        // SUPERVISOR correction -> 201
        mvc.perform(post(BASE + "/entries")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(fix))
                .andExpect(status().isCreated());

        // second correction of same row -> 409
        mvc.perform(post(BASE + "/entries")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + UUID.randomUUID() + "\",\"blockId\":\"" + BLOCK + "\","
                                + "\"harvestDate\":\"2026-04-05\",\"bunchCount\":90,"
                                + "\"observedAt\":\"2026-04-05T08:00:00Z\",\"correctsId\":\"" + id1 + "\"}"))
                .andExpect(status().isConflict());

        // summary and list use corrected count only
        mvc.perform(get(BASE + "/summary?from=2026-04-05&to=2026-04-05")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalBunches").value(95))
                .andExpect(jsonPath("$.entryCount").value(1));

        mvc.perform(get(BASE + "/entries?from=2026-04-05&to=2026-04-05")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(id2))
                .andExpect(jsonPath("$[0].bunchCount").value(95));
    }
}
