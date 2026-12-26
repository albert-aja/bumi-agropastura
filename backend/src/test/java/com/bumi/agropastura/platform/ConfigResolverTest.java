package com.bumi.agropastura.platform;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import com.bumi.agropastura.service.RunService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class ConfigResolverTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired ConfigResolver resolver;
    @Autowired CalcConfigVersionMapper cfg;
    @Autowired ZoneMapper zones;
    @Autowired RunService runService;
    @Autowired CalculationRunMapper runs;

    @Test
    void picksVersionEffectiveOnDate() {
        CalcConfigVersion v1 = cfg.selectOne(new LambdaQueryWrapper<CalcConfigVersion>()
                .eq(CalcConfigVersion::getModule, "water_balance").eq(CalcConfigVersion::getVersion, 1));
        CalcConfigVersion v2 = new CalcConfigVersion();
        v2.setModule("water_balance");
        v2.setVersion(99); // 2 is the real water_balance@2 config (021)
        v2.setEffectiveFrom(LocalDate.of(2026, 4, 1));
        v2.setModuleVersion(2);
        v2.setConfig(v1.getConfig());
        cfg.insert(v2);

        assertEquals(1, resolver.resolve("water_balance", LocalDate.of(2026, 3, 31), null).getVersion());
        assertEquals(2, resolver.resolve("water_balance", LocalDate.of(2026, 4, 1), null).getModuleVersion());
        assertThrows(IllegalStateException.class, () -> resolver.resolve("no_such_module", LocalDate.of(2026, 4, 1), null));
    }

    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    private void config(int version, UUID org, LocalDate from) {
        jdbc.update("insert into calc_config_versions (module, version, module_version, effective_from, organization_id, config) "
                + "values ('org_test', ?, 1, ?, ?, '{}'::jsonb)", version, java.sql.Date.valueOf(from), org);
    }

    private UUID otherOrg() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into organizations (id, name) values (?, 'other')", id);
        return id;
    }

    private Integer versionFor(UUID org, LocalDate date) {
        return resolver.resolve("org_test", date, org).getVersion();
    }

    @Test
    void orgOverrideWinsOnTheSameEffectiveDate_andOtherOrgsAreNotSeen() {
        LocalDate from = LocalDate.of(2026, 6, 1);
        config(2, null, from);
        config(1, ORG, from);
        config(9, otherOrg(), from);
        assertEquals(1, versionFor(ORG, from));
        assertEquals(2, versionFor(null, from));
        assertEquals(2, versionFor(UUID.randomUUID(), from), "an org without a row gets the global one");
    }

    @Test
    void newerGlobalReplacesAnOlderOrgOverride() {
        config(1, ORG, LocalDate.of(2026, 6, 1));
        config(2, null, LocalDate.of(2027, 1, 1));
        assertEquals(1, versionFor(ORG, LocalDate.of(2026, 12, 31)));
        assertEquals(2, versionFor(ORG, LocalDate.of(2027, 1, 1)));
    }

    @Test
    void versionNumbersAreScopedToTheOrganization() {
        config(1, null, LocalDate.of(2026, 6, 1));
        config(1, ORG, LocalDate.of(2026, 6, 1));
        assertThrows(org.springframework.dao.DuplicateKeyException.class, () -> config(1, ORG, LocalDate.of(2026, 7, 1)));
    }

    @Test
    void runRecordsSubjectAndModuleVersion() {
        Zone zone = zones.selectList(null).get(0);
        LocalDate date = LocalDate.of(2026, 6, 1);
        runService.run(zone, date, "cfgres-" + java.util.UUID.randomUUID(), null);
        List<CalculationRun> rs = runs.selectList(new LambdaQueryWrapper<CalculationRun>()
                .eq(CalculationRun::getZoneId, zone.getId()).eq(CalculationRun::getCalcDate, date));
        assertEquals(1, rs.size());
        assertEquals("zone", rs.get(0).getSubjectType());
        assertEquals(zone.getId(), rs.get(0).getSubjectId());
        assertEquals(1, rs.get(0).getModuleVersion());
    }
}
