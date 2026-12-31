package com.bumi.agropastura.aquaculture;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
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
class AquaculturePerformanceTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BASE = "/api/v1/farms/" + FARM + "/aquaculture";
    static final String FINANCE = "/api/v1/farms/" + FARM + "/finance/margin";
    static final String MANAGER = "b0000000-0000-0000-0000-000000000002";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Jakarta"));
    static final LocalDate START = TODAY.minusDays(40);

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
                + " and module_key in ('aquaculture', 'inventory', 'ag_business')", ORG);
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

    String createCohort(String profileCode, String extra) throws Exception {
        String unit = createUnit();
        var r = postAs(SUPERVISOR, BASE + "/cohorts",
                "{'code':'C-" + suffix() + "','waterUnitId':'" + unit + "','profileVersionId':'"
                        + globalVersionId(profileCode) + "','status':'active','startDate':'" + START + "'"
                        + extra + "}",
                null).andExpect(status().isCreated());
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    String event(String cohort, String type, LocalDate on, String rest) throws Exception {
        String body = postAs(OPERATOR, BASE + "/cohorts/" + cohort + "/events",
                "{'eventType':'" + type + "','eventAt':'" + on + "T05:00:00Z'," + rest + "}",
                UUID.randomUUID().toString()).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    ResultActions perf(String cohort) throws Exception {
        return mvc.perform(get(BASE + "/cohorts/" + cohort + "/performance")
                .with(jwt().jwt(j -> j.subject(OPERATOR))));
    }

    @Test
    void harvestedCohort_fcr() throws Exception {
        String c = createCohort("CATFISH", ",'initialCount':1000,'initialBiomassKg':10");
        event(c, "feeding", START.plusDays(10), "'weightKg':180");
        event(c, "full_harvest", START.plusDays(20), "'countQty':1000,'weightKg':130");

        perf(c).andExpect(status().isOk())
                .andExpect(jsonPath("$.stockedKg").value(10))
                .andExpect(jsonPath("$.feedKg").value(180))
                .andExpect(jsonPath("$.harvestedKg").value(130))
                .andExpect(jsonPath("$.standingKg").value(0))
                .andExpect(jsonPath("$.fcr").value(1.5));
    }

    @Test
    void harvestedPondSurvival_countsHarvestedFish() throws Exception {
        String c = createCohort("CATFISH", ",'initialCount':1000,'initialBiomassKg':10");
        event(c, "mortality", START.plusDays(5), "'countQty':100");
        event(c, "full_harvest", START.plusDays(20), "'countQty':850,'weightKg':130");

        perf(c).andExpect(status().isOk())
                .andExpect(jsonPath("$.survivalPct").value(85.0));
    }

    @Test
    void harvestedPondWithoutCount_hasNoSurvival() throws Exception {
        String c = createCohort("CATFISH", ",'initialCount':1000,'initialBiomassKg':10");
        event(c, "full_harvest", START.plusDays(20), "'weightKg':130");

        perf(c).andExpect(status().isOk())
                .andExpect(jsonPath("$.survivalPct").doesNotExist())
                .andExpect(jsonPath("$.missing", hasItem("count_incomplete")));
    }

    @Test
    void growingCohort_fcr() throws Exception {
        String c = createCohort("CATFISH", ",'initialCount':1000,'initialBiomassKg':10");
        event(c, "mortality", START.plusDays(5), "'countQty':50");
        event(c, "sampling", TODAY.minusDays(2), "'avgWeightG':100");
        event(c, "feeding", START.plusDays(10), "'weightKg':127.5");

        perf(c).andExpect(status().isOk())
                .andExpect(jsonPath("$.aliveCount").value(950))
                .andExpect(jsonPath("$.survivalPct").value(95.0))
                .andExpect(jsonPath("$.standingKg").value(95.0))
                .andExpect(jsonPath("$.fcr").value(1.5));
    }

    @Test
    void countOnlyHarvest_hasNoFcr() throws Exception {
        String c = createCohort("CATFISH", ",'initialCount':100,'initialBiomassKg':10");
        event(c, "feeding", START.plusDays(5), "'weightKg':20");
        event(c, "full_harvest", START.plusDays(15), "'countQty':100");

        perf(c).andExpect(status().isOk())
                .andExpect(jsonPath("$.fcr").doesNotExist())
                .andExpect(jsonPath("$.missing", hasItem("no_harvest_weight")));
    }

    @Test
    void noSample_hasNoFcr() throws Exception {
        String c = createCohort("CATFISH", ",'initialCount':100,'initialBiomassKg':10");
        event(c, "feeding", START.plusDays(5), "'weightKg':20");

        perf(c).andExpect(status().isOk())
                .andExpect(jsonPath("$.standingKg").doesNotExist())
                .andExpect(jsonPath("$.fcr").doesNotExist())
                .andExpect(jsonPath("$.missing", hasItem("no_sample")));
    }

    @Test
    void oldSample_isMarked() throws Exception {
        String c = createCohort("CATFISH", ",'initialCount':100,'initialBiomassKg':10");
        LocalDate oldDay = TODAY.minusDays(20);
        event(c, "sampling", oldDay, "'avgWeightG':200");
        event(c, "feeding", START.plusDays(5), "'weightKg':15");

        perf(c).andExpect(status().isOk())
                .andExpect(jsonPath("$.standingKg").value(20.0))
                .andExpect(jsonPath("$.sampledOn").value(oldDay.toString()))
                .andExpect(jsonPath("$.missing", hasItem("old_sample")));
    }

    @Test
    void correctedFeeding_countsOnce() throws Exception {
        String c = createCohort("CATFISH", ",'initialCount':100,'initialBiomassKg':10");
        String f1 = event(c, "feeding", START.plusDays(5), "'weightKg':50");
        event(c, "feeding", START.plusDays(5), "'weightKg':5,'correctsEventId':'" + f1 + "'");
        event(c, "full_harvest", START.plusDays(15), "'countQty':100,'weightKg':20");

        perf(c).andExpect(status().isOk())
                .andExpect(jsonPath("$.feedKg").value(5))
                .andExpect(jsonPath("$.fcr").value(0.5));
    }

    @Test
    void stockingEventAndInitial_notDoubled() throws Exception {
        String c = createCohort("CATFISH", ",'initialCount':500,'initialBiomassKg':5");
        event(c, "stocking", START.plusDays(1), "'countQty':1000,'weightKg':10");
        event(c, "sampling", TODAY.minusDays(1), "'avgWeightG':50");

        perf(c).andExpect(status().isOk())
                .andExpect(jsonPath("$.stockedKg").value(10))
                .andExpect(jsonPath("$.aliveCount").value(1000));
    }

    @Test
    void noGain_hasNoFcr() throws Exception {
        String c = createCohort("CATFISH", ",'initialCount':100,'initialBiomassKg':50");
        event(c, "feeding", START.plusDays(5), "'weightKg':10");
        event(c, "full_harvest", START.plusDays(15), "'countQty':100,'weightKg':40");

        perf(c).andExpect(status().isOk())
                .andExpect(jsonPath("$.fcr").doesNotExist())
                .andExpect(jsonPath("$.missing", hasItem("no_gain")));
    }

    @Test
    void seaweed_hasNoFcrAndNoReason() throws Exception {
        String c = createCohort("COTTONII", ",'initialBiomassKg':100");

        perf(c).andExpect(status().isOk())
                .andExpect(jsonPath("$.fcr").doesNotExist())
                .andExpect(jsonPath("$.feedKg").doesNotExist())
                .andExpect(jsonPath("$.missing.length()").value(0));
    }

    @Test
    void shortFeeding_marksCostIncomplete() throws Exception {
        String c = createCohort("CATFISH", ",'initialCount':100,'initialBiomassKg':10");
        // Unlinked feeding (no itemId) sets status='unlinked' in current_aqua_feeding_stock.
        event(c, "feeding", TODAY.minusDays(1), "'weightKg':10");

        mvc.perform(get(FINANCE).param("from", START.toString()).param("to", TODAY.toString())
                        .with(jwt().jwt(j -> j.subject(MANAGER))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aquaCohorts[?(@.unitId == '" + c + "')].missingReasons[*]",
                        hasItem("unsettled_feedings")))
                .andExpect(jsonPath("$.aquaCohorts[?(@.unitId == '" + c + "')].missingReasons[*]",
                        hasItem("overhead_not_allocated")));
    }

    @Test
    void cohortCost_isLedgerSum() throws Exception {
        String c = createCohort("CATFISH", ",'initialCount':100,'initialBiomassKg':10");
        UUID wh = UUID.randomUUID();
        UUID bin = UUID.randomUUID();
        UUID item = UUID.randomUUID();
        UUID lot = UUID.randomUUID();
        jdbc.update("insert into inv_warehouses (id, organization_id, farm_id, code, name, created_by)"
                        + " values (?, ?::uuid, ?::uuid, ?, 'Main', ?::uuid)",
                wh, ORG, FARM, "WH-" + suffix(), MANAGER);
        jdbc.update("insert into inv_bins (id, warehouse_id, farm_id, code, created_by)"
                        + " values (?, ?, ?::uuid, ?, ?::uuid)",
                bin, wh, FARM, "BIN-" + suffix(), MANAGER);
        jdbc.update("insert into inv_items (id, organization_id, code, name, category, uom_code, created_by)"
                        + " values (?, ?::uuid, ?, 'Aqua Feed', 'feed', 'kg', ?::uuid)",
                item, ORG, "AF-" + suffix(), MANAGER);
        jdbc.update("insert into inv_lots (id, organization_id, farm_id, item_id, lot_code, created_by)"
                        + " values (?, ?::uuid, ?::uuid, ?, ?, ?::uuid)",
                lot, ORG, FARM, item, "LOT-" + suffix(), MANAGER);
        jdbc.update("insert into inv_ledger (id, farm_id, item_id, lot_id, bin_id, movement_type,"
                        + " quantity, unit_cost_idr, total_cost_idr, reference_type, reference_id, recorded_by)"
                        + " values (?, ?::uuid, ?, ?, ?, 'issue', -10, 9000, 90000, 'aqua_cohort', ?::uuid, ?::uuid)",
                UUID.randomUUID(), FARM, item, lot, bin, c, MANAGER);

        String body = mvc.perform(get(FINANCE).param("from", START.toString()).param("to", TODAY.toString())
                        .with(jwt().jwt(j -> j.subject(MANAGER))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var costs = JsonPath.<java.util.List<Number>>read(body,
                "$.aquaCohorts[?(@.unitId == '" + c + "')].directCostIdr");
        assertEquals(1, costs.size());
        assertEquals(0, new BigDecimal("90000").compareTo(BigDecimal.valueOf(costs.get(0).doubleValue())));
    }

    @Test
    void operatorSeesNoMoney() throws Exception {
        String c = createCohort("CATFISH", ",'initialCount':100,'initialBiomassKg':10");
        String body = perf(c).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Idr"))))
                .andExpect(content().string(not(containsString("cost"))))
                .andReturn().getResponse().getContentAsString();
        assertTrue(!body.toLowerCase().contains("idr"));

        mvc.perform(get(FINANCE).param("from", START.toString()).param("to", TODAY.toString())
                        .with(jwt().jwt(j -> j.subject(OPERATOR))))
                .andExpect(status().isForbidden());
    }
}
