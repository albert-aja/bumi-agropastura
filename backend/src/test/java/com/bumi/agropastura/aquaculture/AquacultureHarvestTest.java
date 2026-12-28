package com.bumi.agropastura.aquaculture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneId;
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
class AquacultureHarvestTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BASE = "/api/v1/farms/" + FARM + "/aquaculture";
    static final String LOTS = "/api/v1/farms/" + FARM + "/lots";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Jakarta"));
    static final LocalDate START = TODAY.minusDays(30);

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

    String globalVersionId(String code) {
        return jdbc.queryForObject(
                "select v.id::text from aqua_profile_versions v join aqua_profiles p on p.id = v.aqua_profile_id"
                        + " where p.code = ? and p.organization_id is null order by v.version_no desc limit 1",
                String.class, code);
    }

    String createUnit() throws Exception {
        var r = postAs(SUPERVISOR, BASE + "/water-units",
                "{'code':'U-" + suffix() + "','name':'Pond','unitType':'earthen_pond','waterType':'freshwater','volumeM3':100}",
                null).andExpect(status().isCreated());
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    String createCohort(String profileCode, String originLotId) throws Exception {
        String unit = createUnit();
        String originPart = originLotId == null ? "" : ",'originLotId':'" + originLotId + "'";
        var r = postAs(SUPERVISOR, BASE + "/cohorts",
                "{'code':'C-" + suffix() + "','waterUnitId':'" + unit + "','profileVersionId':'"
                        + globalVersionId(profileCode) + "','status':'active','startDate':'" + START + "'"
                        + originPart + "}",
                null).andExpect(status().isCreated());
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    ResultActions event(String cohort, String type, LocalDate on, String rest, String key) throws Exception {
        return postAs(OPERATOR, BASE + "/cohorts/" + cohort + "/events",
                "{'eventType':'" + type + "','eventAt':'" + on + "T05:00:00Z'," + rest + "}", key);
    }

    @Test
    void partialHarvest_makesOneActiveLot() throws Exception {
        String c = createCohort("CATFISH", null);
        var r = event(c, "cutting_harvest", START.plusDays(10), "'weightKg':120", UUID.randomUUID().toString())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lotStatus").value("active"));
        String lotCode = JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.lotCode");
        assertTrue(lotCode.startsWith("AQU-"), "expected AQU prefix, got " + lotCode);
    }

    @Test
    void sameKeyTwice_makesOneLot() throws Exception {
        String c = createCohort("CATFISH", null);
        String key = UUID.randomUUID().toString();
        String body = "{'eventType':'cutting_harvest','eventAt':'" + START.plusDays(10) + "T05:00:00Z','weightKg':80}";
        String id1 = JsonPath.read(postAs(OPERATOR, BASE + "/cohorts/" + c + "/events", body, key)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.lotId");
        String id2 = JsonPath.read(postAs(OPERATOR, BASE + "/cohorts/" + c + "/events", body, key)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.lotId");
        assertEquals(id1, id2);
    }

    @Test
    void countOnlyHarvest_hasNoWeight() throws Exception {
        String c = createCohort("CATFISH", null);
        String lotId = JsonPath.read(event(c, "cutting_harvest", START.plusDays(10), "'countQty':50",
                UUID.randomUUID().toString()).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.lotId");
        BigDecimal weight = jdbc.queryForObject(
                "select weight_kg from trace_lots where id = ?::uuid", BigDecimal.class, lotId);
        String uom = jdbc.queryForObject(
                "select uom_code from trace_lots where id = ?::uuid", String.class, lotId);
        assertNull(weight);
        assertEquals("head", uom);
    }

    @Test
    void lateTreatment_quarantinesPastLot() throws Exception {
        String c = createCohort("CATFISH", null);
        String lotId = JsonPath.read(event(c, "cutting_harvest", START.plusDays(10), "'weightKg':90",
                UUID.randomUUID().toString()).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.lotId");

        // Treatment day 8 for 5 days covers days [8, 13) -> includes harvest day 10.
        event(c, "treatment", START.plusDays(8), "'withdrawalDays':5,'notes':'Antibiotic'",
                UUID.randomUUID().toString()).andExpect(status().isCreated());

        var row = jdbc.queryForMap("select status, quarantine_reason from trace_lots where id = ?::uuid", lotId);
        assertEquals("quarantined", row.get("status"));
        assertEquals("RETRO_WITHDRAWAL_HOLD", row.get("quarantine_reason"));
    }

    @Test
    void treatmentAfterHarvest_leavesLotActive() throws Exception {
        String c = createCohort("CATFISH", null);
        String lotId = JsonPath.read(event(c, "cutting_harvest", START.plusDays(10), "'weightKg':90",
                UUID.randomUUID().toString()).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.lotId");

        event(c, "treatment", START.plusDays(11), "'withdrawalDays':5,'notes':'After harvest'",
                UUID.randomUUID().toString()).andExpect(status().isCreated());

        String status = jdbc.queryForObject("select status from trace_lots where id = ?::uuid", String.class, lotId);
        assertEquals("active", status);
    }

    @Test
    void correction_replacesLot() throws Exception {
        String c = createCohort("CATFISH", null);
        String res1 = event(c, "cutting_harvest", START.plusDays(10), "'weightKg':100",
                UUID.randomUUID().toString()).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String event1 = JsonPath.read(res1, "$.id");
        String lot1 = JsonPath.read(res1, "$.lotId");

        String res2 = event(c, "cutting_harvest", START.plusDays(10),
                "'weightKg':95,'correctsEventId':'" + event1 + "'", UUID.randomUUID().toString())
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String lot2 = JsonPath.read(res2, "$.lotId");

        assertEquals("voided", jdbc.queryForObject(
                "select status from trace_lots where id = ?::uuid", String.class, lot1));
        assertEquals("active", jdbc.queryForObject(
                "select status from trace_lots where id = ?::uuid", String.class, lot2));
        Integer edges = jdbc.queryForObject(
                "select count(*) from trace_lot_edges where parent_lot_id = ?::uuid and child_lot_id = ?::uuid"
                        + " and relation_type = 'correction'",
                Integer.class, lot1, lot2);
        assertEquals(1, edges);
    }

    @Test
    void correctionOfDispatchedLot_isConflict() throws Exception {
        String c = createCohort("CATFISH", null);
        String res1 = event(c, "cutting_harvest", START.plusDays(10), "'weightKg':100",
                UUID.randomUUID().toString()).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String event1 = JsonPath.read(res1, "$.id");
        String lot1 = JsonPath.read(res1, "$.lotId");

        // Simulate a downstream lot dispatch edge (same check covers com_lot_dispatches and pp_processing_inputs).
        UUID childLot = UUID.randomUUID();
        jdbc.update("insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain,"
                        + " quantity, uom_code, status, harvested_on) values (?, ?::uuid, ?::uuid, ?, 'bulk_processed',"
                        + " 'manual', 100, 'kg', 'active', ?)",
                childLot, ORG, FARM, "DSP-" + suffix(), Date.valueOf(START.plusDays(11)));
        jdbc.update("insert into trace_lot_edges (organization_id, farm_id, parent_lot_id, child_lot_id,"
                        + " relation_type, source_domain, quantity, uom_code)"
                        + " values (?::uuid, ?::uuid, ?::uuid, ?, 'processed_into', 'manual', 100, 'kg')",
                ORG, FARM, lot1, childLot);

        event(c, "cutting_harvest", START.plusDays(10),
                "'weightKg':95,'correctsEventId':'" + event1 + "'", UUID.randomUUID().toString())
                .andExpect(status().isConflict());
    }

    @Test
    void gradesAboveHarvest_areRefused() throws Exception {
        String c = createCohort("CATFISH", null);
        event(c, "cutting_harvest", START.plusDays(10),
                "'weightKg':100,'grades':[{'sizeClass':'large','weightKg':60},{'sizeClass':'medium','weightKg':50}]",
                UUID.randomUUID().toString())
                .andExpect(status().isBadRequest());
    }

    @Test
    void gradesBelowHarvest_showUngraded() throws Exception {
        String c = createCohort("CATFISH", null);
        String body = event(c, "cutting_harvest", START.plusDays(10),
                "'weightKg':100,'grades':[{'sizeClass':'large','weightKg':60,'countQty':120},"
                        + "{'sizeClass':'medium','weightKg':30,'countQty':90}]",
                UUID.randomUUID().toString())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.grades.length()").value(2))
                .andReturn().getResponse().getContentAsString();
        BigDecimal total = BigDecimal.valueOf(((Number) JsonPath.read(body, "$.weightKg")).doubleValue());
        BigDecimal g1 = BigDecimal.valueOf(((Number) JsonPath.read(body, "$.grades[0].weightKg")).doubleValue());
        BigDecimal g2 = BigDecimal.valueOf(((Number) JsonPath.read(body, "$.grades[1].weightKg")).doubleValue());
        assertEquals(0, new BigDecimal("10").compareTo(total.subtract(g1).subtract(g2)));
    }

    @Test
    void fryLot_isLinkedAsOrigin() throws Exception {
        UUID fryLot = UUID.randomUUID();
        jdbc.update("insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain,"
                        + " quantity, uom_code, status, harvested_on) values (?, ?::uuid, ?::uuid, ?, 'input_batch',"
                        + " 'manual', 1000, 'head', 'active', ?)",
                fryLot, ORG, FARM, "FRY-" + suffix(), Date.valueOf(START.minusDays(2)));
        String c = createCohort("CATFISH", fryLot.toString());
        String lotId = JsonPath.read(event(c, "cutting_harvest", START.plusDays(10), "'weightKg':50",
                UUID.randomUUID().toString()).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.lotId");

        Integer edges = jdbc.queryForObject(
                "select count(*) from trace_lot_edges where parent_lot_id = ? and child_lot_id = ?::uuid"
                        + " and relation_type = 'harvest_origin'",
                Integer.class, fryLot, lotId);
        assertEquals(1, edges);
    }

    @Test
    void operatorWithLivestockScopeOnly_cannotSeeLot() throws Exception {
        String c = createCohort("CATFISH", null);
        String lotId = JsonPath.read(event(c, "cutting_harvest", START.plusDays(10), "'weightKg':50",
                UUID.randomUUID().toString()).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.lotId");

        UUID lvsOnlyUser = UUID.randomUUID();
        jdbc.update("insert into auth.users (id) values (?)", lvsOnlyUser);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes)"
                        + " values (?::uuid, ?, 'field_operator', array['livestock'])",
                FARM, lvsOnlyUser);

        mvc.perform(get(LOTS + "/" + lotId).with(jwt().jwt(j -> j.subject(lvsOnlyUser.toString()))))
                .andExpect(status().isForbidden());
    }
}
