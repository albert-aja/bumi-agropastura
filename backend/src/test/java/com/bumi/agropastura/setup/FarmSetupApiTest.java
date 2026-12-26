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
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class FarmSetupApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    UUID owner, manager, supervisor, operator, stranger, orgId, otherOrgId, farmId;

    @BeforeEach
    void fixtures() {
        owner = UUID.randomUUID();
        manager = UUID.randomUUID();
        supervisor = UUID.randomUUID();
        operator = UUID.randomUUID();
        stranger = UUID.randomUUID();
        for (UUID u : List.of(owner, manager, supervisor, operator, stranger)) {
            jdbc.update("insert into auth.users(id) values (?)", u);
        }
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT Setup') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT Other') returning id", UUID.class);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", orgId, owner);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'manager')", orgId, manager);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, supervisor);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgId, operator);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", otherOrgId, stranger);

        farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, 'F-BASE', 'Base', 'Asia/Jakarta') returning id",
                UUID.class, orgId);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role) values (?, ?, 'supervisor')", farmId, supervisor);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role) values (?, ?, 'field_operator')", farmId, operator);
    }

    @Test
    void owner_addsFarm_andSeesIt() throws Exception {
        String body = "{\"code\":\"F-NEW\",\"name\":\"New Farm\",\"timezone\":\"Asia/Makassar\","
                + "\"latitude\":-2.5,\"longitude\":115.2,\"elevationM\":45}";
        String res = mvc.perform(post("/api/v1/organizations/" + orgId + "/farms")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists())
                .andReturn().getResponse().getContentAsString();
        String newId = json.readTree(res).get("id").asText();

        mvc.perform(get("/api/v1/farms").with(jwt().jwt(j -> j.subject(owner.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + newId + "')].role").value("owner"))
                .andExpect(jsonPath("$[?(@.id == '" + newId + "')].timezone").value("Asia/Makassar"));
    }

    @Test
    void manager_and_stranger_cannotAddFarm() throws Exception {
        String body = "{\"code\":\"F-NO\",\"name\":\"No\",\"timezone\":\"Asia/Jakarta\"}";
        mvc.perform(post("/api/v1/organizations/" + orgId + "/farms")
                        .with(jwt().jwt(j -> j.subject(manager.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/organizations/" + orgId + "/farms")
                        .with(jwt().jwt(j -> j.subject(stranger.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/organizations/" + UUID.randomUUID() + "/farms")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    void badTimezone() throws Exception {
        mvc.perform(post("/api/v1/organizations/" + orgId + "/farms")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"F-TZ\",\"name\":\"Bad TZ\",\"timezone\":\"Asia/Jakrta\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("TIMEZONE_UNKNOWN"));
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from farms where organization_id = ? and code = 'F-TZ'", Integer.class, orgId));
    }

    @Test
    void sameCode_twice() throws Exception {
        String body = "{\"code\":\"F-DUP\",\"name\":\"Dup\",\"timezone\":\"Asia/Jakarta\"}";
        mvc.perform(post("/api/v1/organizations/" + orgId + "/farms")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/organizations/" + orgId + "/farms")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
    }

    @Test
    void halfLocation() throws Exception {
        mvc.perform(post("/api/v1/organizations/" + orgId + "/farms")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"F-LOC\",\"name\":\"Half\",\"timezone\":\"Asia/Jakarta\",\"latitude\":-2.5}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void bootstrap_listsCompanyWithoutFarms() throws Exception {
        UUID freshUser = UUID.randomUUID();
        UUID freshOrg = jdbc.queryForObject("insert into organizations (name) values ('PT Fresh') returning id", UUID.class);
        jdbc.update("insert into auth.users(id) values (?)", freshUser);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", freshOrg, freshUser);

        mvc.perform(get("/api/v1/me/bootstrap").with(jwt().jwt(j -> j.subject(freshUser.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.farms.length()").value(0))
                .andExpect(jsonPath("$.organizations[0].id").value(freshOrg.toString()))
                .andExpect(jsonPath("$.organizations[0].role").value("owner"));
    }

    @Test
    void progress_newFarm() throws Exception {
        mvc.perform(get("/api/v1/farms/" + farmId + "/setup-progress")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.location").value(false))
                .andExpect(jsonPath("$.blocks").value(0))
                .andExpect(jsonPath("$.zones").value(0))
                .andExpect(jsonPath("$.crops").value(0))
                .andExpect(jsonPath("$.waterLines").value(0))
                .andExpect(jsonPath("$.baseline").value(false))
                .andExpect(jsonPath("$.device").value(false))
                .andExpect(jsonPath("$.reading").value(false));
    }

    @Test
    void progress_counts() throws Exception {
        jdbc.update("update farms set latitude = -2.1, longitude = 115.1 where id = ?", farmId);
        UUID blockId = jdbc.queryForObject(
                "insert into blocks (farm_id, code, name) values (?, 'B1', 'Block 1') returning id", UUID.class, farmId);
        UUID soilVerId = jdbc.queryForObject(
                "select spv.id from soil_profile_versions spv join soil_profiles sp on sp.id = spv.soil_profile_id"
                        + " where sp.organization_id is null order by sp.code, spv.version desc limit 1", UUID.class);
        UUID zoneId = jdbc.queryForObject(
                "insert into zones (farm_id, block_id, code, name, area_m2, soil_profile_version_id)"
                        + " values (?, ?, 'Z1', 'Zone 1', 10000, ?) returning id", UUID.class, farmId, blockId, soilVerId);
        UUID cropVerId = jdbc.queryForObject(
                "select cpv.id from crop_profile_versions cpv join crop_profiles cp on cp.id = cpv.crop_profile_id"
                        + " where cp.code = 'CORN' and cp.organization_id is null order by cpv.version desc limit 1", UUID.class);
        jdbc.update("insert into batches (farm_id, zone_id, crop_profile_version_id, status, start_date, stage)"
                + " values (?, ?, ?, 'active', ?, 'growing')", farmId, zoneId, cropVerId, LocalDate.of(2026, 12, 1));
        jdbc.update("insert into irrigation_lines (farm_id, code, name, flow_rate_l_min) values (?, 'L1', 'Line 1', 120)", farmId);
        jdbc.update("insert into storage_baselines (farm_id, zone_id, as_of_date, storage_mm, source, quality)"
                + " values (?, ?, ?, 50, 'manual', 'measured')", farmId, zoneId, LocalDate.of(2026, 12, 1));

        UUID deviceTypeVerId = jdbc.queryForObject(
                "select id from device_type_versions order by id limit 1", UUID.class);
        // Retired device and all-missing reading count as false
        jdbc.update("insert into devices (farm_id, device_type_version_id, serial, name, is_simulated, key_hash, status)"
                + " values (?, ?, 'RET-1', 'Retired', false, 'hash-ret', 'retired')", farmId, deviceTypeVerId);
        jdbc.update("insert into field_readings (farm_id, zone_id, reading_date,"
                + " rainfall_mm, rainfall_source, rainfall_quality,"
                + " temp_max_c, temp_max_source, temp_max_quality,"
                + " et0_mm, et0_source, et0_quality)"
                + " values (?, ?, ?, null, 'manual', 'missing', null, 'manual', 'missing', null, 'manual', 'missing')",
                farmId, zoneId, LocalDate.of(2026, 12, 2));

        mvc.perform(get("/api/v1/farms/" + farmId + "/setup-progress")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.location").value(true))
                .andExpect(jsonPath("$.blocks").value(1))
                .andExpect(jsonPath("$.zones").value(1))
                .andExpect(jsonPath("$.crops").value(1))
                .andExpect(jsonPath("$.waterLines").value(1))
                .andExpect(jsonPath("$.baseline").value(true))
                .andExpect(jsonPath("$.device").value(false))
                .andExpect(jsonPath("$.reading").value(false));

        // Active device + reading with one present value count as true
        jdbc.update("insert into devices (farm_id, device_type_version_id, serial, name, is_simulated, key_hash, status)"
                + " values (?, ?, 'ACT-1', 'Active', false, 'hash-act', 'active')", farmId, deviceTypeVerId);
        jdbc.update("insert into field_readings (farm_id, zone_id, reading_date,"
                + " rainfall_mm, rainfall_source, rainfall_quality,"
                + " temp_max_c, temp_max_source, temp_max_quality,"
                + " et0_mm, et0_source, et0_quality)"
                + " values (?, ?, ?, 5.0, 'manual', 'measured', null, 'manual', 'missing', null, 'manual', 'missing')",
                farmId, zoneId, LocalDate.of(2026, 12, 3));

        mvc.perform(get("/api/v1/farms/" + farmId + "/setup-progress")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.device").value(true))
                .andExpect(jsonPath("$.reading").value(true));
    }

    @Test
    void progress_operatorAndScopeEnforcement() throws Exception {
        mvc.perform(get("/api/v1/farms/" + farmId + "/setup-progress")
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/" + farmId + "/setup-progress")
                        .with(jwt().jwt(j -> j.subject(stranger.toString()))))
                .andExpect(status().isForbidden());

        jdbc.update("update farm_memberships set scopes = array['livestock'] where farm_id = ? and user_id = ?",
                farmId, supervisor);
        mvc.perform(get("/api/v1/farms/" + farmId + "/setup-progress")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isForbidden());

        jdbc.update("update farm_memberships set scopes = array['crop'] where farm_id = ? and user_id = ?",
                farmId, supervisor);
        mvc.perform(get("/api/v1/farms/" + farmId + "/setup-progress")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isOk());
    }
}
