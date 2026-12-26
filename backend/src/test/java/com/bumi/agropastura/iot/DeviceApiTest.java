package com.bumi.agropastura.iot;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.mapper.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.ResultActions;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.AdditionalAnswers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.startsWith;
import static org.hamcrest.Matchers.nullValue;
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
class DeviceApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired DeviceMapper deviceMapper;
    @Autowired DeviceAttachmentMapper attachmentMapper;
    @Autowired OrganizationMapper orgs;
    @Autowired FarmMapper farms;
    @Autowired ZoneMapper zones;
    @Autowired SoilProfileMapper soils;
    @Autowired SoilProfileVersionMapper soilVersions;
    @Autowired OrganizationMembershipMapper orgMembers;
    @Autowired FarmMembershipMapper farmMembers;

    Organization org; Farm farm, farm2; Zone zoneA, zoneB, zoneOther;
    final UUID manager = UUID.randomUUID(), supervisor = UUID.randomUUID(), operator = UUID.randomUUID();

    @BeforeEach
    void fixtures() {
        for (UUID u : List.of(manager, supervisor, operator)) jdbc.update("insert into auth.users(id) values (?)", u);
        org = new Organization(); org.setName("T"); orgs.insert(org);
        farm = farm("F"); farm2 = farm("F2");
        member(manager, "manager"); member(supervisor, "supervisor"); member(operator, "field_operator");
        SoilProfile loam = soils.selectOne(new LambdaQueryWrapper<SoilProfile>().eq(SoilProfile::getCode, "loam"));
        UUID sv = soilVersions.selectOne(new LambdaQueryWrapper<SoilProfileVersion>()
                .eq(SoilProfileVersion::getSoilProfileId, loam.getId())).getId();
        zoneA = zone(farm, "ZA", sv); zoneB = zone(farm, "ZB", sv); zoneOther = zone(farm2, "ZO", sv);
    }

    private Farm farm(String code) {
        Farm f = new Farm(); f.setOrganizationId(org.getId()); f.setCode(code); f.setName(code); farms.insert(f); return f;
    }

    private Zone zone(Farm f, String code, UUID soilVersion) {
        Zone z = new Zone(); z.setFarmId(f.getId()); z.setCode(code); z.setName(code);
        z.setAreaM2(new BigDecimal("100")); z.setSoilProfileVersionId(soilVersion); zones.insert(z); return z;
    }

    private void member(UUID user, String role) {
        OrganizationMembership om = new OrganizationMembership();
        om.setOrganizationId(org.getId()); om.setUserId(user); om.setRole(role); orgMembers.insert(om);
        FarmMembership fm = new FarmMembership();
        fm.setFarmId(farm.getId()); fm.setUserId(user); fm.setRole(role); farmMembers.insert(fm);
    }

    private static RequestPostProcessor as(UUID u) {
        return jwt().jwt(j -> j.subject(u.toString()).audience(List.of("authenticated")));
    }

    private static String createBody(String serial) {
        return "{\"serial\":\"" + serial + "\",\"name\":\"Probe\",\"deviceTypeCode\":\"SOIL_PROBE\",\"simulated\":true}";
    }

    @Test
    void deviceAndSensorRoutesRequireSensorsScope() throws Exception {
        jdbc.update("update farm_memberships set scopes = array['water'] where farm_id = ? and user_id = ?",
                farm.getId(), operator);
        mvc.perform(get("/api/v1/farms/{f}/devices", farm.getId()).with(as(operator)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/{f}/sensors", farm.getId()).with(as(operator)))
                .andExpect(status().isForbidden());

        jdbc.update("update farm_memberships set scopes = array['sensors'] where farm_id = ? and user_id = ?",
                farm.getId(), operator);
        mvc.perform(get("/api/v1/farms/{f}/devices", farm.getId()).with(as(operator)))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/farms/{f}/sensors", farm.getId()).with(as(operator)))
                .andExpect(status().isOk());
    }

    private String createDevice(String serial) throws Exception {
        String res = mvc.perform(post("/api/v1/farms/{f}/devices", farm.getId()).with(as(manager))
                        .contentType(MediaType.APPLICATION_JSON).content(createBody(serial)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(res, "$.device.id");
    }

    private String attachBody(String type, UUID target, String from) {
        return "{\"targetType\":\"" + type + "\",\"targetId\":\"" + target + "\",\"from\":\"" + from + "\"}";
    }

    @Test
    void create_returnsKeyOnce_andListHidesIt() throws Exception {
        mvc.perform(post("/api/v1/farms/{f}/devices", farm.getId()).with(as(manager))
                        .contentType(MediaType.APPLICATION_JSON).content(createBody("SN-1")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.apiKey").value(startsWith("bk_")))
                .andExpect(jsonPath("$.device.serial").value("SN-1"))
                .andExpect(jsonPath("$.device.typeCode").value("SOIL_PROBE"))
                .andExpect(jsonPath("$.device.status").value("active"));
        String list = mvc.perform(get("/api/v1/farms/{f}/devices", farm.getId()).with(as(manager)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andReturn().getResponse().getContentAsString();
        assertFalse(list.contains("apiKey"));
        assertFalse(list.toLowerCase().contains("keyhash"));
        assertFalse(list.contains("key_hash"));
        String stored = jdbc.queryForObject("select key_hash from devices where serial='SN-1'", String.class);
        assertTrue(stored.matches("[0-9a-f]{64}"));
    }

    @Test
    void onlyManagersManageDevices() throws Exception {
        mvc.perform(post("/api/v1/farms/{f}/devices", farm.getId()).with(as(supervisor))
                        .contentType(MediaType.APPLICATION_JSON).content(createBody("SN-2")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/{f}/devices", farm.getId()).with(as(operator))).andExpect(status().isOk());
        String id = createDevice("SN-3");
        mvc.perform(post("/api/v1/farms/{f}/devices/{d}/rotate-key", farm.getId(), id).with(as(supervisor)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/farms/{f}/devices/{d}/retire", farm.getId(), id).with(as(supervisor)))
                .andExpect(status().isForbidden());
    }

    @Test
    void rotateKey_changesStoredHash() throws Exception {
        String id = createDevice("SN-4");
        String before = jdbc.queryForObject("select key_hash from devices where serial='SN-4'", String.class);
        mvc.perform(post("/api/v1/farms/{f}/devices/{d}/rotate-key", farm.getId(), id).with(as(manager)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.apiKey").value(startsWith("bk_")));
        String after = jdbc.queryForObject("select key_hash from devices where serial='SN-4'", String.class);
        assertNotEquals(before, after);
    }

    @Test
    void rotateKey_invalidatesOldKey() throws Exception {
        String res = mvc.perform(post("/api/v1/farms/{f}/devices", farm.getId()).with(as(manager))
                        .contentType(MediaType.APPLICATION_JSON).content(createBody("SN-9")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(res, "$.device.id");
        String oldKey = com.jayway.jsonpath.JsonPath.read(res, "$.apiKey");
        String newKey = com.jayway.jsonpath.JsonPath.read(
                mvc.perform(post("/api/v1/farms/{f}/devices/{d}/rotate-key", farm.getId(), id).with(as(manager)))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.apiKey");
        String batch = "{\"readings\":[{\"deviceSerial\":\"SN-9\",\"channel\":\"battery_v\",\"ts\":\"2026-03-01T00:00:00Z\","
                + "\"value\":3.9,\"unit\":\"V\",\"seq\":0}]}";
        mvc.perform(post("/api/v1/ingest").header("X-Device-Serial", "SN-9").header("X-Device-Key", oldKey)
                        .contentType(MediaType.APPLICATION_JSON).content(batch))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/ingest").header("X-Device-Serial", "SN-9").header("X-Device-Key", newKey)
                        .contentType(MediaType.APPLICATION_JSON).content(batch))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accepted").value(1));
    }

    @Test
    void attach_movesDeviceAndKeepsHistory() throws Exception {
        String id = createDevice("SN-5");
        String t0 = "2026-03-01T00:00:00Z", t1 = "2026-03-10T00:00:00Z";
        mvc.perform(post("/api/v1/farms/{f}/devices/{d}/attachments", farm.getId(), id).with(as(manager))
                .contentType(MediaType.APPLICATION_JSON).content(attachBody("zone", zoneA.getId(), t0))).andExpect(status().isCreated());
        mvc.perform(post("/api/v1/farms/{f}/devices/{d}/attachments", farm.getId(), id).with(as(manager))
                .contentType(MediaType.APPLICATION_JSON).content(attachBody("zone", zoneB.getId(), t1))).andExpect(status().isCreated());
        assertEquals(2, jdbc.queryForObject("select count(*) from device_attachments where device_id=?::uuid", Integer.class, id));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from device_attachments where device_id=?::uuid and upper(valid_during) = ?::timestamptz",
                Integer.class, id, t1));
        mvc.perform(get("/api/v1/farms/{f}/devices", farm.getId()).with(as(operator)))
                .andExpect(jsonPath("$[0].attachment.targetId").value(zoneB.getId().toString()))
                .andExpect(jsonPath("$[0].attachment.targetName").value("ZB"));
    }

    private UUID target(String type, Farm f) {
        String code = "X-" + UUID.randomUUID().toString().substring(0, 8);
        String sql = switch (type) {
            case "tank" -> "insert into tanks (farm_id, code, name, contents) values (?, ?, 't', 'water') returning id";
            case "cold_room" -> "insert into cold_rooms (farm_id, code, name) values (?, ?, 'c') returning id";
            case "herd_pen" -> "insert into livestock_pens (farm_id, code, name) values (?, ?, 'p') returning id";
            default -> null;
        };
        if (sql != null) return jdbc.queryForObject(sql, UUID.class, f.getId(), code);
        return jdbc.queryForObject("insert into inv_warehouses (organization_id, farm_id, code, name, created_by)"
                + " values (?, ?, ?, 'w', ?) returning id", UUID.class, f.getOrganizationId(), f.getId(), code, manager);
    }

    private ResultActions attach(String device, String body) throws Exception {
        return mvc.perform(post("/api/v1/farms/{f}/devices/{d}/attachments", farm.getId(), device).with(as(manager))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @ParameterizedTest
    @ValueSource(strings = {"tank", "cold_room", "herd_pen", "warehouse"})
    void attach_acceptsNewTargets(String type) throws Exception {
        attach(createDevice("NT-" + type), attachBody(type, target(type, farm), "2026-03-01T00:00:00Z"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.targetName").isNotEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"tank", "cold_room", "herd_pen", "warehouse"})
    void attach_rejectsForeignNewTargets(String type) throws Exception {
        String id = createDevice("FT-" + type);
        attach(id, attachBody(type, target(type, farm2), "2026-03-01T00:00:00Z")).andExpect(status().isForbidden());
        attach(id, attachBody(type, UUID.randomUUID(), "2026-03-01T00:00:00Z")).andExpect(status().isForbidden());
    }

    @Test
    void attach_meterRoleRejectedForNewTargets() throws Exception {
        attach(createDevice("MR-1"), "{\"targetType\":\"tank\",\"targetId\":\"" + target("tank", farm)
                + "\",\"meterRole\":\"zone_meter\",\"from\":\"2026-03-01T00:00:00Z\"}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void attach_rejectsForeignTargets() throws Exception {
        String id = createDevice("SN-6");
        mvc.perform(post("/api/v1/farms/{f}/devices/{d}/attachments", farm.getId(), id).with(as(manager))
                .contentType(MediaType.APPLICATION_JSON).content(attachBody("zone", zoneOther.getId(), "2026-03-01T00:00:00Z")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/farms/{f}/devices/{d}/attachments", farm.getId(), id).with(as(manager))
                .contentType(MediaType.APPLICATION_JSON).content(attachBody("cold_room", UUID.randomUUID(), "2026-03-01T00:00:00Z")))
                .andExpect(status().isForbidden());
        // meterRole not allowed for pump
        mvc.perform(post("/api/v1/farms/{f}/devices/{d}/attachments", farm.getId(), id).with(as(manager))
                .contentType(MediaType.APPLICATION_JSON).content("{\"targetType\":\"pump\",\"targetId\":\"" + UUID.randomUUID()
                        + "\",\"meterRole\":\"zone_meter\",\"from\":\"2026-03-01T00:00:00Z\"}"))
                .andExpect(status().isBadRequest());
        // device of another farm is not reachable through this farm
        mvc.perform(post("/api/v1/farms/{f}/devices/{d}/retire", farm.getId(), UUID.randomUUID()).with(as(manager)))
                .andExpect(status().isForbidden());
    }

    @Test
    void retire_marksRetiredAndClosesAttachment() throws Exception {
        String id = createDevice("SN-7");
        mvc.perform(post("/api/v1/farms/{f}/devices/{d}/attachments", farm.getId(), id).with(as(manager))
                .contentType(MediaType.APPLICATION_JSON).content(attachBody("zone", zoneA.getId(), "2026-03-01T00:00:00Z")))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/farms/{f}/devices/{d}/retire", farm.getId(), id).with(as(manager))).andExpect(status().isOk());
        assertEquals("retired", jdbc.queryForObject("select status from devices where id=?::uuid", String.class, id));
        assertEquals(0, jdbc.queryForObject("select count(*) from device_attachments where device_id=?::uuid and upper_inf(valid_during)",
                Integer.class, id));
    }

    @Test
    void lastSeenAt_usesReceiveTime_notFutureDeviceTimestamp() throws Exception {
        String id = createDevice("SN-8");
        jdbc.update("""
                insert into telemetry_readings (farm_id, device_id, channel, ts, value, unit, source, quality, reject_reason, received_at)
                values (?, ?::uuid, 'battery_v', '2099-01-01T00:00:00Z', null, 'V', 'simulated', 'missing', 'future_timestamp', '2026-03-05T10:00:00Z')""",
                farm.getId(), id);
        mvc.perform(get("/api/v1/farms/{f}/devices", farm.getId()).with(as(operator)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].lastSeenAt").value(startsWith("2026-03-05T10:00:00")))
                .andExpect(jsonPath("$[0].lastBatteryV").value(nullValue()));
    }

    private void attachOk(String deviceId, UUID zoneId, String from) throws Exception {
        mvc.perform(post("/api/v1/farms/{f}/devices/{d}/attachments", farm.getId(), deviceId).with(as(manager))
                .contentType(MediaType.APPLICATION_JSON).content(attachBody("zone", zoneId, from)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.targetId").value(zoneId.toString()));
    }

    @Test
    void currentAttachment_ignoresFutureDatedOnes_butAttachStillReturnsTheNewOne() throws Exception {
        String id = createDevice("SN-10");
        attachOk(id, zoneA.getId(), "2099-01-01T00:00:00Z");
        mvc.perform(get("/api/v1/farms/{f}/devices", farm.getId()).with(as(operator)))
                .andExpect(jsonPath("$[0].attachment").value(nullValue()));
    }

    @Test
    void list_showsTheAttachmentActiveNow_whenAMoveIsScheduled() throws Exception {
        String id = createDevice("SN-12");
        attachOk(id, zoneA.getId(), "2026-03-01T00:00:00Z");
        attachOk(id, zoneB.getId(), "2099-01-01T00:00:00Z");
        mvc.perform(get("/api/v1/farms/{f}/devices", farm.getId()).with(as(operator)))
                .andExpect(jsonPath("$[0].attachment.targetId").value(zoneA.getId().toString()));
    }

    @Test
    void retire_leavesNoAttachmentOpenPastNow_includingFutureDatedOnes() throws Exception {
        String id = createDevice("SN-13");
        attachOk(id, zoneA.getId(), "2026-03-01T00:00:00Z");
        attachOk(id, zoneB.getId(), "2099-01-01T00:00:00Z");
        mvc.perform(post("/api/v1/farms/{f}/devices/{d}/retire", farm.getId(), id).with(as(manager))).andExpect(status().isOk());

        assertEquals(0, jdbc.queryForObject("""
                select count(*) from device_attachments where device_id = ?::uuid
                 and not isempty(valid_during) and (upper_inf(valid_during) or upper(valid_during) > now())""",
                Integer.class, id));
        // history is kept: two rows, the future one neutralised to the empty range
        assertEquals(2, jdbc.queryForObject("select count(*) from device_attachments where device_id = ?::uuid",
                Integer.class, id));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from device_attachments where device_id = ?::uuid and isempty(valid_during)",
                Integer.class, id));
    }

    @Test
    void list_usesAConstantNumberOfQueries() throws Exception {
        createDevice("SN-14");
        int one = queriesForList();
        createDevice("SN-15");
        createDevice("SN-16");
        assertEquals(one, queriesForList());
    }

    private int queriesForList() {
        JdbcTemplate spyJdbc = Mockito.spy(jdbc);
        DeviceMapper spyMapper = Mockito.mock(DeviceMapper.class,
                AdditionalAnswers.delegatesTo(deviceMapper));
        new DeviceService(spyMapper, attachmentMapper, spyJdbc).list(farm.getId());
        return Mockito.mockingDetails(spyJdbc).getInvocations().size()
                + Mockito.mockingDetails(spyMapper).getInvocations().size();
    }
}
