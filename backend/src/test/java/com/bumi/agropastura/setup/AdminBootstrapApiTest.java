package com.bumi.agropastura.setup;

import com.bumi.agropastura.security.SecurityProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.security.bootstrap-key=bootstrap-test-key-987654",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class AdminBootstrapApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired AdminBootstrapService bootstrapService;

    @Test
    void unsetBootstrapKey_failsClosedWith503() {
        AdminBootstrapController disabled = new AdminBootstrapController(
                bootstrapService,
                new SecurityProperties(null, "jwt", List.of(), null, null, null, ""));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> disabled.createSetupCode("any-key", null));
        assertEquals(503, ex.getStatusCode().value());
    }

    @Test
    void missingOrWrongBootstrapKey_returns403() throws Exception {
        mvc.perform(post("/api/v1/admin/bootstrap/setup-codes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"no header\"}"))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/v1/admin/bootstrap/setup-codes")
                        .header(AdminBootstrapController.BOOTSTRAP_HEADER, "wrong-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"wrong\"}"))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/v1/admin/bootstrap/organizations")
                        .header(AdminBootstrapController.BOOTSTRAP_HEADER, "wrong-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"companyName\":\"PT Test\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void validBootstrapKey_mintsSetupCode_redeemableViaSetupController() throws Exception {
        String mintedJson = mvc.perform(post("/api/v1/admin/bootstrap/setup-codes")
                        .header(AdminBootstrapController.BOOTSTRAP_HEADER, "bootstrap-test-key-987654")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Pilot Estate\",\"expiresInHours\":24}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.setupCodeId").exists())
                .andExpect(jsonPath("$.code").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        JsonNode minted = json.readTree(mintedJson);
        String code = minted.get("code").asText();

        UUID userId = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?)", userId);

        String redeemBody = "{\"code\":\"" + code + "\",\"companyName\":\"PT Bootstrap Agro\"}";
        String redeemed = mvc.perform(post("/api/v1/setup-codes/redeem")
                        .with(jwt().jwt(j -> j.subject(userId.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(redeemBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists())
                .andReturn().getResponse().getContentAsString();

        UUID orgId = UUID.fromString(json.readTree(redeemed).get("id").asText());
        assertEquals("PT Bootstrap Agro",
                jdbc.queryForObject("select name from organizations where id = ?", String.class, orgId));
        assertEquals("owner", jdbc.queryForObject(
                "select role from organization_memberships where organization_id = ? and user_id = ?",
                String.class, orgId, userId));
    }

    @Test
    void validBootstrapKey_withOwnerUserId_createsOrganizationDirectly() throws Exception {
        UUID ownerId = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?)", ownerId);

        String body = "{\"companyName\":\"PT Direct Org\",\"ownerUserId\":\"" + ownerId + "\"}";
        String res = mvc.perform(post("/api/v1/admin/bootstrap/organizations")
                        .header(AdminBootstrapController.BOOTSTRAP_HEADER, "bootstrap-test-key-987654")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.organizationId").exists())
                .andReturn().getResponse().getContentAsString();

        UUID orgId = UUID.fromString(json.readTree(res).get("organizationId").asText());
        assertEquals("owner", jdbc.queryForObject(
                "select role from organization_memberships where organization_id = ? and user_id = ?",
                String.class, orgId, ownerId));

        mvc.perform(get("/api/v1/organizations/" + orgId + "/modules")
                        .with(jwt().jwt(j -> j.subject(ownerId.toString()))))
                .andExpect(status().isOk());
    }
}
