package com.bumi.agropastura.iot;

import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.List;
import java.util.UUID;


@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
@org.springframework.context.annotation.Import(SensorViewApiBase.FixedClock.class)
abstract class SensorViewApiBase {

    /** 00:20 on 10 March in Jakarta, still 9 March in UTC. */
    static final Instant NOW = Instant.parse("2026-03-09T17:20:00Z");

    @TestConfiguration
    static class FixedClock {
        @Bean @Primary Clock testClock() { return Clock.fixed(NOW, ZoneOffset.UTC); }
    }

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired OrganizationMapper orgs;
    @Autowired FarmMapper farms;
    @Autowired OrganizationMembershipMapper orgMembers;
    @Autowired FarmMembershipMapper farmMembers;

    Farm farm, farm2;
    final UUID operator = UUID.randomUUID(), stranger = UUID.randomUUID();

    @BeforeEach
    void fixtures() {
        jdbc.update("insert into auth.users(id) values (?)", operator);
        Organization org = org("T");
        farm = farm(org, "F");
        farm2 = farm(org("U"), "F2");
        OrganizationMembership om = new OrganizationMembership();
        om.setOrganizationId(org.getId()); om.setUserId(operator); om.setRole("field_operator"); orgMembers.insert(om);
        FarmMembership fm = new FarmMembership();
        fm.setFarmId(farm.getId()); fm.setUserId(operator); fm.setRole("field_operator"); farmMembers.insert(fm);
    }

    Organization org(String name) {
        Organization o = new Organization(); o.setName(name); orgs.insert(o); return o;
    }

    Farm farm(Organization o, String code) {
        Farm f = new Farm(); f.setOrganizationId(o.getId()); f.setCode(code); f.setName(code); farms.insert(f); return f;
    }

    UUID place(String table, Farm f, String name) {
        if (table.equals("inv_warehouses"))
            return jdbc.queryForObject("insert into inv_warehouses(organization_id, farm_id, code, name, created_by) " +
                    "values (?, ?, ?, ?, ?) returning id", UUID.class, f.getOrganizationId(), f.getId(),
                    UUID.randomUUID().toString().substring(0, 8), name, operator);
        String extra = table.equals("tanks") ? ", contents" : "";
        String value = table.equals("tanks") ? ", 'water'" : "";
        return jdbc.queryForObject("insert into " + table + "(farm_id, code, name" + extra + ") values (?, ?, ?" + value +
                ") returning id", UUID.class, f.getId(), UUID.randomUUID().toString().substring(0, 8), name);
    }

    UUID sensor(Farm f, String type, String targetType, UUID target) {
        String serial = UUID.randomUUID().toString();
        UUID id = jdbc.queryForObject("insert into devices(farm_id, device_type_version_id, serial, name, is_simulated, key_hash) " +
                "select ?, v.id, ?, ?, true, 'x' from device_type_versions v join device_types t on t.id = v.device_type_id " +
                "where t.code = ? order by v.version desc limit 1 returning id", UUID.class, f.getId(), serial, serial, type);
        jdbc.update("insert into device_attachments(farm_id, device_id, target_type, target_id, valid_during) " +
                "values (?, ?, ?, ?, tstzrange(?::timestamptz, null))", f.getId(), id, targetType, target,
                NOW.minus(Duration.ofDays(30)).toString());
        return id;
    }

    void reading(Farm f, UUID device, String channel, double value, Duration ago) {
        jdbc.update("insert into telemetry_readings(farm_id, device_id, channel, ts, value, source, quality) " +
                        "values (?, ?, ?, ?::timestamptz, ?, 'simulated', 'measured')",
                f.getId(), device, channel, NOW.minus(ago).toString(), value);
    }

    static Duration min(long m) { return Duration.ofMinutes(m); }
}
