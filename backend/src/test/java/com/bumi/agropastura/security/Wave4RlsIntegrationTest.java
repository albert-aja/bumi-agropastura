package com.bumi.agropastura.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies migration 121 (D9 security_invoker view and 082 blanket-policy cleanup)
 * directly under PostgreSQL role {@code bumi_api} with JWT claims switched between Org A and Org B.
 */
@SpringBootTest
@TestPropertySource(properties = {
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false",
        "bumi.security.jwt-secret=test-secret-key-at-least-32-bytes-long"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class Wave4RlsIntegrationTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void currentBlockPalmCounts_andUserTables_areStrictlyTenantIsolatedUnderBumiApi() {
        UUID orgA = UUID.randomUUID();
        UUID orgB = UUID.randomUUID();
        UUID farmA = UUID.randomUUID();
        UUID blockA = UUID.randomUUID();
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();

        // Seed minimal Org A / Org B fixtures as table owner
        jdbc.update("insert into auth.users (id) values (?), (?)", userA, userB);
        jdbc.update("insert into organizations (id, name) values (?, 'Org A'), (?, 'Org B')",
                orgA, orgB);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner'), (?, ?, 'owner')",
                orgA, userA, orgB, userB);
        jdbc.update("insert into farms (id, organization_id, code, name, timezone) values (?, ?, ?, 'Farm A', 'Asia/Jakarta')",
                farmA, orgA, "FA-" + farmA.toString().substring(0, 6));
        jdbc.update("insert into blocks (id, farm_id, code, name, area_m2) values (?, ?, 'B1', 'Block 1', 10000.0)",
                blockA, farmA);
        jdbc.update("insert into user_profiles (user_id, display_name) values (?, 'User A'), (?, 'User B')",
                userA, userB);
        jdbc.update("insert into push_tokens (token, user_id, platform, locale) values (?, ?, 'android', 'id')",
                "tok-" + userA, userA);

        try {
            // Switch role inside a single transaction to verify RLS enforcement as bumi_api
            jdbc.execute((java.sql.Connection con) -> {
                con.setAutoCommit(false);
                try (var st = con.createStatement()) {
                    st.execute("set local role bumi_api");
                    st.execute("select set_config('request.jwt.claim.sub', '" + userB + "', true)");
                    st.execute("select set_config('request.jwt.claim.role', 'authenticated', true)");

                    // D9: Org B must see 0 rows for Org A's block via current_block_palm_counts
                    try (var rs = st.executeQuery("select count(*) from current_block_palm_counts where block_id = '" + blockA + "'")) {
                        rs.next();
                        assertEquals(0, rs.getInt(1), "Org B must not read Org A block through current_block_palm_counts");
                    }
                    // 082 cleanup: Org B must see 0 push_tokens and 0 user_profiles belonging to Org A
                    try (var rs = st.executeQuery("select count(*) from push_tokens where user_id = '" + userA + "'")) {
                        rs.next();
                        assertEquals(0, rs.getInt(1), "Org B must not read Org A push_tokens");
                    }
                    try (var rs = st.executeQuery("select count(*) from user_profiles where user_id = '" + userA + "'")) {
                        rs.next();
                        assertEquals(0, rs.getInt(1), "Org B must not read Org A user_profiles");
                    }

                    // Switch to Org A: must see its own block, push_token, and profile
                    st.execute("select set_config('request.jwt.claim.sub', '" + userA + "', true)");
                    try (var rs = st.executeQuery("select count(*) from current_block_palm_counts where block_id = '" + blockA + "'")) {
                        rs.next();
                        assertEquals(1, rs.getInt(1), "Org A must read its own block through current_block_palm_counts");
                    }
                    try (var rs = st.executeQuery("select count(*) from push_tokens where user_id = '" + userA + "'")) {
                        rs.next();
                        assertEquals(1, rs.getInt(1), "User A must read its own push_token");
                    }
                    try (var rs = st.executeQuery("select count(*) from user_profiles where user_id = '" + userA + "'")) {
                        rs.next();
                        assertEquals(1, rs.getInt(1), "User A must read its own user_profile");
                    }
                } finally {
                    con.rollback();
                    con.setAutoCommit(true);
                }
                return null;
            });
        } finally {
            jdbc.update("delete from push_tokens where user_id = ?", userA);
            jdbc.update("delete from user_profiles where user_id in (?, ?)", userA, userB);
            jdbc.update("delete from blocks where id = ?", blockA);
            jdbc.update("delete from spatial_layers where farm_id = ?", farmA);
            jdbc.update("delete from farms where id = ?", farmA);
            jdbc.update("delete from organization_memberships where organization_id in (?, ?)", orgA, orgB);
            jdbc.update("delete from organizations where id in (?, ?)", orgA, orgB);
            jdbc.update("delete from auth.users where id in (?, ?)", userA, userB);
        }
    }
}
