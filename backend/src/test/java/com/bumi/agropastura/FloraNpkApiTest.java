package com.bumi.agropastura;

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
import java.time.ZoneId;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.jobs.enabled=false"})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_SEEDED", matches = "1")
@Transactional
class FloraNpkApiTest {

    static final String FARM = "/api/v1/farms/c0000000-0000-0000-0000-000000000001";
    static final String ZONE = FARM + "/zones/e0000000-0000-0000-0000-000000000003";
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

    private ResultActions send(String user, String url, String body, String key) throws Exception {
        var request = post(url).with(jwt().jwt(j -> j.subject(user))).contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) request.header("Idempotency-Key", key);
        return mvc.perform(request);
    }

    private ResultActions read(String user, String url) throws Exception {
        return mvc.perform(get(url).with(jwt().jwt(j -> j.subject(user))));
    }

    private static String application() {
        return "{\"appliedDate\":\"" + LocalDate.now(ZoneId.of("Asia/Jakarta")) + "\",\"productName\":\"NPK 15-15-15\","
                + "\"nKg\":4,\"pKg\":4,\"kKg\":4,\"pkBasis\":\"oxide\",\"source\":\"manual\",\"quality\":\"measured\"}";
    }

    @Test
    void applicationIsRecordedOnce_andOnlyASupervisorVoidsIt() throws Exception {
        String url = ZONE + "/nutrient-applications";
        String body = application();
        send(OPERATOR, url, body, "app-1").andExpect(status().isCreated())
                .andExpect(jsonPath("$.elementalNKgHa").value(50.0))
                .andExpect(jsonPath("$.elementalPKgHa").value(21.82));
        send(OPERATOR, url, body, "app-1").andExpect(status().isCreated());
        read(OPERATOR, url).andExpect(jsonPath("$.length()").value(1));

        String id = jdbc.queryForObject("select id::text from zone_nutrient_applications", String.class);
        send(OPERATOR, url + "/" + id + "/void", "{\"reason\":\"typo\"}", null).andExpect(status().isForbidden());
        send(SUPERVISOR, url + "/" + id + "/void", "{\"reason\":\"  \"}", null).andExpect(status().isBadRequest());
        send(SUPERVISOR, url + "/" + id + "/void", "{\"reason\":\"typo\"}", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.voided").value(true));
        read(OPERATOR, url).andExpect(jsonPath("$.length()").value(0));
        read(OPERATOR, url + "?includeVoided=true").andExpect(jsonPath("$.length()").value(1));
        read(OPERATOR, ZONE + "/nutrient-balance").andExpect(status().isOk());
    }

    @Test
    void scopeAndModuleGateEveryEndpoint() throws Exception {
        jdbc.update("update farm_memberships set scopes = array['livestock'] where user_id = ?::uuid", OPERATOR);
        read(OPERATOR, ZONE + "/nutrient-balance").andExpect(status().isForbidden());
        send(OPERATOR, ZONE + "/nutrient-applications", application(), null).andExpect(status().isForbidden());

        jdbc.update("update org_module_configs set enabled = false where module_key = 'crop_plantation'");
        read(SUPERVISOR, ZONE + "/nutrient-balance").andExpect(status().isForbidden());
        read(SUPERVISOR, ZONE + "/soil-tests").andExpect(status().isForbidden());
    }

    @Test
    void theDatabaseOnlyAllowsVoiding() throws Exception {
        send(OPERATOR, ZONE + "/nutrient-applications", application(), null).andExpect(status().isCreated());
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataAccessException.class,
                () -> jdbc.update("update zone_nutrient_applications set n_kg = 9"));
    }
}
