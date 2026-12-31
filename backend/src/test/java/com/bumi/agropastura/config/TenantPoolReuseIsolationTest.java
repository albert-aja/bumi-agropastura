package com.bumi.agropastura.config;

import com.bumi.agropastura.security.TenantContext;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies batched set_config('request.jwt.claim.sub', ...), set_config('role', ...) on a
 * single physical pooled connection (maximumPoolSize=1): Org A -> Org B -> background worker
 * must never leak stale JWT claims or role state across borrows.
 */
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class TenantPoolReuseIsolationTest {

    @Test
    void singlePooledConnection_switchesAndResetsClaimsAndRoleCleanly() throws Exception {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(System.getenv("BUMI_IT_DB_URL"));
        cfg.setUsername(System.getenv("BUMI_IT_DB_USER"));
        cfg.setPassword(System.getenv("BUMI_IT_DB_PASSWORD"));
        cfg.setMaximumPoolSize(1);
        cfg.setMinimumIdle(1);
        cfg.setConnectionInitSql("set statement_timeout = '15000ms'");

        try (HikariDataSource raw = new HikariDataSource(cfg)) {
            var ds = new TenantAwareDataSourceConfig.TenantContextDataSource(raw, "bumi_api");
            UUID userA = UUID.randomUUID();
            UUID userB = UUID.randomUUID();

            // 1. User A borrow
            TenantContext.setUserId(userA);
            try (Connection c = ds.getConnection(); Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("select current_setting('request.jwt.claim.sub', true), current_user")) {
                assertTrue(rs.next());
                assertEquals(userA.toString(), rs.getString(1));
                assertEquals("bumi_api", rs.getString(2));
            } finally {
                TenantContext.clear();
            }

            // 2. User B borrow on the same physical connection
            TenantContext.setUserId(userB);
            try (Connection c = ds.getConnection(); Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("select current_setting('request.jwt.claim.sub', true), current_user")) {
                assertTrue(rs.next());
                assertEquals(userB.toString(), rs.getString(1));
                assertEquals("bumi_api", rs.getString(2));
            } finally {
                TenantContext.clear();
            }

            // 3. Background worker borrow (no TenantContext) must see blank claim & privileged role (not stale user B)
            try (Connection c = ds.getConnection(); Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("select coalesce(current_setting('request.jwt.claim.sub', true), ''), current_user")) {
                assertTrue(rs.next());
                assertEquals("", rs.getString(1));
                assertEquals("postgres", rs.getString(2));
            }
        }
    }
}
