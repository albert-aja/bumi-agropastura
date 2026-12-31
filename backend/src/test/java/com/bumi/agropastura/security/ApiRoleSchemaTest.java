package com.bumi.agropastura.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies 082_api_role.sql (bumi_api role + apply_api_policies()).
 * Needs BUMI_IT_DB_URL and BUMI_IT_SEEDED=1 on a Postgres DB with all migrations applied.
 */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@EnabledIfEnvironmentVariable(named = "BUMI_IT_SEEDED", matches = "1")
@Transactional
class ApiRoleSchemaTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;

    @Test
    void directUser_cannotWriteAnyTable() {
        List<String> tables = jdbc.queryForList(
                "select tablename from pg_tables where schemaname = 'public' order by tablename",
                String.class);
        assertFalse(tables.isEmpty());
        for (String table : tables) {
            Boolean ins = jdbc.queryForObject(
                    "select has_table_privilege('authenticated', 'public.' || ?, 'INSERT')", Boolean.class, table);
            Boolean upd = jdbc.queryForObject(
                    "select has_table_privilege('authenticated', 'public.' || ?, 'UPDATE')", Boolean.class, table);
            Boolean del = jdbc.queryForObject(
                    "select has_table_privilege('authenticated', 'public.' || ?, 'DELETE')", Boolean.class, table);
            assertFalse(Boolean.TRUE.equals(ins), "authenticated must not INSERT into " + table);
            assertFalse(Boolean.TRUE.equals(upd), "authenticated must not UPDATE " + table);
            assertFalse(Boolean.TRUE.equals(del), "authenticated must not DELETE from " + table);
        }
    }

    @Test
    void everyRlsTable_hasPoliciesForApiRole() {
        List<String> missing = jdbc.queryForList("""
                select c.relname
                from pg_class c
                join pg_namespace n on n.oid = c.relnamespace
                where n.nspname = 'public'
                  and c.relkind in ('r', 'p')
                  and c.relrowsecurity = true
                  and (
                    not exists (select 1 from pg_policy p where p.polrelid = c.oid and p.polcmd in ('r', '*'))
                    or not exists (select 1 from pg_policy p where p.polrelid = c.oid and p.polcmd in ('a', '*'))
                    or not exists (select 1 from pg_policy p where p.polrelid = c.oid and p.polcmd in ('w', '*'))
                    or not exists (select 1 from pg_policy p where p.polrelid = c.oid and p.polcmd in ('d', '*'))
                  )
                order by c.relname
                """, String.class);
        assertTrue(missing.isEmpty(), "RLS tables missing CRUD policies: " + missing);
    }

    @Test
    void runningTwice_changesNothing() {
        List<String> before = jdbc.queryForList(
                "select tablename || ':' || policyname || ':' || cmd from pg_policies"
                        + " where schemaname = 'public' order by 1",
                String.class);
        jdbc.execute("call public.apply_api_policies()");
        List<String> after = jdbc.queryForList(
                "select tablename || ':' || policyname || ':' || cmd from pg_policies"
                        + " where schemaname = 'public' order by 1",
                String.class);
        assertEquals(before, after);
    }

    @Test
    void post082Tables_areGrantedToApiRole() {
        for (String table : List.of("org_member_invites", "org_settings", "shift_handovers")) {
            for (String privilege : List.of("SELECT", "INSERT", "UPDATE")) {
                assertEquals(Boolean.TRUE, jdbc.queryForObject(
                        "select has_table_privilege('bumi_api', 'public.' || ?, ?)", Boolean.class, table, privilege),
                        "bumi_api needs " + privilege + " on " + table);
            }
        }
    }

    @Test
    void post082Tables_keepRoleRulesUnderApiRole() {
        actAs(OPERATOR);
        assertEquals(1, jdbc.update("insert into shift_handovers (farm_id, shift_label, note, recorded_by)"
                + " values (?::uuid, 'morning', 'rls check', ?::uuid)", FARM, OPERATOR));
        // org_settings is written by managers and owners, invites by owners only.
        assertDenied("insert into org_settings (organization_id) values ('" + ORG + "')");

        actAs(MANAGER);
        assertEquals(1, jdbc.update("insert into org_settings (organization_id) values (?::uuid)"
                + " on conflict (organization_id) do update set updated_at = now()", ORG));
        assertDenied("insert into org_member_invites (organization_id, email, org_role, invited_by)"
                + " values ('" + ORG + "', 'x@example.com', 'manager', '" + MANAGER + "')");
    }

    /** Migration 118 once replaced these owner-only policies with ones open to every org member. */
    @Test
    void orgMemberInvites_areWrittenByOwnersOnly() {
        actAs(OWNER);
        assertEquals(1, jdbc.update("insert into org_member_invites (organization_id, email, org_role, invited_by)"
                + " values (?::uuid, 'rls@example.com', 'manager', ?::uuid)", ORG, OWNER));
        assertEquals(1, jdbc.update("update org_member_invites set org_role = 'supervisor'"
                + " where email = 'rls@example.com'"));

        // No WHERE clause: a filtered update would also need the owner-only read policy and hide the hole.
        for (String member : List.of(MANAGER, SUPERVISOR, OPERATOR)) {
            actAs(member);
            assertDenied("insert into org_member_invites (organization_id, email, org_role, invited_by)"
                    + " values ('" + ORG + "', 'y@example.com', 'owner', '" + member + "')");
            assertDenied("insert into org_member_invites (organization_id, email, org_role, farm_id, farm_role,"
                    + " invited_by) values ('" + ORG + "', 'z@example.com', 'owner', '" + FARM + "', 'manager', '"
                    + member + "')");
            assertEquals(0, jdbc.update("update org_member_invites set org_role = 'owner'"), member);
            assertEquals(0, jdbc.update("delete from org_member_invites"), member);
        }

        actAs(OWNER);
        assertEquals(0, jdbc.update("delete from org_member_invites"), "invites are revoked, never deleted");
    }

    private static final String ORG = "a0000000-0000-0000-0000-000000000001";
    private static final String FARM = "c0000000-0000-0000-0000-000000000001";
    private static final String OWNER = "b0000000-0000-0000-0000-000000000001";
    private static final String MANAGER = "b0000000-0000-0000-0000-000000000002";
    private static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    private static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";

    private void actAs(String userId) {
        jdbc.queryForObject("select set_config('request.jwt.claim.sub', ?, true)", String.class, userId);
        jdbc.execute("set local role bumi_api");
    }

    /** Runs a statement the policies must reject, without aborting the test transaction. */
    private void assertDenied(String sql) {
        jdbc.execute("savepoint denied");
        assertThrows(DataAccessException.class, () -> jdbc.update(sql));
        jdbc.execute("rollback to savepoint denied");
    }
}
