package com.bumi.agropastura.aquaculture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class AquacultureProbeTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BASE = "/api/v1/farms/" + FARM + "/aquaculture";
    static final String MANAGER = "b0000000-0000-0000-0000-000000000002";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Jakarta"));
    static final LocalDate START = TODAY.minusDays(10);

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ProbeReadings probeReadings;

    @BeforeEach
    void enable() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key in ('aquaculture', 'water_iot')", ORG);
    }

    static String json(String body) {
        return body.replace('\'', '"');
    }

    static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    ResultActions postAs(String user, String url, String body, String key) throws Exception {
        var req = post(url).with(jwt().jwt(j -> j.subject(user))).contentType(MediaType.APPLICATION_JSON);
        if (body != null) req.content(json(body));
        if (key != null) req.header("Idempotency-Key", key);
        return mvc.perform(req);
    }

    UUID createUnit(String farmId) throws Exception {
        var r = postAs(SUPERVISOR, "/api/v1/farms/" + farmId + "/aquaculture/water-units",
                "{'code':'U-" + suffix() + "','name':'Pond','unitType':'earthen_pond','waterType':'freshwater','volumeM3':100}",
                null).andExpect(status().isCreated());
        return UUID.fromString(JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id"));
    }

    void upsertFeature(UUID unitId, OffsetDateTime hourStart, String channel, BigDecimal mean) {
        Timestamp start = Timestamp.from(hourStart.toInstant());
        Timestamp end = Timestamp.from(hourStart.plusHours(1).toInstant());
        jdbc.update("update telemetry_features set is_current = false"
                        + " where farm_id = ?::uuid and subject_type = 'water_unit' and subject_id = ?"
                        + " and channel = ? and period_type = 'hour' and period_start = ? and is_current",
                FARM, unitId, channel, start);
        Integer last = jdbc.queryForObject(
                "select max(revision) from telemetry_features where farm_id = ?::uuid and subject_type = 'water_unit'"
                        + " and subject_id = ? and channel = ? and period_type = 'hour' and period_start = ?",
                Integer.class, FARM, unitId, channel, start);
        jdbc.update("insert into telemetry_features (farm_id, subject_type, subject_id, channel, period_type,"
                        + " period_start, period_end, revision, is_current, mean_value, sample_count, quality)"
                        + " values (?::uuid, 'water_unit', ?, ?, 'hour', ?, ?, ?, true, ?, 4, 'measured')",
                FARM, unitId, channel, start, end, last == null ? 1 : last + 1, mean);
    }

    UUID createWaterQualityDevice() {
        UUID dtv = jdbc.queryForObject(
                "select v.id from device_type_versions v join device_types t on t.id = v.device_type_id"
                        + " where t.code = 'WATER_QUALITY' order by v.version desc limit 1", UUID.class);
        UUID deviceId = UUID.randomUUID();
        jdbc.update("insert into devices (id, farm_id, device_type_version_id, serial, name, key_hash, is_simulated, status)"
                        + " values (?, ?::uuid, ?, ?, 'Probe', 'hash', false, 'active')",
                deviceId, FARM, dtv, "WQ-" + suffix());
        return deviceId;
    }

    @Test
    void hour_becomesOneReading() throws Exception {
        UUID u = createUnit(FARM);
        OffsetDateTime hour = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.HOURS).minusHours(1);
        upsertFeature(u, hour, "do_mg_l", new BigDecimal("5.0"));

        probeReadings.fromHour(UUID.fromString(FARM), u, hour);

        var row = jdbc.queryForMap(
                "select do_mg_l, source, recorded_by, revision from water_quality_readings"
                        + " where water_unit_id = ? and reading_at = ? and is_current",
                u, Timestamp.from(hour.toInstant()));
        assertEquals(0, new BigDecimal("5.0").compareTo((BigDecimal) row.get("do_mg_l")));
        assertEquals("iot_sensor", row.get("source"));
        assertNull(row.get("recorded_by"));
        assertEquals(1, ((Number) row.get("revision")).intValue());
    }

    @Test
    void reaggregation_makesRevisionOnlyOnChange() throws Exception {
        UUID u = createUnit(FARM);
        OffsetDateTime hour = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.HOURS).minusHours(1);
        upsertFeature(u, hour, "do_mg_l", new BigDecimal("5.0"));
        probeReadings.fromHour(UUID.fromString(FARM), u, hour);

        // Same value: no new revision.
        probeReadings.fromHour(UUID.fromString(FARM), u, hour);
        Integer rev1 = jdbc.queryForObject(
                "select count(*) from water_quality_readings where water_unit_id = ? and reading_at = ?",
                Integer.class, u, Timestamp.from(hour.toInstant()));
        assertEquals(1, rev1);

        // Changed value: revision 2.
        upsertFeature(u, hour, "do_mg_l", new BigDecimal("6.2"));
        probeReadings.fromHour(UUID.fromString(FARM), u, hour);
        Integer rev2 = jdbc.queryForObject(
                "select count(*) from water_quality_readings where water_unit_id = ? and reading_at = ?",
                Integer.class, u, Timestamp.from(hour.toInstant()));
        assertEquals(2, rev2);
    }

    @Test
    void manualReadingAtSameTime_isKept() throws Exception {
        UUID u = createUnit(FARM);
        OffsetDateTime hour = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.HOURS).minusHours(1);
        postAs(OPERATOR, BASE + "/water-units/" + u + "/water-quality",
                "{'readingAt':'" + hour + "','doMgL':7.1,'source':'manual'}", UUID.randomUUID().toString())
                .andExpect(status().isCreated());

        upsertFeature(u, hour, "do_mg_l", new BigDecimal("4.2"));
        probeReadings.fromHour(UUID.fromString(FARM), u, hour);

        var row = jdbc.queryForMap(
                "select source, do_mg_l from water_quality_readings where water_unit_id = ? and reading_at = ? and is_current",
                u, Timestamp.from(hour.toInstant()));
        assertEquals("manual", row.get("source"));
        assertEquals(0, new BigDecimal("7.1").compareTo((BigDecimal) row.get("do_mg_l")));
    }

    @Test
    void missingChannel_staysNull() throws Exception {
        UUID u = createUnit(FARM);
        OffsetDateTime hour = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.HOURS).minusHours(1);
        upsertFeature(u, hour, "temp_c", new BigDecimal("28.5"));
        probeReadings.fromHour(UUID.fromString(FARM), u, hour);

        var row = jdbc.queryForMap(
                "select temp_c, do_mg_l, ph, salinity_psu, nh3_mg_l from water_quality_readings"
                        + " where water_unit_id = ? and reading_at = ? and is_current",
                u, Timestamp.from(hour.toInstant()));
        assertEquals(0, new BigDecimal("28.5").compareTo((BigDecimal) row.get("temp_c")));
        assertNull(row.get("do_mg_l"));
        assertNull(row.get("ph"));
        assertNull(row.get("salinity_psu"));
        assertNull(row.get("nh3_mg_l"));
    }

    @Test
    void lowOxygenFromProbe_opensAlert() throws Exception {
        UUID u = createUnit(FARM);
        UUID profileId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        String code = "PRB_" + suffix();
        jdbc.update("insert into aqua_profiles (id, organization_id, code, name, commodity_group, uses_feed)"
                + " values (?, ?::uuid, ?, ?, 'finfish_fresh_brackish', true)", profileId, ORG, code, code);
        jdbc.update("insert into aqua_profile_versions (id, aqua_profile_id, version_no, effective_from, do_min_mg_l)"
                + " values (?, ?, 1, ?, 4.0)", versionId, profileId, java.sql.Date.valueOf(START));
        postAs(SUPERVISOR, BASE + "/cohorts",
                "{'code':'C-" + suffix() + "','waterUnitId':'" + u + "','profileVersionId':'" + versionId
                        + "','status':'active','startDate':'" + START + "'}", null)
                .andExpect(status().isCreated());

        OffsetDateTime hour = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.HOURS).minusHours(1);
        upsertFeature(u, hour, "do_mg_l", new BigDecimal("2.5"));
        probeReadings.fromHour(UUID.fromString(FARM), u, hour);

        String dedupKey = FARM + ":" + WaterLimitAlerts.CODE + ":" + u + ":do_mg_l";
        Integer open = jdbc.queryForObject(
                "select count(*) from anomaly_alerts where dedup_key = ? and status = 'OPEN'",
                Integer.class, dedupKey);
        assertEquals(1, open);
    }

    @Test
    void probeOnUnitOfOtherFarm_isRefused() throws Exception {
        UUID otherOrg = UUID.randomUUID();
        UUID otherFarm = UUID.randomUUID();
        UUID otherOwner = UUID.randomUUID();
        jdbc.update("insert into auth.users (id) values (?)", otherOwner);
        jdbc.update("insert into organizations (id, name) values (?, 'Other')", otherOrg);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')",
                otherOrg, otherOwner);
        jdbc.update("insert into farms (id, organization_id, code, name, timezone) values (?, ?, ?, 'Other', 'Asia/Jakarta')",
                otherFarm, otherOrg, "OF-" + suffix());
        UUID otherUnit = UUID.randomUUID();
        jdbc.update("insert into water_units (id, farm_id, code, name, unit_type, water_type)"
                + " values (?, ?, ?, 'Other Pond', 'earthen_pond', 'freshwater')", otherUnit, otherFarm, "OU-" + suffix());

        UUID deviceId = createWaterQualityDevice();
        postAs(MANAGER, "/api/v1/farms/" + FARM + "/devices/" + deviceId + "/attachments",
                "{'targetType':'water_unit','targetId':'" + otherUnit + "','from':'"
                        + OffsetDateTime.now(ZoneOffset.UTC) + "'}", null)
                .andExpect(status().isForbidden());
    }

    @Test
    void manualReadingWithoutUser_isRefusedByDatabase() throws Exception {
        UUID u = createUnit(FARM);
        OffsetDateTime hour = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.HOURS).minusHours(1);
        assertThrows(DataAccessException.class, () ->
                jdbc.update("insert into water_quality_readings (farm_id, water_unit_id, reading_at,"
                                + " do_mg_l, source, quality, revision, recorded_by)"
                                + " values (?::uuid, ?, ?, 5.0, 'manual', 'measured', 1, null)",
                        FARM, u, Timestamp.from(hour.toInstant())));
    }
}
