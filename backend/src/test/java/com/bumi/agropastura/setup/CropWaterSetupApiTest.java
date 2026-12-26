package com.bumi.agropastura.setup;

import com.bumi.agropastura.entity.Batch;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.gis.service.GisService;
import com.bumi.agropastura.mapper.BatchMapper;
import com.bumi.agropastura.mapper.CalcJobMapper;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.mapper.ZoneMapper;
import com.bumi.agropastura.platform.jobs.JobQueue;
import com.bumi.agropastura.platform.jobs.NightlyScheduler;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class CropWaterSetupApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired GisService gisService;
    @Autowired FarmMapper farms;
    @Autowired ZoneMapper zones;
    @Autowired BatchMapper batches;
    @Autowired CalcJobMapper jobs;
    @Autowired JobQueue queue;

    UUID owner, farmManager, orgId, otherOrgId, farmId, otherFarmId, zone1, zone2, otherZone, cornVerId, foreignCropVerId, otherPump;

    @BeforeEach
    void fixtures() {
        owner = UUID.randomUUID();
        farmManager = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?), (?)", owner, farmManager);
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT CW1') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT CW2') returning id", UUID.class);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", orgId, owner);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, farmManager);

        farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, 'CW1', 'CW One', 'Asia/Jayapura') returning id",
                UUID.class, orgId);
        otherFarmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, 'CW2', 'CW Two', 'Asia/Jakarta') returning id",
                UUID.class, otherOrgId);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['water'])",
                farmId, farmManager);

        UUID soilVerId = jdbc.queryForObject(
                "select spv.id from soil_profile_versions spv join soil_profiles sp on sp.id = spv.soil_profile_id"
                        + " where sp.organization_id is null order by sp.code, spv.version desc limit 1", UUID.class);
        zone1 = jdbc.queryForObject(
                "insert into zones (farm_id, code, name, area_m2, soil_profile_version_id)"
                        + " values (?, 'Z1', 'Zone 1', 10000, ?) returning id", UUID.class, farmId, soilVerId);
        zone2 = jdbc.queryForObject(
                "insert into zones (farm_id, code, name, area_m2, soil_profile_version_id)"
                        + " values (?, 'Z2', 'Zone 2', 12000, ?) returning id", UUID.class, farmId, soilVerId);
        otherZone = jdbc.queryForObject(
                "insert into zones (farm_id, code, name, area_m2, soil_profile_version_id)"
                        + " values (?, 'OZ', 'Other Zone', 10000, ?) returning id", UUID.class, otherFarmId, soilVerId);
        otherPump = jdbc.queryForObject(
                "insert into pumps (farm_id, code, name) values (?, 'OP', 'Other Pump') returning id", UUID.class, otherFarmId);

        cornVerId = jdbc.queryForObject(
                "select cpv.id from crop_profile_versions cpv join crop_profiles cp on cp.id = cpv.crop_profile_id"
                        + " where cp.code = 'CORN' and cp.organization_id is null order by cpv.version desc limit 1", UUID.class);
        UUID foreignCrop = jdbc.queryForObject(
                "insert into crop_profiles (organization_id, code, name, category) values (?, 'FCROP', 'Foreign', 'annual_row') returning id",
                UUID.class, otherOrgId);
        foreignCropVerId = jdbc.queryForObject(
                "insert into crop_profile_versions (crop_profile_id, version, params)"
                        + " values (?, 1, '{\"stages\":{\"grow\":{\"kc\":1.0}}}'::jsonb) returning id", UUID.class, foreignCrop);
    }

    @Test
    void crop_active_and_zoneBusy() throws Exception {
        LocalDate farmToday = LocalDate.now(java.time.ZoneId.of("Asia/Jayapura"));
        String body = "{\"zoneId\":\"" + zone1 + "\",\"cropProfileVersionId\":\"" + cornVerId + "\","
                + "\"stage\":\"seedling\",\"startDate\":\"" + farmToday + "\"}";
        mvc.perform(post("/api/v1/farms/" + farmId + "/crop-batches")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists());

        assertEquals("active", jdbc.queryForObject(
                "select status from batches where zone_id = ?", String.class, zone1));
        mvc.perform(get("/api/v1/farms/" + farmId + "/zones")
                        .with(jwt().jwt(j -> j.subject(owner.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + zone1 + "')].cropCode").value("CORN"))
                .andExpect(jsonPath("$[?(@.id == '" + zone1 + "')].stage").value("seedling"));

        // Second batch on same zone refused
        mvc.perform(post("/api/v1/farms/" + farmId + "/crop-batches")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("ZONE_HAS_CROP"));
    }

    @Test
    void crop_future_usesFarmTimezone() {
        // UTC is 2026-06-15 16:30; Asia/Jayapura (+09:00) is already 2026-06-16 01:30.
        Clock fixed = Clock.fixed(Instant.parse("2026-06-15T16:30:00Z"), ZoneOffset.UTC);
        FarmSetupService svc = new FarmSetupService(jdbc, gisService, json, fixed);

        // Farm's today (2026-06-16) accepted even though it is UTC's tomorrow
        UUID id = svc.createCropBatch(farmId,
                new SetupDtos.CropBatchRequest(zone1, cornVerId, "seedling", LocalDate.of(2026, 6, 16)), owner);
        assertNotNull(id);

        // Farm's tomorrow (2026-06-17) refused
        SetupException ex = assertThrows(SetupException.class, () -> svc.createCropBatch(farmId,
                new SetupDtos.CropBatchRequest(zone2, cornVerId, "seedling", LocalDate.of(2026, 6, 17)), owner));
        assertEquals("CROP_START_FUTURE", ex.code());
    }

    @Test
    void crop_unknownStage_andForeignIds() throws Exception {
        LocalDate farmToday = LocalDate.now(java.time.ZoneId.of("Asia/Jayapura"));
        mvc.perform(post("/api/v1/farms/" + farmId + "/crop-batches")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"zoneId\":\"" + zone1 + "\",\"cropProfileVersionId\":\"" + cornVerId + "\","
                                + "\"stage\":\"mystery\",\"startDate\":\"" + farmToday + "\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CROP_STAGE_UNKNOWN"));

        mvc.perform(post("/api/v1/farms/" + farmId + "/crop-batches")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"zoneId\":\"" + otherZone + "\",\"cropProfileVersionId\":\"" + cornVerId + "\","
                                + "\"stage\":\"seedling\",\"startDate\":\"" + farmToday + "\"}"))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/v1/farms/" + farmId + "/crop-batches")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"zoneId\":\"" + zone1 + "\",\"cropProfileVersionId\":\"" + foreignCropVerId + "\","
                                + "\"stage\":\"grow\",\"startDate\":\"" + farmToday + "\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void water_allNew_andReusesPumpAndManifold() throws Exception {
        String body1 = "{\"pumpCode\":\"P1\",\"pumpName\":\"Main Pump\",\"manifoldCode\":\"M1\",\"manifoldName\":\"Main Man\","
                + "\"code\":\"L1\",\"name\":\"Line 1\",\"flowRateLMin\":150,"
                + "\"zones\":[{\"zoneId\":\"" + zone1 + "\",\"share\":0.6},{\"zoneId\":\"" + zone2 + "\",\"share\":0.4}]}";
        mvc.perform(post("/api/v1/farms/" + farmId + "/water-lines")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body1))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists());

        assertEquals(1, jdbc.queryForObject("select count(*) from pumps where farm_id = ?", Integer.class, farmId));
        assertEquals(1, jdbc.queryForObject("select count(*) from manifolds where farm_id = ?", Integer.class, farmId));
        assertEquals(1, jdbc.queryForObject("select count(*) from irrigation_lines where farm_id = ?", Integer.class, farmId));
        assertEquals(1, jdbc.queryForObject("select count(*) from pump_manifold_links where farm_id = ?", Integer.class, farmId));
        assertEquals(1, jdbc.queryForObject("select count(*) from manifold_line_links where farm_id = ?", Integer.class, farmId));
        assertEquals(2, jdbc.queryForObject("select count(*) from zone_irrigation_lines where farm_id = ?", Integer.class, farmId));

        mvc.perform(get("/api/v1/farms/" + farmId + "/irrigation-lines")
                        .with(jwt().jwt(j -> j.subject(owner.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].code").value("L1"));

        UUID pumpId = jdbc.queryForObject("select id from pumps where farm_id = ?", UUID.class, farmId);
        UUID manifoldId = jdbc.queryForObject("select id from manifolds where farm_id = ?", UUID.class, farmId);
        String body2 = "{\"pumpId\":\"" + pumpId + "\",\"manifoldId\":\"" + manifoldId + "\","
                + "\"code\":\"L2\",\"name\":\"Line 2\",\"flowRateLMin\":90,"
                + "\"zones\":[{\"zoneId\":\"" + zone1 + "\",\"share\":1.0}]}";
        mvc.perform(post("/api/v1/farms/" + farmId + "/water-lines")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON).content(body2))
                .andExpect(status().isCreated());

        assertEquals(1, jdbc.queryForObject("select count(*) from pumps where farm_id = ?", Integer.class, farmId));
        assertEquals(1, jdbc.queryForObject("select count(*) from manifolds where farm_id = ?", Integer.class, farmId));
        assertEquals(1, jdbc.queryForObject("select count(*) from pump_manifold_links where farm_id = ?", Integer.class, farmId));
        assertEquals(2, jdbc.queryForObject("select count(*) from irrigation_lines where farm_id = ?", Integer.class, farmId));
    }

    @Test
    void water_refusals_andScopeEnforcement() throws Exception {
        // Shares > 1 rolls back cleanly
        mvc.perform(post("/api/v1/farms/" + farmId + "/water-lines")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pumpCode\":\"PX\",\"pumpName\":\"X\",\"manifoldCode\":\"MX\",\"manifoldName\":\"MX\","
                                + "\"code\":\"LX\",\"name\":\"LX\",\"flowRateLMin\":100,"
                                + "\"zones\":[{\"zoneId\":\"" + zone1 + "\",\"share\":0.6},{\"zoneId\":\"" + zone2 + "\",\"share\":0.5}]}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("WATER_SHARE_OVER"));
        assertEquals(0, jdbc.queryForObject("select count(*) from pumps where farm_id = ?", Integer.class, farmId));

        // Both pumpId and pumpCode, or neither -> 400
        mvc.perform(post("/api/v1/farms/" + farmId + "/water-lines")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pumpId\":\"" + UUID.randomUUID() + "\",\"pumpCode\":\"P\",\"pumpName\":\"P\","
                                + "\"manifoldCode\":\"M\",\"manifoldName\":\"M\",\"code\":\"L\",\"name\":\"L\",\"flowRateLMin\":50,"
                                + "\"zones\":[{\"zoneId\":\"" + zone1 + "\",\"share\":1}]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/farms/" + farmId + "/water-lines")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"manifoldCode\":\"M\",\"manifoldName\":\"M\",\"code\":\"L\",\"name\":\"L\",\"flowRateLMin\":50,"
                                + "\"zones\":[{\"zoneId\":\"" + zone1 + "\",\"share\":1}]}"))
                .andExpect(status().isBadRequest());

        // Foreign pump & zone -> 403, nothing saved
        mvc.perform(post("/api/v1/farms/" + farmId + "/water-lines")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pumpId\":\"" + otherPump + "\",\"manifoldCode\":\"M\",\"manifoldName\":\"M\","
                                + "\"code\":\"L\",\"name\":\"L\",\"flowRateLMin\":50,"
                                + "\"zones\":[{\"zoneId\":\"" + zone1 + "\",\"share\":1}]}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/farms/" + farmId + "/water-lines")
                        .with(jwt().jwt(j -> j.subject(owner.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pumpCode\":\"P\",\"pumpName\":\"P\",\"manifoldCode\":\"M\",\"manifoldName\":\"M\","
                                + "\"code\":\"L\",\"name\":\"L\",\"flowRateLMin\":50,"
                                + "\"zones\":[{\"zoneId\":\"" + otherZone + "\",\"share\":1}]}"))
                .andExpect(status().isForbidden());
        assertEquals(0, jdbc.queryForObject("select count(*) from irrigation_lines where farm_id = ?", Integer.class, farmId));

        // Scope refusal-then-grant for farm manager
        jdbc.update("update farm_memberships set scopes = array['crop'] where farm_id = ? and user_id = ?",
                farmId, farmManager);
        mvc.perform(get("/api/v1/farms/" + farmId + "/water-network")
                        .with(jwt().jwt(j -> j.subject(farmManager.toString()))))
                .andExpect(status().isForbidden());
        jdbc.update("update farm_memberships set scopes = array['water'] where farm_id = ? and user_id = ?",
                farmId, farmManager);
        mvc.perform(get("/api/v1/farms/" + farmId + "/water-network")
                        .with(jwt().jwt(j -> j.subject(farmManager.toString()))))
                .andExpect(status().isOk());
    }

    @Test
    void nightlyPicksItUp() {
        // 2026-06-15 02:00 Asia/Jayapura = 2026-06-14 17:00 UTC
        Clock atTwoAm = Clock.fixed(Instant.parse("2026-06-14T17:00:00Z"), ZoneOffset.UTC);
        FarmSetupService setup = new FarmSetupService(jdbc, gisService, json, atTwoAm);
        setup.createCropBatch(farmId,
                new SetupDtos.CropBatchRequest(zone1, cornVerId, "growing", LocalDate.of(2026, 6, 13)), owner);

        NightlyScheduler scheduler = new NightlyScheduler(farms, zones, batches, jobs, queue, atTwoAm, true);
        scheduler.tick();

        Integer count = jdbc.queryForObject(
                "select count(*) from calc_jobs where farm_id = ? and subject_id = ? and reason = 'nightly'"
                        + " and period_date = date '2026-06-14'",
                Integer.class, farmId, zone1);
        assertEquals(1, count);
    }
}
