package com.bumi.agropastura;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/** Farm member list and the display names taken from the sign-in token. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class MemberApiTest {

    static final String MEMBERS = "/api/v1/farms/c0000000-0000-0000-0000-000000000001/members";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    ResultActions members() throws Exception {
        return mvc.perform(get(MEMBERS).with(jwt().jwt(j -> j.subject(OPERATOR))));
    }

    void bootstrap(Consumer<Jwt.Builder> claims) throws Exception {
        mvc.perform(get("/api/v1/me/bootstrap").with(jwt().jwt(j -> claims.accept(j.subject(OPERATOR)))))
                .andExpect(status().isOk());
    }

    void expectOperatorName(String name) throws Exception {
        members().andExpect(jsonPath("$[?(@.userId=='" + OPERATOR + "')].displayName").value(name));
    }

    @Test
    void members_listFarmAndOrgManagers() throws Exception {
        members().andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[?(@.displayName=='Demo Owner')].role").value("owner"))
                .andExpect(jsonPath("$[?(@.displayName=='Demo Manager')].role").value("manager"))
                .andExpect(jsonPath("$[?(@.displayName=='Demo Supervisor')].role").value("supervisor"))
                .andExpect(jsonPath("$[?(@.displayName=='Demo Operator')].role").value("field_operator"));
    }

    @Test
    void members_areFarmScoped() throws Exception {
        mvc.perform(get(MEMBERS).with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString()))))
                .andExpect(status().isForbidden());
    }

    @Test
    void membersRequireFieldOpsScope() throws Exception {
        jdbc.update("update farm_memberships set scopes = array['crop'] where farm_id = ?::uuid"
                + " and user_id = ?::uuid", "c0000000-0000-0000-0000-000000000001", OPERATOR);
        members().andExpect(status().isForbidden());
    }

    @Test
    void bootstrap_givesAFirstNameAndNeverOverwritesIt() throws Exception {
        forgetOperatorName();
        bootstrap(j -> j.claim("user_metadata", Map.of("full_name", "  Siti  ")));
        expectOperatorName("Siti");
        bootstrap(j -> j.claim("email", "budi@example.com"));
        expectOperatorName("Siti");
    }

    @Test
    void bootstrap_takesTheEmailNameWhenTheTokenHasNoName() throws Exception {
        forgetOperatorName();
        bootstrap(j -> j.claim("user_metadata", Map.of("full_name", " ")).claim("email", "budi@example.com"));
        expectOperatorName("budi");
    }

    @Test
    void bootstrap_cutsAVeryLongName() throws Exception {
        forgetOperatorName();
        bootstrap(j -> j.claim("user_metadata", Map.of("name", "x".repeat(140))));
        expectOperatorName("x".repeat(100));
    }

    /** The dev seed already names the operator, and a stored name is kept. */
    private void forgetOperatorName() {
        jdbc.update("delete from user_profiles where user_id = ?::uuid", OPERATOR);
    }

    static final String OWNER = "b0000000-0000-0000-0000-000000000001";
    static final String MANAGER = "b0000000-0000-0000-0000-000000000002";

    ResultActions putScopes(String caller, String target, String json) throws Exception {
        return mvc.perform(put(MEMBERS + "/" + target + "/scopes").with(jwt().jwt(j -> j.subject(caller)))
                .contentType("application/json").content(json));
    }

    @Test
    void members_showScopes() throws Exception {
        members().andExpect(jsonPath("$[?(@.displayName=='Demo Owner')].scopes[0]").value("all"));
    }

    @Test
    void ownerSetsScopes_andScopeTakesEffect() throws Exception {
        putScopes(OWNER, OPERATOR, "{\"scopes\":[\"crop\"]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.scopes[0]").value("crop"));
        members().andExpect(status().isForbidden());
        putScopes(OWNER, OPERATOR, "{\"scopes\":[\"field_ops\",\"water\"]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.scopes.length()").value(2));
        members().andExpect(status().isOk());
    }

    @Test
    void managerCannotSetScopes() throws Exception {
        putScopes(MANAGER, OPERATOR, "{\"scopes\":[\"crop\"]}").andExpect(status().isForbidden());
    }

    @Test
    void badScopesAreRejected() throws Exception {
        putScopes(OWNER, OPERATOR, "{\"scopes\":[]}").andExpect(status().isBadRequest());
        putScopes(OWNER, OPERATOR, "{\"scopes\":[\"nope\"]}").andExpect(status().isBadRequest());
        putScopes(OWNER, UUID.randomUUID().toString(), "{\"scopes\":[\"crop\"]}").andExpect(status().isNotFound());
    }
}
