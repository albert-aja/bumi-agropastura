package com.bumi.agropastura;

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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Phase 4A: pre-harvest interval and late-recorded livestock withdrawal. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class ComplianceLocksTest {

    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String ALPHA = "/api/v1/farms/" + FARM;
    static final String BRAVO = "/api/v1/farms/c0000000-0000-0000-0000-000000000002";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final String ZONE = "e0000000-0000-0000-0000-000000000002";
    static final String HERD = "00000000-0000-0000-0012-000000000101";
    static final String BARN_2 = "00000000-0000-0000-0012-000000000003";
    static final String PRODUCE = ",\"product\":\"milk\",\"quantity\":12,\"uom\":\"l\"";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    @BeforeEach
    void farmClock() {
        jdbc.update("update farms set timezone = 'Asia/Jakarta' where id = ?::uuid", FARM);
    }

    // ------------------------------------------------------------ helpers

    private MockHttpServletRequestBuilder as(String user, MockHttpServletRequestBuilder b) {
        return b.with(jwt().jwt(j -> j.subject(user)));
    }

    private ResultActions send(String user, String url, String body, String... headers) throws Exception {
        MockHttpServletRequestBuilder b = post(url).contentType(MediaType.APPLICATION_JSON).content(body);
        for (int i = 0; i + 1 < headers.length; i += 2) b.header(headers[i], headers[i + 1]);
        return mvc.perform(as(user, b));
    }

    private ResultActions spray(String appliedAt, int phiDays, String... headers) throws Exception {
        return send(OPERATOR, ALPHA + "/zones/" + ZONE + "/treatments",
                "{\"productName\":\"Spray X\",\"appliedAt\":\"%s\",\"phiDays\":%d}".formatted(appliedAt, phiDays),
                headers);
    }

    private String sprayId(String appliedAt, int phiDays) throws Exception {
        String body = spray(appliedAt, phiDays).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asText();
    }

    private ResultActions harvest(String id, String observedAt, String... headers) throws Exception {
        return send(OPERATOR, ALPHA + "/harvest-reports",
                "{\"id\":\"%s\",\"zoneId\":\"%s\",\"quantity\":5,\"uom\":\"kg\",\"observedAt\":\"%s\"}"
                        .formatted(id, ZONE, observedAt), headers);
    }

    private static final String[] MOBILE = {"X-Client-Platform", "mobile"};

    private List<java.util.Map<String, Object>> alerts(String code) {
        return jdbc.queryForList("select id, dedup_key, severity, status, zone_id, details::text as details"
                + " from anomaly_alerts where code = ? and farm_id = ?::uuid order by dedup_key", code, FARM);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private String event(String group, String type, String day, String extra) throws Exception {
        String id = UUID.randomUUID().toString();
        send(OPERATOR, ALPHA + "/animal-groups/" + group + "/events",
                "{\"id\":\"%s\",\"type\":\"%s\",\"observedAt\":\"2026-04-%sT08:00:00Z\"%s}".formatted(id, type, day, extra))
                .andExpect(status().isCreated());
        return id;
    }

    private String treat(String day, int days) throws Exception {
        return event(HERD, "treatment", day, ",\"item\":\"Antibiotic X\",\"withdrawalDays\":" + days);
    }

    private String newHerd(String code) throws Exception {
        String body = send(SUPERVISOR, ALPHA + "/animal-groups",
                "{\"code\":\"%s\",\"name\":\"%s\",\"species\":\"cattle\",\"penId\":\"%s\",\"initialHead\":0}"
                        .formatted(code, code, BARN_2)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asText();
    }

    private void move(String from, String to, int heads, String day) throws Exception {
        send(SUPERVISOR, ALPHA + "/livestock/movements",
                "{\"fromGroupId\":\"%s\",\"toGroupId\":\"%s\",\"heads\":%d,\"eventDate\":\"2026-04-%s\"}"
                        .formatted(from, to, heads, day)).andExpect(status().isCreated());
    }

    private void headEvent(String group, String type, String day) throws Exception {
        send(SUPERVISOR, ALPHA + "/livestock/head-events",
                "{\"groupId\":\"%s\",\"eventType\":\"%s\",\"heads\":1,\"eventDate\":\"2026-04-%s\",\"reason\":\"test\"}"
                        .formatted(group, type, day)).andExpect(status().isCreated());
    }

    private void saleEvent(String group, String day) {
        jdbc.update("insert into livestock_events (id, farm_id, group_id, event_type, head, observed_at, recorded_by)"
                        + " values (gen_random_uuid(), ?::uuid, ?::uuid, 'sale', 1, ?::timestamptz, ?::uuid)",
                FARM, group, "2026-04-" + day + "T05:00:00Z", SUPERVISOR);
    }

    // ------------------------------------------------------------ crop PHI

    @Test
    void interactiveHarvest_isRefusedInsideThePhi_andAllowedAfterIt() throws Exception {
        String treatment = sprayId("2026-04-01T03:00:00Z", 14);
        harvest(UUID.randomUUID().toString(), "2026-04-05T03:00:00Z")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PHI_HOLD_ACTIVE"))
                .andExpect(jsonPath("$.phiUntilDate").value("2026-04-15"))
                .andExpect(jsonPath("$.treatmentId").value(treatment));
        harvest(UUID.randomUUID().toString(), "2026-04-15T03:00:00Z").andExpect(status().isConflict());
        harvest(UUID.randomUUID().toString(), "2026-04-16T03:00:00Z").andExpect(status().isCreated());
        assertEquals(0, count("select count(*) from compliance_conflicts where farm_id = ?::uuid", FARM));
    }

    @Test
    void phiDates_followTheFarmCalendar_notUtc() throws Exception {
        // 20:00 UTC on 1 April is already 2 April in Jakarta
        spray("2026-04-01T20:00:00Z", 1).andExpect(status().isCreated())
                .andExpect(jsonPath("$.appliedDate").value("2026-04-02"))
                .andExpect(jsonPath("$.phiUntilDate").value("2026-04-03"));
        harvest(UUID.randomUUID().toString(), "2026-04-03T18:00:00Z").andExpect(status().isCreated());
        harvest(UUID.randomUUID().toString(), "2026-04-01T18:00:00Z").andExpect(status().isConflict());
    }

    @Test
    void mobileHarvest_insideThePhi_isKeptAndHeld() throws Exception {
        String treatment = sprayId("2026-04-01T03:00:00Z", 14);
        String id = UUID.randomUUID().toString();
        harvest(id, "2026-04-05T03:00:00Z", MOBILE).andExpect(status().isCreated());
        harvest(id, "2026-04-05T03:00:00Z", MOBILE).andExpect(status().isCreated());

        assertEquals(1, count("select count(*) from harvest_reports where id = ?::uuid", id));
        assertEquals(1, count("select count(*) from compliance_conflicts where harvest_report_id = ?::uuid", id));
        var raised = alerts("PHI_CONFLICT_ON_HARVEST");
        assertEquals(1, raised.size());
        assertEquals("zone:" + ZONE + ":PHI_CONFLICT_ON_HARVEST:" + treatment, raised.get(0).get("dedup_key"));
        assertEquals("CRITICAL", raised.get(0).get("severity"));
        assertTrue(raised.get(0).get("details").toString().contains(id));
    }

    @Test
    void lateSpray_flagsHarvestsAlreadyRecorded_withoutTouchingThem() throws Exception {
        String first = UUID.randomUUID().toString();
        String second = UUID.randomUUID().toString();
        harvest(first, "2026-04-05T03:00:00Z").andExpect(status().isCreated());
        harvest(second, "2026-04-20T03:00:00Z").andExpect(status().isCreated());

        String treatment = sprayId("2026-04-01T03:00:00Z", 14);

        var raised = alerts("RETROACTIVE_PHI_CONFLICT");
        assertEquals(1, raised.size());
        assertEquals("zone:" + ZONE + ":RETROACTIVE_PHI_CONFLICT:" + treatment, raised.get(0).get("dedup_key"));
        String details = raised.get(0).get("details").toString();
        assertTrue(details.contains(first));
        assertFalse(details.contains(second));
        assertTrue(details.contains("2026-04-15"));
        assertEquals(2, count("select count(*) from harvest_reports where id in (?::uuid, ?::uuid)", first, second));
    }

    @Test
    void twoSprays_makeTwoAlerts() throws Exception {
        harvest(UUID.randomUUID().toString(), "2026-04-05T03:00:00Z").andExpect(status().isCreated());
        sprayId("2026-04-01T03:00:00Z", 14);
        sprayId("2026-04-02T03:00:00Z", 7);
        assertEquals(2, alerts("RETROACTIVE_PHI_CONFLICT").size());
    }

    @Test
    void sameIdempotencyKey_recordsOneTreatment() throws Exception {
        spray("2026-04-01T03:00:00Z", 3, "Idempotency-Key", "spray-1").andExpect(status().isCreated());
        spray("2026-04-01T03:00:00Z", 3, "Idempotency-Key", "spray-1").andExpect(status().isCreated());
        assertEquals(1, count("select count(*) from crop_treatments where farm_id = ?::uuid", FARM));
    }

    @Test
    void treatmentList_saysWhetherAHoldIsActive() throws Exception {
        String url = ALPHA + "/zones/" + ZONE + "/treatments";
        sprayId("2026-04-01T03:00:00Z", 3);
        mvc.perform(as(OPERATOR, get(url))).andExpect(status().isOk())
                .andExpect(jsonPath("$.activePhiUntilDate").doesNotExist())
                .andExpect(jsonPath("$.treatments[0].productName").value("Spray X"));
        String now = java.time.Instant.now().minusSeconds(60).toString();
        sprayId(now, 5);
        String until = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Jakarta")).plusDays(5).toString();
        mvc.perform(as(OPERATOR, get(url))).andExpect(status().isOk());
        String listed = mvc.perform(as(OPERATOR, get(ALPHA + "/zones"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(listed.contains("\"activePhiUntilDate\":\"" + until + "\"")
                || listed.contains("\"activePhiUntilDate\":\"" + java.time.LocalDate.parse(until).minusDays(1) + "\""), listed);
    }

    @Test
    void treatment_needsPhiDays_andStaysInsideTheFarm() throws Exception {
        String url = ALPHA + "/zones/" + ZONE + "/treatments";
        send(OPERATOR, url, "{\"productName\":\"Spray X\",\"appliedAt\":\"2026-04-01T03:00:00Z\"}")
                .andExpect(status().isUnprocessableEntity());
        send(OPERATOR, url, "{\"productName\":\"Spray X\",\"appliedAt\":\"2026-04-01T03:00:00Z\",\"phiDays\":-1}")
                .andExpect(status().isBadRequest());
        send(OPERATOR, BRAVO + "/zones/" + ZONE + "/treatments",
                "{\"productName\":\"Spray X\",\"appliedAt\":\"2026-04-01T03:00:00Z\",\"phiDays\":1}")
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------ manual-only closing

    @Test
    void complianceAlerts_closeOnlyByASupervisorWithAReason() throws Exception {
        sprayId("2026-04-01T03:00:00Z", 14);
        harvest(UUID.randomUUID().toString(), "2026-04-05T03:00:00Z", MOBILE).andExpect(status().isCreated());
        Object id = alerts("PHI_CONFLICT_ON_HARVEST").get(0).get("id");
        String url = ALPHA + "/alerts/" + id + "/resolve";

        send(OPERATOR, url, "{\"reason\":\"lot destroyed\"}").andExpect(status().isForbidden());
        send(SUPERVISOR, url, "{\"reason\":\"  \"}").andExpect(status().isBadRequest());
        send(SUPERVISOR, url, "{\"reason\":\"lot destroyed\"}").andExpect(status().isOk());
    }

    @Test
    void databaseRefusesASystemClose() throws Exception {
        sprayId("2026-04-01T03:00:00Z", 14);
        harvest(UUID.randomUUID().toString(), "2026-04-05T03:00:00Z", MOBILE).andExpect(status().isCreated());
        Object id = alerts("PHI_CONFLICT_ON_HARVEST").get(0).get("id");
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "insert into alert_transitions (alert_id, from_status, to_status, actor_type, reason)"
                        + " values (?, 'OPEN', 'RESOLVED', 'system', 'condition cleared')", id));
    }

    // ------------------------------------------------------------ livestock withdrawal

    @Test
    void lateTreatment_flagsOutputSaleCullAndMovedHeads_keepingEveryEvent() throws Exception {
        String calves = newHerd("CALVES");
        String milk = event(HERD, "output", "03", PRODUCE);
        saleEvent(HERD, "03");
        headEvent(HERD, "cull", "04");
        move(HERD, calves, 3, "02");
        String calfMilk = event(calves, "output", "04", PRODUCE);
        saleEvent(calves, "05");
        String later = event(calves, "output", "20", PRODUCE);
        int before = count("select count(*) from livestock_events where farm_id = ?::uuid", FARM);

        String treatment = treat("01", 7);

        var raised = alerts("RETROACTIVE_WITHDRAWAL_CONFLICT");
        assertEquals(1, raised.size());
        assertEquals("herd:" + HERD + ":RETROACTIVE_WITHDRAWAL_CONFLICT:" + treatment, raised.get(0).get("dedup_key"));
        assertEquals("CRITICAL", raised.get(0).get("severity"));
        assertNull(raised.get(0).get("zone_id"));
        var details = json.readTree(raised.get(0).get("details").toString());
        assertEquals("2026-04-08", details.get("withdrawalUntilDate").asText());
        assertEquals(treatment, details.get("treatmentId").asText());
        String events = details.get("eventIds").toString();
        assertTrue(events.contains(milk) && events.contains(calfMilk));
        assertFalse(events.contains(later));
        // milk, sale, cull, transfer out; on the calf herd milk and sale
        assertEquals(6, details.get("eventIds").size());
        assertEquals("[\"" + calves + "\"]", details.get("downstreamGroupIds").toString());
        assertEquals(before + 1, count("select count(*) from livestock_events where farm_id = ?::uuid", FARM));
    }

    @Test
    void lateTreatment_followsHeadsThroughASecondMove() throws Exception {
        String calves = newHerd("CALVES");
        String heifers = newHerd("HEIFERS");
        move(HERD, calves, 3, "02");
        move(calves, heifers, 2, "03");
        String milk = event(heifers, "output", "04", PRODUCE);

        treat("01", 7);

        var details = json.readTree(alerts("RETROACTIVE_WITHDRAWAL_CONFLICT").get(0).get("details").toString());
        assertTrue(details.get("eventIds").toString().contains(milk));
        assertEquals(2, details.get("downstreamGroupIds").size());
    }

    @Test
    void outputRecordedLaterOnTheReceivingHerd_isFlaggedToo() throws Exception {
        String calves = newHerd("CALVES");
        move(HERD, calves, 3, "02");
        treat("01", 7);
        String milk = event(calves, "output", "04", PRODUCE);

        var raised = alerts("RETROACTIVE_WITHDRAWAL_CONFLICT");
        assertEquals(1, raised.size());
        assertTrue(raised.get(0).get("details").toString().contains(milk));
    }

    @Test
    void twoTreatments_makeTwoAlerts_andCleanHistoryMakesNone() throws Exception {
        treat("20", 3);
        assertEquals(0, alerts("RETROACTIVE_WITHDRAWAL_CONFLICT").size());
        event(HERD, "output", "03", PRODUCE);
        treat("01", 5);
        treat("02", 5);
        assertEquals(2, alerts("RETROACTIVE_WITHDRAWAL_CONFLICT").size());
    }
}
