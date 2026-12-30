package com.bumi.agropastura.fielddrills;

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

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Opt-in Field Drill badge sharing API tests. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false",
        "bumi.attachments.dir=target/test-attachments"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class FieldDrillApiTest {

    static final String ALPHA_ID = "c0000000-0000-0000-0000-000000000001";
    static final String ALPHA = "/api/v1/farms/" + ALPHA_ID + "/field-drills";
    static final String BRAVO = "/api/v1/farms/c0000000-0000-0000-0000-000000000002/field-drills";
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

    ResultActions postJson(String user, String url, String body) throws Exception {
        return mvc.perform(post(url).with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    void resetOperator() {
        jdbc.update("delete from field_drill_shares where farm_id = ?::uuid and user_id = ?::uuid",
                ALPHA_ID, OPERATOR);
    }

    @Test
    void sharing_isOffByDefault() throws Exception {
        resetOperator();
        mvc.perform(get(ALPHA + "/mine").with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sharing").value(false))
                .andExpect(jsonPath("$.badges", hasSize(0)));
    }

    @Test
    void badges_withoutSharing_storeNothing() throws Exception {
        resetOperator();
        postJson(OPERATOR, ALPHA + "/badges",
                "{\"badges\":[{\"drillId\":\"safe_spraying\",\"lastPractisedAt\":\"2026-04-01T08:00:00Z\"}]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sharing").value(false))
                .andExpect(jsonPath("$.badges", hasSize(0)));

        mvc.perform(get(ALPHA + "/mine").with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sharing").value(false))
                .andExpect(jsonPath("$.badges", hasSize(0)));
    }

    @Test
    void badges_merge_andKeepLatestDate() throws Exception {
        resetOperator();
        postJson(OPERATOR, ALPHA + "/sharing", "{\"enabled\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sharing").value(true));

        postJson(OPERATOR, ALPHA + "/badges",
                "{\"badges\":[{\"drillId\":\"safe_spraying\",\"lastPractisedAt\":\"2026-04-02T10:00:00Z\"}]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.badges", hasSize(1)));

        postJson(OPERATOR, ALPHA + "/badges",
                "{\"badges\":["
                        + "{\"drillId\":\"safe_spraying\",\"lastPractisedAt\":\"2026-04-01T08:00:00Z\"},"
                        + "{\"drillId\":\"paddy_drying\",\"lastPractisedAt\":\"2026-04-03T09:00:00Z\"}"
                        + "]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.badges", hasSize(2)))
                .andExpect(jsonPath("$.badges[?(@.drillId=='safe_spraying')].lastPractisedAt")
                        .value(contains("2026-04-02T10:00:00Z")))
                .andExpect(jsonPath("$.badges[?(@.drillId=='paddy_drying')].lastPractisedAt")
                        .value(contains("2026-04-03T09:00:00Z")));
    }

    @Test
    void turningOff_deletesBadges() throws Exception {
        resetOperator();
        postJson(OPERATOR, ALPHA + "/sharing", "{\"enabled\":true}")
                .andExpect(status().isOk());
        postJson(OPERATOR, ALPHA + "/badges",
                "{\"badges\":[{\"drillId\":\"safe_spraying\",\"lastPractisedAt\":\"2026-04-02T10:00:00Z\"}]}")
                .andExpect(status().isOk());

        postJson(OPERATOR, ALPHA + "/sharing", "{\"enabled\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sharing").value(false))
                .andExpect(jsonPath("$.badges", hasSize(0)));

        postJson(OPERATOR, ALPHA + "/sharing", "{\"enabled\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sharing").value(true))
                .andExpect(jsonPath("$.badges", hasSize(0)));
    }

    @Test
    void readiness_supervisorOnly_andFarmIsolated() throws Exception {
        resetOperator();
        mvc.perform(get(ALPHA + "/readiness").with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isForbidden());

        mvc.perform(get(BRAVO + "/readiness").with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isForbidden());

        mvc.perform(get(ALPHA + "/readiness").with(jwt().jwt(j -> j.subject(SUPERVISOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.userId=='" + OPERATOR + "')].sharing").value(contains(false)));
    }

    @Test
    void badges_refusesBadIdAndFutureDate() throws Exception {
        resetOperator();
        postJson(OPERATOR, ALPHA + "/sharing", "{\"enabled\":true}")
                .andExpect(status().isOk());

        postJson(OPERATOR, ALPHA + "/badges",
                "{\"badges\":[{\"drillId\":\"Bad Id\",\"lastPractisedAt\":\"2026-04-01T08:00:00Z\"}]}")
                .andExpect(status().isBadRequest());

        String tomorrow = OffsetDateTime.now(ZoneOffset.UTC).plusDays(1).toString();
        postJson(OPERATOR, ALPHA + "/badges",
                "{\"badges\":[{\"drillId\":\"safe_spraying\",\"lastPractisedAt\":\"" + tomorrow + "\"}]}")
                .andExpect(status().isBadRequest());
    }
}
