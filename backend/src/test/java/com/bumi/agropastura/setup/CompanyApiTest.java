package com.bumi.agropastura.setup;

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

import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class CompanyApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    final UUID userA = UUID.randomUUID();
    final UUID userB = UUID.randomUUID();

    @BeforeEach
    void users() {
        jdbc.update("insert into auth.users(id) values (?)", userA);
        jdbc.update("insert into auth.users(id) values (?)", userB);
    }

    private String code(OffsetDateTime expiresAt) {
        String plain = SetupCodes.generate();
        jdbc.update("insert into setup_codes (code_hash, note, expires_at) values (?, 'test', ?)",
                SetupCodes.hash(plain), expiresAt);
        return plain;
    }

    @Test
    void redeem_makesOwnerAndModules() throws Exception {
        String plain = code(OffsetDateTime.now(ZoneOffset.UTC).plusDays(14));
        MvcResult res = mvc.perform(post("/api/v1/setup-codes/redeem")
                        .with(jwt().jwt(j -> j.subject(userA.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + plain + "\",\"companyName\":\"PT Baru\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists())
                .andReturn();

        UUID orgId = UUID.fromString(json.readTree(res.getResponse().getContentAsString()).get("id").asText());
        assertEquals("owner", jdbc.queryForObject(
                "select role from organization_memberships where organization_id = ? and user_id = ?",
                String.class, orgId, userA));
        assertEquals(10, jdbc.queryForObject(
                "select count(*) from org_module_configs where organization_id = ?",
                Integer.class, orgId));
        assertEquals(1, jdbc.queryForObject(
                "select module_version from calc_config_versions"
                        + " where module = 'water_balance' and organization_id = ? and effective_from = date '2027-01-01'",
                Integer.class, orgId));
    }

    @Test
    void redeem_againBySameUser_returnsSameCompany() throws Exception {
        String plain = code(OffsetDateTime.now(ZoneOffset.UTC).plusDays(14));
        String body = "{\"code\":\"" + plain.toLowerCase().replace("-", " ") + "\",\"companyName\":\"PT Baru\"}";

        String first = mvc.perform(post("/api/v1/setup-codes/redeem")
                        .with(jwt().jwt(j -> j.subject(userA.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String second = mvc.perform(post("/api/v1/setup-codes/redeem")
                        .with(jwt().jwt(j -> j.subject(userA.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertEquals(json.readTree(first).get("id").asText(), json.readTree(second).get("id").asText());
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from organizations where name = 'PT Baru'", Integer.class));
    }

    @Test
    void redeem_usedByOther_expired_unknown() throws Exception {
        int before = jdbc.queryForObject("select count(*) from organizations", Integer.class);

        // Used by another user
        String used = code(OffsetDateTime.now(ZoneOffset.UTC).plusDays(14));
        mvc.perform(post("/api/v1/setup-codes/redeem")
                        .with(jwt().jwt(j -> j.subject(userA.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + used + "\",\"companyName\":\"PT First\"}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/setup-codes/redeem")
                        .with(jwt().jwt(j -> j.subject(userB.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + used + "\",\"companyName\":\"PT Second\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("SETUP_CODE_INVALID"));

        // Expired
        String expired = code(OffsetDateTime.now(ZoneOffset.UTC).minusHours(1));
        mvc.perform(post("/api/v1/setup-codes/redeem")
                        .with(jwt().jwt(j -> j.subject(userB.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + expired + "\",\"companyName\":\"PT Expired\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("SETUP_CODE_INVALID"));

        // Unknown
        mvc.perform(post("/api/v1/setup-codes/redeem")
                        .with(jwt().jwt(j -> j.subject(userB.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"AAAA-BBBB-CCCC\",\"companyName\":\"PT Unknown\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("SETUP_CODE_INVALID"));

        assertEquals(before + 1, jdbc.queryForObject("select count(*) from organizations", Integer.class));
    }

    @Test
    void redeem_needsSignIn() throws Exception {
        mvc.perform(post("/api/v1/setup-codes/redeem")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"AAAA-BBBB-CCCC\",\"companyName\":\"PT NoAuth\"}"))
                .andExpect(status().isUnauthorized());
    }
}
