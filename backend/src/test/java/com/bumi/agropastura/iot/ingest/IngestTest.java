package com.bumi.agropastura.iot.ingest;

import com.bumi.agropastura.entity.*;
import com.bumi.agropastura.iot.DeviceKeys;
import com.bumi.agropastura.mapper.*;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** POST /api/v1/ingest: device-key auth, per-reading validation rules, idempotent inserts. */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class IngestTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired OrganizationMapper orgs;
    @Autowired FarmMapper farms;
    @Autowired DeviceMapper devices;

    Farm farm;
    static final String T0 = "2026-03-01T00:00:00Z";

    @BeforeEach
    void fixtures() {
        Organization org = new Organization(); org.setName("T"); orgs.insert(org);
        farm = new Farm(); farm.setOrganizationId(org.getId()); farm.setCode("F"); farm.setName("F"); farms.insert(farm);
    }

    /** Creates a device and returns its plain key. */
    private String device(String serial, String typeCode, boolean simulated, String status) {
        UUID version = jdbc.queryForObject("""
                select v.id from device_type_versions v join device_types t on t.id = v.device_type_id
                where t.code = ? order by v.version desc limit 1""", UUID.class, typeCode);
        String key = DeviceKeys.generate();
        Device d = new Device();
        d.setFarmId(farm.getId()); d.setDeviceTypeVersionId(version); d.setSerial(serial); d.setName(serial);
        d.setStatus(status); d.setIsSimulated(simulated); d.setKeyHash(DeviceKeys.hash(key));
        devices.insert(d);
        return key;
    }

    private static String reading(String serial, String channel, String ts, String value, String unit, int seq) {
        return "{\"deviceSerial\":\"" + serial + "\",\"channel\":\"" + channel + "\",\"ts\":\"" + ts + "\",\"value\":" + value
                + ",\"unit\":\"" + unit + "\",\"seq\":" + seq + "}";
    }

    private static String body(String... readings) {
        return "{\"readings\":[" + String.join(",", readings) + "]}";
    }

    private static MockHttpServletRequestBuilder ingest(String serial, String key, String body) {
        MockHttpServletRequestBuilder b = post("/api/v1/ingest").contentType(MediaType.APPLICATION_JSON).content(body);
        if (serial != null) b.header("X-Device-Serial", serial);
        if (key != null) b.header("X-Device-Key", key);
        return b;
    }

    private int rows(String serial) {
        return jdbc.queryForObject("""
                select count(*) from telemetry_readings r join devices d on d.id = r.device_id where d.serial = ?""",
                Integer.class, serial);
    }

    /** The request ID is new on every call and says nothing about why the call was refused. */
    private static String withoutRequestId(String body) {
        return body.replaceAll("\"requestId\":\"[^\"]*\"", "");
    }

    @Test
    void wrongKeyOrUnknownSerial_is401_sameBody() throws Exception {
        device("SN-A", "SOIL_PROBE", true, "active");
        String b = body(reading("SN-A", "soil_moisture_mm", T0, "120", "mm", 0));
        String wrongKey = mvc.perform(ingest("SN-A", DeviceKeys.generate(), b))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        String unknown = mvc.perform(ingest("SN-NOPE", DeviceKeys.generate(), b))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        assertFalse(wrongKey.isBlank());
        assertEquals(withoutRequestId(wrongKey), withoutRequestId(unknown));
        assertEquals(0, rows("SN-A"));
    }

    @Test
    void retiredDevice_is403() throws Exception {
        String key = device("SN-R", "SOIL_PROBE", true, "retired");
        mvc.perform(ingest("SN-R", key, body(reading("SN-R", "soil_moisture_mm", T0, "120", "mm", 0))))
                .andExpect(status().isForbidden());
        assertEquals(0, rows("SN-R"));
    }

    @Test
    void validBatch_isStoredMeasured_withDeviceSource() throws Exception {
        String key = device("SN-V", "SOIL_PROBE", true, "active");
        mvc.perform(ingest("SN-V", key, body(
                        reading("SN-V", "soil_moisture_mm", T0, "120.5", "mm", 0),
                        reading("SN-V", "battery_v", T0, "3.9", "V", 0))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(2))
                .andExpect(jsonPath("$.duplicates").value(0))
                .andExpect(jsonPath("$.rejected.length()").value(0));
        List<Map<String, Object>> stored = jdbc.queryForList("""
                select r.* from telemetry_readings r join devices d on d.id = r.device_id where d.serial = 'SN-V' order by channel""");
        assertEquals(2, stored.size());
        for (Map<String, Object> r : stored) {
            assertEquals("simulated", r.get("source"));
            assertEquals("measured", r.get("quality"));
            assertEquals(farm.getId(), r.get("farm_id"));
            assertNull(r.get("reject_reason"));
        }
        assertEquals(0, new java.math.BigDecimal("120.5").compareTo((java.math.BigDecimal) stored.get(1).get("value")));

        String key2 = device("SN-REAL", "SOIL_PROBE", false, "active");
        mvc.perform(ingest("SN-REAL", key2, body(reading("SN-REAL", "soil_moisture_mm", T0, "100", "mm", 0))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accepted").value(1));
        assertEquals("iot_sensor", jdbc.queryForObject("""
                select r.source from telemetry_readings r join devices d on d.id = r.device_id where d.serial = 'SN-REAL'""", String.class));
    }

    @Test
    void outOfRangeAndUnitMismatch_storedMissingWithRawValue() throws Exception {
        String key = device("SN-M", "SOIL_PROBE", true, "active");
        mvc.perform(ingest("SN-M", key, body(
                        reading("SN-M", "soil_moisture_mm", T0, "900", "mm", 0),          // max 500
                        reading("SN-M", "battery_v", T0, "3.7", "mV", 0),                  // unit V
                        reading("SN-M", "soil_ec_ds_m", T0, "null", "dS/m", 0),             // null value
                        reading("SN-M", "soil_moisture_mm", "2026-03-01T00:15:00Z", "200", "mm", 0))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(4))
                .andExpect(jsonPath("$.duplicates").value(0))
                .andExpect(jsonPath("$.rejected.length()").value(3))
                .andExpect(jsonPath("$.rejected[0].index").value(0))
                .andExpect(jsonPath("$.rejected[0].reason").value("out_of_range"))
                .andExpect(jsonPath("$.rejected[1].index").value(1))
                .andExpect(jsonPath("$.rejected[1].reason").value("unit_mismatch"))
                .andExpect(jsonPath("$.rejected[2].index").value(2))
                .andExpect(jsonPath("$.rejected[2].reason").value("null_value"));
        Map<String, Object> oor = jdbc.queryForMap("""
                select r.* from telemetry_readings r join devices d on d.id = r.device_id
                where d.serial = 'SN-M' and channel = 'soil_moisture_mm' and ts = ?::timestamptz""", T0);
        assertEquals("missing", oor.get("quality"));
        assertNull(oor.get("value"));
        assertEquals(0, new java.math.BigDecimal("900").compareTo((java.math.BigDecimal) oor.get("raw_value")));
        assertEquals("out_of_range", oor.get("reject_reason"));
        Map<String, Object> um = jdbc.queryForMap("""
                select r.* from telemetry_readings r join devices d on d.id = r.device_id
                where d.serial = 'SN-M' and channel = 'battery_v'""");
        assertEquals("missing", um.get("quality"));
        assertNull(um.get("value"));
        assertEquals(0, new java.math.BigDecimal("3.7").compareTo((java.math.BigDecimal) um.get("raw_value")));
        assertEquals("unit_mismatch", um.get("reject_reason"));
        assertEquals("mV", um.get("unit"));
        Map<String, Object> nv = jdbc.queryForMap("""
                select r.* from telemetry_readings r join devices d on d.id = r.device_id
                where d.serial = 'SN-M' and channel = 'soil_ec_ds_m'""");
        assertEquals("missing", nv.get("quality"));
        assertNull(nv.get("raw_value"));
        assertEquals("null_value", nv.get("reject_reason"));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from telemetry_readings r join devices d on d.id = r.device_id
                where d.serial = 'SN-M' and quality = 'measured'""", Integer.class));
    }

    /** Every kind of outcome in one batch: a resent reading counts as a duplicate, also when its twin is in the batch. */
    @Test
    void mixedBatch_countsAreExact() throws Exception {
        String key = device("SN-MIX", "SOIL_PROBE", true, "active");
        device("SN-MIX-OTHER", "SOIL_PROBE", true, "active");
        mvc.perform(ingest("SN-MIX", key, body(reading("SN-MIX", "soil_moisture_mm", T0, "100", "mm", 0))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accepted").value(1));

        String t1 = "2026-03-01T00:15:00Z", t2 = "2026-03-01T00:30:00Z";
        mvc.perform(ingest("SN-MIX", key, body(
                        reading("SN-MIX", "soil_moisture_mm", t1, "110", "mm", 0),           // 0 stored
                        reading("SN-MIX", "soil_moisture_mm", T0, "999", "mm", 0),           // 1 stored earlier: duplicate, and out of range
                        reading("SN-MIX", "soil_moisture_mm", t1, "111", "mm", 0),           // 2 duplicate of 0
                        reading("SN-MIX", "soil_moisture_mm", t1, "112", "mm", 1),           // 3 other seq: stored
                        reading("SN-MIX", "soil_moisture_mm", t2, "900", "mm", 0),           // 4 stored missing
                        reading("SN-MIX", "soil_moisture_mm", t2, "120", "mm", 0),           // 5 duplicate of 4, valid value or not
                        reading("SN-MIX-OTHER", "soil_moisture_mm", t2, "120", "mm", 0),     // 6 not stored
                        reading("SN-MIX", "rain_mm", t2, "1", "mm", 0),                      // 7 not stored
                        reading("SN-MIX", "battery_v", t2, "null", "V", 0),                  // 8 stored missing
                        reading("SN-MIX", "battery_v", "2026-03-01T07:30:00+07:00", "3.9", "V", 0))))   // 9 same instant as 8
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(4))
                .andExpect(jsonPath("$.duplicates").value(4))
                .andExpect(jsonPath("$.rejected[*].index").value(org.hamcrest.Matchers.contains(1, 4, 6, 7, 8)))
                .andExpect(jsonPath("$.rejected[*].reason").value(org.hamcrest.Matchers.contains(
                        "out_of_range", "out_of_range", "device_mismatch", "unknown_channel", "null_value")));

        assertEquals(5, rows("SN-MIX"));
        assertEquals(0, rows("SN-MIX-OTHER"));
        // the first of two twins wins, in batch order
        assertEquals(List.of("soil_moisture_mm 0 100 100", "soil_moisture_mm 0 110 110", "soil_moisture_mm 1 112 112",
                        "battery_v 0 - -", "soil_moisture_mm 0 - 900"),
                jdbc.queryForList("""
                        select r.channel || ' ' || r.seq || ' ' || coalesce(r.value::text, '-') || ' ' || coalesce(r.raw_value::text, '-')
                        from telemetry_readings r join devices d on d.id = r.device_id
                        where d.serial = 'SN-MIX' order by r.ts, r.channel, r.seq""", String.class));
    }

    @Test
    void futureTimestamp_isStoredMissing() throws Exception {
        String key = device("SN-F", "SOIL_PROBE", true, "active");
        String future = Instant.now().plus(10, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS).toString();
        String nearFuture = Instant.now().plus(2, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS).toString();
        mvc.perform(ingest("SN-F", key, body(
                        reading("SN-F", "soil_moisture_mm", future, "120", "mm", 0),
                        reading("SN-F", "soil_moisture_mm", nearFuture, "121", "mm", 0))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(2))
                .andExpect(jsonPath("$.rejected.length()").value(1))
                .andExpect(jsonPath("$.rejected[0].index").value(0))
                .andExpect(jsonPath("$.rejected[0].reason").value("future_timestamp"));
        Map<String, Object> r = jdbc.queryForMap("""
                select r.* from telemetry_readings r join devices d on d.id = r.device_id
                where d.serial = 'SN-F' and ts = ?::timestamptz""", future);
        assertEquals("missing", r.get("quality"));
        assertNull(r.get("value"));
        assertEquals(0, new java.math.BigDecimal("120").compareTo((java.math.BigDecimal) r.get("raw_value")));
        assertEquals("future_timestamp", r.get("reject_reason"));
        assertEquals("measured", jdbc.queryForObject("""
                select r.quality from telemetry_readings r join devices d on d.id = r.device_id
                where d.serial = 'SN-F' and ts = ?::timestamptz""", String.class, nearFuture));
    }

    @Test
    void foreignSerialInBody_isRejectedNotStored() throws Exception {
        String key = device("SN-G", "SOIL_PROBE", true, "active");
        device("SN-OTHER", "SOIL_PROBE", true, "active");
        mvc.perform(ingest("SN-G", key, body(
                        reading("SN-OTHER", "soil_moisture_mm", T0, "120", "mm", 0),
                        reading("SN-G", "rain_mm", T0, "3", "mm", 0),                  // not a soil probe channel
                        reading("SN-G", "soil_moisture_mm", T0, "120", "mm", 0))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(1))
                .andExpect(jsonPath("$.rejected.length()").value(2))
                .andExpect(jsonPath("$.rejected[0].index").value(0))
                .andExpect(jsonPath("$.rejected[0].reason").value("device_mismatch"))
                .andExpect(jsonPath("$.rejected[1].index").value(1))
                .andExpect(jsonPath("$.rejected[1].reason").value("unknown_channel"));
        assertEquals(0, rows("SN-OTHER"));
        assertEquals(1, rows("SN-G"));
        assertEquals(0, jdbc.queryForObject("select count(*) from telemetry_readings where channel = 'rain_mm' and farm_id = ?",
                Integer.class, farm.getId()));
    }

    @Test
    void resentBatch_isIdempotent() throws Exception {
        String key = device("SN-I", "SOIL_PROBE", true, "active");
        String b = body(
                reading("SN-I", "soil_moisture_mm", T0, "120", "mm", 0),
                reading("SN-I", "soil_moisture_mm", T0, "122", "mm", 1),
                reading("SN-I", "battery_v", T0, "3.9", "V", 0));
        mvc.perform(ingest("SN-I", key, b)).andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(3)).andExpect(jsonPath("$.duplicates").value(0));
        assertEquals(3, rows("SN-I"));
        mvc.perform(ingest("SN-I", key, b)).andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(0)).andExpect(jsonPath("$.duplicates").value(3));
        assertEquals(3, rows("SN-I"));
        assertEquals(0, new java.math.BigDecimal("242").compareTo(jdbc.queryForObject("""
                select sum(value) from telemetry_readings r join devices d on d.id = r.device_id
                where d.serial = 'SN-I' and channel = 'soil_moisture_mm'""", java.math.BigDecimal.class)));
    }

    @Test
    void batchLimits() throws Exception {
        String key = device("SN-L", "FLOW_METER", true, "active");
        mvc.perform(ingest("SN-L", key, body())).andExpect(status().isBadRequest());
        mvc.perform(ingest("SN-L", key, "{}")).andExpect(status().isBadRequest());
        List<String> many = new ArrayList<>();
        Instant t = Instant.parse(T0);
        for (int i = 0; i < 1001; i++) many.add(reading("SN-L", "flow_l_min", t.plusSeconds(60L * i).toString(), "10", "L/min", 0));
        mvc.perform(ingest("SN-L", key, body(many.toArray(String[]::new)))).andExpect(status().isBadRequest());
        assertEquals(0, rows("SN-L"));
        mvc.perform(ingest("SN-L", key, body(many.subList(0, 1000).toArray(String[]::new))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accepted").value(1000));
    }

    @Test
    void badCredentials_withMalformedJson_is401_bodyNeverParsed() throws Exception {
        device("SN-X", "SOIL_PROBE", true, "active");
        String expected = mvc.perform(ingest("SN-X", DeviceKeys.generate(), body(reading("SN-X", "soil_moisture_mm", T0, "1", "mm", 0))))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        String malformed = mvc.perform(ingest("SN-X", DeviceKeys.generate(), "{\"readings\":[ not json"))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        String noHeaders = mvc.perform(ingest(null, null, "{\"readings\":[ not json"))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        assertEquals(withoutRequestId(expected), withoutRequestId(malformed));
        assertEquals(withoutRequestId(expected), withoutRequestId(noHeaders));
    }

    @Test
    void malformedJson_withValidCredentials_is400() throws Exception {
        String key = device("SN-Y", "SOIL_PROBE", true, "active");
        mvc.perform(ingest("SN-Y", key, "{\"readings\":[ not json")).andExpect(status().isBadRequest());
    }

    @Test
    void bodyOver2MB_is413() throws Exception {
        String key = device("SN-BIG", "SOIL_PROBE", true, "active");
        String big = "{\"pad\":\"" + "x".repeat((int) IngestBodyLimitFilter.MAX_BYTES) + "\",\"readings\":[]}";
        mvc.perform(ingest("SN-BIG", key, big)).andExpect(status().isPayloadTooLarge());
        assertEquals(0, rows("SN-BIG"));
    }

    @Test
    void userJwt_isNotAcceptedForIngest() throws Exception {
        device("SN-J", "SOIL_PROBE", true, "active");
        mvc.perform(post("/api/v1/ingest").with(jwt().jwt(j -> j.subject(UUID.randomUUID().toString())
                                .audience(List.of("authenticated"))))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(reading("SN-J", "soil_moisture_mm", T0, "120", "mm", 0))))
                .andExpect(status().isUnauthorized());
        mvc.perform(ingest(null, null, body(reading("SN-J", "soil_moisture_mm", T0, "120", "mm", 0))))
                .andExpect(status().isUnauthorized());
        assertEquals(0, rows("SN-J"));
    }
}
