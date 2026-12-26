package com.bumi.agropastura.platform;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** DB-gated schema test for 053_january_safety.sql. Expected failures come last in each test. */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class JanuarySafetySchemaTest {

    static final UUID DEMO_ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID ALPHA = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID OWNER = UUID.fromString("b0000000-0000-0000-0000-000000000001");
    static final UUID SUPERVISOR = UUID.fromString("b0000000-0000-0000-0000-000000000003");
    static final UUID OPERATOR = UUID.fromString("b0000000-0000-0000-0000-000000000004");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;

    private UUID newOrg(String name) {
        return jdbc.queryForObject("insert into organizations (name) values (?) returning id", UUID.class, name);
    }

    @Test
    void pin_copiesTheCompanysOwnVersion1() {
        UUID org = newOrg("Pin Own");
        jdbc.update("""
                insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
                values ('water_balance', 1, 1, date '2026-06-01', ?, '{"sensor_drift_mm":33}'::jsonb, 'confirmed')""", org);

        jdbc.execute("select pin_water_balance_v1('" + org + "')");

        Map<String, Object> row = jdbc.queryForMap("""
                select module_version, config->>'sensor_drift_mm' as drift
                  from calc_config_versions
                 where module = 'water_balance' and organization_id = ? and effective_from = date '2027-01-01'""", org);
        assertEquals(1, ((Number) row.get("module_version")).intValue());
        assertEquals("33", row.get("drift"));
    }

    @Test
    void pin_copiesTheGlobalVersion1_whenTheCompanyHasNone() {
        UUID org = newOrg("Pin Global");
        String globalCfg = jdbc.queryForObject("""
                select config::text from calc_config_versions
                 where module = 'water_balance' and module_version = 1 and organization_id is null
                 order by effective_from desc, version desc limit 1""", String.class);

        jdbc.execute("select pin_water_balance_v1('" + org + "')");

        Map<String, Object> row = jdbc.queryForMap("""
                select module_version, config::text as cfg
                  from calc_config_versions
                 where module = 'water_balance' and organization_id = ? and effective_from = date '2027-01-01'""", org);
        assertEquals(1, ((Number) row.get("module_version")).intValue());
        assertEquals(globalCfg, row.get("cfg"));
    }

    @Test
    void pin_twice_orWithAnOwnRowOnThatDate_changesNothing() {
        UUID org = newOrg("Pin Twice");
        jdbc.execute("select pin_water_balance_v1('" + org + "')");
        String firstCfg = jdbc.queryForObject("""
                select config::text from calc_config_versions
                 where module = 'water_balance' and organization_id = ? and effective_from = date '2027-01-01'""",
                String.class, org);
        jdbc.execute("select pin_water_balance_v1('" + org + "')");

        Integer count = jdbc.queryForObject("""
                select count(*) from calc_config_versions
                 where module = 'water_balance' and organization_id = ? and effective_from = date '2027-01-01'""",
                Integer.class, org);
        String secondCfg = jdbc.queryForObject("""
                select config::text from calc_config_versions
                 where module = 'water_balance' and organization_id = ? and effective_from = date '2027-01-01'""",
                String.class, org);
        assertEquals(1, count);
        assertEquals(firstCfg, secondCfg);

        UUID org2 = newOrg("Pin Existing");
        jdbc.update("""
                insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config, notes)
                values ('water_balance', 1, 2, date '2027-01-01', ?, '{"sensor_drift_mm":44}'::jsonb, 'confirmed')""", org2);
        jdbc.execute("select pin_water_balance_v1('" + org2 + "')");

        Integer count2 = jdbc.queryForObject("""
                select count(*) from calc_config_versions
                 where module = 'water_balance' and organization_id = ? and effective_from = date '2027-01-01'""",
                Integer.class, org2);
        String drift2 = jdbc.queryForObject("""
                select config->>'sensor_drift_mm' from calc_config_versions
                 where module = 'water_balance' and organization_id = ? and effective_from = date '2027-01-01'""",
                String.class, org2);
        assertEquals(1, count2);
        assertEquals("44", drift2);
    }

    @Test
    void placeholder_isReadFromTheNote() {
        String mod = "test.placeholder." + UUID.randomUUID();
        List<String> notes = List.of(
                "PLACEHOLDER x",
                "seed v1; kc values are pending agronomy review",
                "confirmed by A. on 2027-02-01"
        );
        for (int i = 0; i < notes.size(); i++) {
            jdbc.update("""
                    insert into calc_config_versions (module, version, module_version, effective_from, config, notes)
                    values (?, ?, 1, date '2026-01-01' + ?, '{}'::jsonb, ?)""", mod, i + 1, i, notes.get(i));
        }
        jdbc.update("""
                insert into calc_config_versions (module, version, module_version, effective_from, config, notes)
                values (?, 4, 1, date '2026-01-04', '{}'::jsonb, null)""", mod);

        List<Boolean> flags = jdbc.queryForList("""
                select is_placeholder from calc_config_versions where module = ? order by version""",
                Boolean.class, mod);
        assertEquals(List.of(true, true, false, false), flags);
    }

    @Test
    void pin_isNotExecutableByAuthenticated() {
        Boolean canExec = jdbc.queryForObject(
                "select has_function_privilege('authenticated', 'pin_water_balance_v1(uuid)', 'execute')",
                Boolean.class);
        assertEquals(Boolean.FALSE, canExec);
    }

    @Test
    void operator_cannotInsertAPlanDirectly() {
        UUID zone = jdbc.queryForObject("select id from zones where farm_id = ? limit 1", UUID.class, ALPHA);
        jdbc.execute("grant select, insert, update, delete on irrigation_plans to authenticated");
        jdbc.execute("grant select on farms, organizations, organization_memberships, farm_memberships to authenticated");
        jdbc.execute("set local role authenticated");
        jdbc.execute("set local \"request.jwt.claim.sub\" = '" + OPERATOR + "'");

        assertThrows(DataAccessException.class, () -> jdbc.update("""
                insert into irrigation_plans (farm_id, zone_id, plan_date, planned_depth_mm, status)
                values (?, ?, date '2026-03-10', 10, 'planned')""", ALPHA, zone));
    }

    @Test
    void supervisor_cannotApproveDirectly() {
        UUID zone = jdbc.queryForObject("select id from zones where farm_id = ? limit 1", UUID.class, ALPHA);
        UUID planId = jdbc.queryForObject("""
                insert into irrigation_plans (farm_id, zone_id, plan_date, planned_depth_mm, status)
                values (?, ?, date '2026-03-11', 10, 'pending_approval') returning id""", UUID.class, ALPHA, zone);
        jdbc.execute("grant select, insert, update, delete on irrigation_plans to authenticated");
        jdbc.execute("grant select on farms, organizations, organization_memberships, farm_memberships to authenticated");
        jdbc.execute("set local role authenticated");
        jdbc.execute("set local \"request.jwt.claim.sub\" = '" + SUPERVISOR + "'");

        int changed = jdbc.update("update irrigation_plans set status = 'planned' where id = ?", planId);
        assertEquals(0, changed);
    }

    @Test
    void farmManager_cannotChangeOwnScopes() {
        UUID user = UUID.randomUUID();
        jdbc.update("insert into auth.users (id) values (?)", user);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')",
                DEMO_ORG, user);
        jdbc.update("""
                insert into farm_memberships (farm_id, user_id, role, scopes)
                values (?, ?, 'manager', array['water']::text[])""", ALPHA, user);

        jdbc.execute("grant select, insert, update, delete on farm_memberships to authenticated");
        jdbc.execute("grant select on farms, organizations, organization_memberships to authenticated");
        jdbc.execute("set local role authenticated");
        jdbc.execute("set local \"request.jwt.claim.sub\" = '" + user + "'");

        int changed = jdbc.update(
                "update farm_memberships set scopes = array['all']::text[] where user_id = ? and farm_id = ?",
                user, ALPHA);
        assertEquals(0, changed);
    }

    @Test
    void owner_canStillWriteMemberships() {
        UUID target = UUID.randomUUID();
        jdbc.update("insert into auth.users (id) values (?)", target);
        jdbc.update("""
                insert into farm_memberships (farm_id, user_id, role, scopes)
                values (?, ?, 'field_operator', array['water']::text[])""", ALPHA, target);

        jdbc.execute("grant select, insert, update, delete on farm_memberships to authenticated");
        jdbc.execute("grant select on farms, organizations, organization_memberships to authenticated");
        jdbc.execute("set local role authenticated");
        jdbc.execute("set local \"request.jwt.claim.sub\" = '" + OWNER + "'");

        int changed = jdbc.update(
                "update farm_memberships set scopes = array['water','map']::text[] where user_id = ? and farm_id = ?",
                target, ALPHA);
        assertEquals(1, changed);
    }

    @Test
    void timezone_acceptsKnownNames() {
        UUID org = newOrg("TZ OK");
        for (String tz : List.of("Asia/Jakarta", "Asia/Pontianak", "Asia/Makassar", "Asia/Jayapura", "UTC")) {
            jdbc.update("insert into farms (organization_id, code, name, timezone) values (?, ?, ?, ?)",
                    org, "TZ-" + UUID.randomUUID().toString().substring(0, 6), tz, tz);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"Asia/Jakata", "WIB", "GMT+7", "asia/jakarta", ""})
    void timezone_refusesOthers(String tz) {
        UUID org = newOrg("TZ Bad");
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("insert into farms (organization_id, code, name, timezone) values (?, ?, ?, ?)",
                        org, "BAD-" + UUID.randomUUID().toString().substring(0, 6), "Bad", tz));
    }
}
