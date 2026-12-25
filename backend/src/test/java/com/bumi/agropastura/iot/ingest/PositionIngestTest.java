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

/** POST /api/v1/ingest/positions: device-key auth, per-fix validation, idempotent inserts. */
@SpringBootTest(properties = "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class PositionIngestTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @org.springframework.boot.test.mock.mockito.MockBean com.bumi.agropastura.iot.PaddockAlarmService alarm;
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

    private static String fix(String serial, String ts, String lat, String lon, String accuracy) {
        return "{\"deviceSerial\":\"" + serial + "\",\"ts\":" + (ts == null ? "null" : "\"" + ts + "\"")
                + ",\"lat\":" + lat + ",\"lon\":" + lon + ",\"accuracyM\":" + accuracy + "}";
    }

    private static String body(String... fixes) {
        return "{\"positions\":[" + String.join(",", fixes) + "]}";
    }

    private static MockHttpServletRequestBuilder send(String serial, String key, String body) {
        MockHttpServletRequestBuilder b = post("/api/v1/ingest/positions").contentType(MediaType.APPLICATION_JSON).content(body);
        if (serial != null) b.header("X-Device-Serial", serial);
        if (key != null) b.header("X-Device-Key", key);
        return b;
    }

    private int rows() {
        return jdbc.queryForObject("select count(*) from device_positions where farm_id = ?", Integer.class, farm.getId());
    }

    @Test
    void storedOnce_thenDuplicates() throws Exception {
        String key = device("COL-1", "ANIMAL_COLLAR", true, "active");
        String b = body(fix("COL-1", T0, "-6.2", "106.8", "4"), fix("COL-1", "2026-03-01T00:01:00Z", "-6.2", "106.8", "null"));
        mvc.perform(send("COL-1", key, b)).andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(2)).andExpect(jsonPath("$.duplicates").value(0));
        mvc.perform(send("COL-1", key, b)).andExpect(jsonPath("$.accepted").value(0)).andExpect(jsonPath("$.duplicates").value(2));
        assertEquals(2, rows());
        assertEquals("simulated", jdbc.queryForObject("select distinct source from device_positions where farm_id = ?",
                String.class, farm.getId()));
    }

    @Test
    void badFixesAreRejectedAndNotStored() throws Exception {
        String key = device("COL-2", "ANIMAL_COLLAR", true, "active");
        String b = body(fix("OTHER", T0, "-6.2", "106.8", "4"), fix("COL-2", null, "-6.2", "106.8", "4"),
                fix("COL-2", T0, "null", "106.8", "4"), fix("COL-2", T0, "91", "106.8", "4"),
                fix("COL-2", T0, "-6.2", "181", "4"), fix("COL-2", T0, "-6.2", "106.8", "-1"),
                fix("COL-2", "2099-01-01T00:00:00Z", "-6.2", "106.8", "4"));
        String[] reasons = {"device_mismatch", "missing_timestamp", "missing_position", "out_of_range", "out_of_range",
                "out_of_range", "future_timestamp"};
        var result = mvc.perform(send("COL-2", key, b)).andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(0)).andExpect(jsonPath("$.rejected.length()").value(reasons.length));
        for (int i = 0; i < reasons.length; i++) result.andExpect(jsonPath("$.rejected[" + i + "].reason").value(reasons[i]));
        assertEquals(0, rows());
    }

    @Test
    void aFailingAlarmDoesNotLoseTheFixes() throws Exception {
        String key = device("COL-6", "ANIMAL_COLLAR", true, "active");
        org.mockito.Mockito.doThrow(new IllegalStateException("boom")).when(alarm)
                .evaluate(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        mvc.perform(send("COL-6", key, body(fix("COL-6", T0, "-6.2", "106.8", "4"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accepted").value(1));
        org.mockito.Mockito.verify(alarm).evaluate(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        assertEquals(1, rows());
    }

    @Test
    void onlyTrackersMaySendPositions() throws Exception {
        String key = device("SOIL-1", "SOIL_PROBE", true, "active");
        mvc.perform(send("SOIL-1", key, body(fix("SOIL-1", T0, "-6.2", "106.8", "4"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rejected[0].reason").value("not_a_tracker"));
        assertEquals(0, rows());
    }

    @Test
    void missingOrWrongKeyIs401() throws Exception {
        device("COL-3", "ANIMAL_COLLAR", true, "active");
        String b = body(fix("COL-3", T0, "-6.2", "106.8", "4"));
        mvc.perform(send(null, null, b)).andExpect(status().isUnauthorized());
        mvc.perform(send("COL-3", DeviceKeys.generate(), b)).andExpect(status().isUnauthorized());
        assertEquals(0, rows());
    }

    @Test
    void bodyOverTheCapIs413() throws Exception {
        String key = device("COL-4", "ANIMAL_COLLAR", true, "active");
        String b = "{\"pad\":\"" + "x".repeat((int) IngestBodyLimitFilter.MAX_BYTES) + "\"}";
        mvc.perform(send("COL-4", key, b)).andExpect(status().isPayloadTooLarge());
    }

    @Test
    void emptyOrOversizeBatchIs400() throws Exception {
        String key = device("COL-5", "ANIMAL_COLLAR", true, "active");
        mvc.perform(send("COL-5", key, body())).andExpect(status().isBadRequest());
        String[] many = new String[5001];
        java.util.Arrays.fill(many, fix("COL-5", T0, "-6.2", "106.8", "4"));
        mvc.perform(send("COL-5", key, body(many))).andExpect(status().isBadRequest());
    }
}
