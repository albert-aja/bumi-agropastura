package com.bumi.agropastura.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * An invited person has no membership yet, so the claim on bootstrap cannot run under bumi_api.
 * Not transactional on purpose: the role is bound when a connection is taken, so a test-owned
 * transaction would keep the server's own role and prove nothing.
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.security.db-rls-role=bumi_api"})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class InviteClaimApiRoleTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private final UUID invitee = UUID.randomUUID();
    private UUID orgId;

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from organization_memberships where user_id = ?", invitee);
        jdbc.update("delete from org_member_invites where organization_id = ?", orgId);
    }

    @Test
    void bootstrap_claimsPendingInvite_underApiRole() throws Exception {
        String email = invitee + "@example.com";
        jdbc.update("insert into auth.users(id) values (?)", invitee);
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT Invite') returning id", UUID.class);
        jdbc.update("insert into org_member_invites (organization_id, email, org_role, invited_by)"
                + " values (?, ?, 'manager', ?)", orgId, email, UUID.randomUUID());

        mvc.perform(get("/api/v1/me/bootstrap")
                        .with(jwt().jwt(j -> j.subject(invitee.toString()).claim("email", email))))
                .andExpect(status().isOk());

        assertEquals("manager", jdbc.queryForObject(
                "select role from organization_memberships where organization_id = ? and user_id = ?",
                String.class, orgId, invitee));
        assertEquals("accepted", jdbc.queryForObject(
                "select status from org_member_invites where organization_id = ?", String.class, orgId));
    }
}
