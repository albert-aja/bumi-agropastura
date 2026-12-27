package com.bumi.agropastura.aquaculture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
class AquacultureAlertTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BASE = "/api/v1/farms/" + FARM + "/aquaculture";
    static final String OWNER = "b0000000-0000-0000-0000-000000000001";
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

    @BeforeEach
    void enable() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key = 'aquaculture'", ORG);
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

    String createUnit() throws Exception {
        var r = postAs(SUPERVISOR, BASE + "/water-units",
                "{'code':'U-" + suffix() + "','name':'Pond','unitType':'earthen_pond','waterType':'freshwater','volumeM3':100}",
                null).andExpect(status().isCreated());
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    String versionWithDoMin(String code, double doMin) {
        UUID profileId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        String uniqueCode = code + "_" + suffix();
        jdbc.update("insert into aqua_profiles (id, organization_id, code, name, commodity_group, uses_feed)"
                        + " values (?, ?::uuid, ?, ?, 'finfish_fresh_brackish', true)",
                profileId, ORG, uniqueCode, uniqueCode);
        jdbc.update("insert into aqua_profile_versions (id, aqua_profile_id, version_no, effective_from, do_min_mg_l)"
                        + " values (?, ?, 1, ?, ?)",
                versionId, profileId, java.sql.Date.valueOf(START), BigDecimal.valueOf(doMin));
        return versionId.toString();
    }

    String globalVersionId(String code) {
        return jdbc.queryForObject(
                "select v.id::text from aqua_profile_versions v join aqua_profiles p on p.id = v.aqua_profile_id"
                        + " where p.code = ? and p.organization_id is null order by v.version_no desc limit 1",
                String.class, code);
    }

    String createCohort(String unitId, String versionId, String mode, String slot) throws Exception {
        var r = postAs(SUPERVISOR, BASE + "/cohorts",
                "{'code':'C-" + suffix() + "','waterUnitId':'" + unitId + "','profileVersionId':'" + versionId
                        + "','status':'active','cultureMode':'" + mode + "','subSlotKey':'" + slot
                        + "','startDate':'" + START + "'}",
                null).andExpect(status().isCreated());
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    void addReading(String unitId, OffsetDateTime at, String extra) throws Exception {
        postAs(OPERATOR, BASE + "/water-units/" + unitId + "/water-quality",
                "{'readingAt':'" + at + "'," + extra + "}", UUID.randomUUID().toString())
                .andExpect(status().isCreated());
    }

    List<Map<String, Object>> alertsFor(String unitId, String metric, String statusFilter) {
        String key = FARM + ":" + WaterLimitAlerts.CODE + ":" + unitId + ":" + metric;
        if (statusFilter == null) {
            return jdbc.queryForList("select status, occurrence_count, (details->>'value')::numeric as val,"
                    + " (details->>'min')::numeric as min_v from anomaly_alerts where dedup_key = ?", key);
        }
        return jdbc.queryForList("select status, occurrence_count, (details->>'value')::numeric as val,"
                + " (details->>'min')::numeric as min_v from anomaly_alerts where dedup_key = ? and status = ?",
                key, statusFilter);
    }

    @Test
    void lowOxygen_opensOneAlert() throws Exception {
        String u = createUnit();
        createCohort(u, versionWithDoMin("CAT", 4.0), "monoculture", "default");
        addReading(u, OffsetDateTime.now().minusMinutes(10), "'doMgL':3.0,'source':'manual'");

        var rows = alertsFor(u, "do_mg_l", "OPEN");
        assertEquals(1, rows.size());
        assertEquals(0, new BigDecimal("3.0").compareTo((BigDecimal) rows.get(0).get("val")));
        assertEquals(0, new BigDecimal("4").compareTo((BigDecimal) rows.get(0).get("min_v")));
    }

    @Test
    void secondLowReading_keepsOneAlert() throws Exception {
        String u = createUnit();
        createCohort(u, versionWithDoMin("CAT", 4.0), "monoculture", "default");
        addReading(u, OffsetDateTime.now().minusMinutes(20), "'doMgL':3.0,'source':'manual'");
        addReading(u, OffsetDateTime.now().minusMinutes(5), "'doMgL':2.5,'source':'manual'");

        var rows = alertsFor(u, "do_mg_l", "OPEN");
        assertEquals(1, rows.size());
        assertEquals(2, ((Number) rows.get(0).get("occurrence_count")).intValue());
    }

    @Test
    void goodReading_resolves() throws Exception {
        String u = createUnit();
        createCohort(u, versionWithDoMin("CAT", 4.0), "monoculture", "default");
        addReading(u, OffsetDateTime.now().minusMinutes(20), "'doMgL':3.0,'source':'manual'");
        assertEquals(1, alertsFor(u, "do_mg_l", "OPEN").size());

        addReading(u, OffsetDateTime.now().minusMinutes(5), "'doMgL':5.0,'source':'manual'");
        assertEquals(0, alertsFor(u, "do_mg_l", "OPEN").size());
        assertEquals(1, alertsFor(u, "do_mg_l", "RESOLVED").size());
    }

    @Test
    void readingWithoutOxygen_keepsAlertOpen() throws Exception {
        String u = createUnit();
        createCohort(u, versionWithDoMin("CAT", 4.0), "monoculture", "default");
        addReading(u, OffsetDateTime.now().minusMinutes(20), "'doMgL':3.0,'source':'manual'");
        addReading(u, OffsetDateTime.now().minusMinutes(5), "'ph':7.2,'source':'manual'");

        assertEquals(1, alertsFor(u, "do_mg_l", "OPEN").size());
    }

    @Test
    void valueEqualToLimit_isFine() throws Exception {
        String u = createUnit();
        createCohort(u, versionWithDoMin("CAT", 4.0), "monoculture", "default");
        addReading(u, OffsetDateTime.now().minusMinutes(10), "'doMgL':4.0,'source':'manual'");

        assertEquals(0, alertsFor(u, "do_mg_l", null).size());
    }

    @Test
    void noLimit_noAlert() throws Exception {
        String u = createUnit();
        createCohort(u, globalVersionId("CATFISH"), "monoculture", "default");
        addReading(u, OffsetDateTime.now().minusMinutes(10), "'doMgL':0.5,'source':'manual'");

        assertEquals(0, alertsFor(u, "do_mg_l", null).size());
    }

    @Test
    void lateOldBadReading_doesNotAlert() throws Exception {
        String u = createUnit();
        createCohort(u, versionWithDoMin("CAT", 4.0), "monoculture", "default");
        addReading(u, OffsetDateTime.now().minusMinutes(10), "'doMgL':5.5,'source':'manual'");
        addReading(u, OffsetDateTime.now().minusDays(3), "'doMgL':1.5,'source':'manual'");

        assertEquals(0, alertsFor(u, "do_mg_l", null).size());
    }

    @Test
    void correctedReading_isJudgedByNewRevision() throws Exception {
        String u = createUnit();
        createCohort(u, versionWithDoMin("CAT", 4.0), "monoculture", "default");
        OffsetDateTime at = OffsetDateTime.now().minusMinutes(10);
        addReading(u, at, "'doMgL':3.0,'source':'manual'");
        assertEquals(1, alertsFor(u, "do_mg_l", "OPEN").size());

        addReading(u, at, "'doMgL':6.0,'source':'manual'");
        assertEquals(0, alertsFor(u, "do_mg_l", "OPEN").size());
        assertEquals(1, alertsFor(u, "do_mg_l", "RESOLVED").size());
    }

    @Test
    void polyculture_usesStrictestBand() throws Exception {
        String u = createUnit();
        createCohort(u, versionWithDoMin("SP1", 3.0), "polyculture", "slot-a");
        createCohort(u, versionWithDoMin("SP2", 5.0), "polyculture", "slot-b");
        addReading(u, OffsetDateTime.now().minusMinutes(10), "'doMgL':4.0,'source':'manual'");

        var rows = alertsFor(u, "do_mg_l", "OPEN");
        assertEquals(1, rows.size());
        assertEquals(0, new BigDecimal("5").compareTo((BigDecimal) rows.get(0).get("min_v")));
    }

    @Test
    void closingLastCohort_resolves() throws Exception {
        String u = createUnit();
        String c = createCohort(u, versionWithDoMin("CAT", 4.0), "monoculture", "default");
        addReading(u, OffsetDateTime.now().minusMinutes(10), "'doMgL':3.0,'source':'manual'");
        assertEquals(1, alertsFor(u, "do_mg_l", "OPEN").size());

        mvc.perform(patch(BASE + "/cohorts/" + c + "/status")
                        .with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'status':'harvested'}")))
                .andExpect(status().isOk());

        assertEquals(0, alertsFor(u, "do_mg_l", "OPEN").size());
        assertEquals(1, alertsFor(u, "do_mg_l", "RESOLVED").size());
    }

    @Test
    void simulatedReading_doesNotAlert() throws Exception {
        String u = createUnit();
        createCohort(u, versionWithDoMin("CAT", 4.0), "monoculture", "default");
        addReading(u, OffsetDateTime.now().minusMinutes(10), "'doMgL':1.0,'source':'simulated'");

        assertEquals(0, alertsFor(u, "do_mg_l", null).size());
    }
}
