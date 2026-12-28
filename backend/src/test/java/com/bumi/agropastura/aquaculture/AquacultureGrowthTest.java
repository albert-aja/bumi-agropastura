package com.bumi.agropastura.aquaculture;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bumi.agropastura.engine.modules.aqua.AquaGrowthModule;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.OffsetDateTime;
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
class AquacultureGrowthTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BASE = "/api/v1/farms/" + FARM + "/aquaculture";
    static final String MANAGER = "b0000000-0000-0000-0000-000000000002";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Jakarta"));
    static final LocalDate START = TODAY.minusDays(45);

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AquaGrowthService growthService;

    @BeforeEach
    void enable() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key in ('aquaculture', 'inventory')", ORG);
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

    String createCohort(String unitId, String versionId, String extra) throws Exception {
        var r = postAs(SUPERVISOR, BASE + "/cohorts",
                "{'code':'C-" + suffix() + "','waterUnitId':'" + unitId + "','profileVersionId':'"
                        + versionId + "','status':'active','startDate':'" + START + "'" + extra + "}",
                null).andExpect(status().isCreated());
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    void sample(String cohortId, LocalDate on, double avgG) throws Exception {
        postAs(OPERATOR, BASE + "/cohorts/" + cohortId + "/events",
                "{'eventType':'sampling','eventAt':'" + on + "T05:00:00Z','avgWeightG':" + avgG + "}",
                UUID.randomUUID().toString()).andExpect(status().isCreated());
    }

    ResultActions getGrowth(String cohortId) throws Exception {
        return mvc.perform(get(BASE + "/cohorts/" + cohortId + "/growth")
                .with(jwt().jwt(j -> j.subject(OPERATOR))));
    }

    @Test
    void placeholderCatfish_returnsEstimateAndFlagsPlaceholder() throws Exception {
        String c = createCohort(createUnit(), globalVersionId("CATFISH"), ",'initialCount':1000,'initialBiomassKg':10");
        sample(c, TODAY, 100);

        getGrowth(c).andExpect(status().isOk())
                .andExpect(jsonPath("$.estimate").value(true))
                .andExpect(jsonPath("$.placeholderConfig").value(true))
                .andExpect(jsonPath("$.estimatedAvgWeightG").value(100.0))
                .andExpect(jsonPath("$.estimatedBiomassKg").value(100.0))
                .andExpect(jsonPath("$.feedAdviceKg").value(2.5));
    }

    @Test
    void noConfig_forUnconfiguredSpecies() throws Exception {
        String c = createCohort(createUnit(), globalVersionId("KERAPU"), ",'initialCount':100,'initialBiomassKg':10");
        sample(c, TODAY, 100);

        getGrowth(c).andExpect(status().isOk())
                .andExpect(jsonPath("$.estimatedAvgWeightG").doesNotExist())
                .andExpect(jsonPath("$.missing", hasItem("no_config")));
    }

    @Test
    void seaweedCohort_isSkipped() throws Exception {
        String c = createCohort(createUnit(), globalVersionId("COTTONII"), ",'initialBiomassKg':100");

        getGrowth(c).andExpect(status().isOk())
                .andExpect(jsonPath("$.feedAdviceKg").doesNotExist())
                .andExpect(jsonPath("$.missing.length()").value(0));
    }

    @Test
    void sampleOver30Days_givesNoNumbers() throws Exception {
        String c = createCohort(createUnit(), globalVersionId("CATFISH"), ",'initialCount':100,'initialBiomassKg':10");
        sample(c, TODAY.minusDays(35), 100);

        getGrowth(c).andExpect(status().isOk())
                .andExpect(jsonPath("$.estimatedAvgWeightG").doesNotExist())
                .andExpect(jsonPath("$.feedAdviceKg").doesNotExist())
                .andExpect(jsonPath("$.missing", hasItem("no_recent_sample")));
    }

    @Test
    void lowOxygen_givesNoAmount() throws Exception {
        String u = createUnit();
        UUID profileId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        jdbc.update("insert into aqua_profiles (id, organization_id, code, name, commodity_group, uses_feed)"
                + " values (?, ?::uuid, 'CATFISH', 'Catfish Custom', 'finfish_fresh_brackish', true)",
                profileId, ORG);
        jdbc.update("insert into aqua_profile_versions (id, aqua_profile_id, version_no, effective_from, do_min_mg_l)"
                + " values (?, ?, 1, ?, 4.0)", versionId, profileId, Date.valueOf(START));
        String c = createCohort(u, versionId.toString(), ",'initialCount':100,'initialBiomassKg':10");
        sample(c, TODAY, 100);
        postAs(OPERATOR, BASE + "/water-units/" + u + "/water-quality",
                "{'readingAt':'" + OffsetDateTime.now().minusMinutes(5) + "','doMgL':2.5,'source':'manual'}",
                UUID.randomUUID().toString()).andExpect(status().isCreated());

        getGrowth(c).andExpect(status().isOk())
                .andExpect(jsonPath("$.feedAdviceKg").doesNotExist())
                .andExpect(jsonPath("$.missing", hasItem("check_water_first")));
    }

    @Test
    void heldFeed_isNotCounted() throws Exception {
        String c = createCohort(createUnit(), globalVersionId("CATFISH"), ",'initialCount':1000,'initialBiomassKg':10");
        sample(c, TODAY, 100); // biomass 100 kg, >100g band = 2.5% -> 2.50 kg/day

        // Record baseline unheld feed balance (inv_ledger is append-only, never delete from it).
        BigDecimal baseline = jdbc.queryForObject("""
                select coalesce(sum(l.quantity), 0)
                  from inv_ledger l
                  join inv_items i on i.id = l.item_id
                 where l.farm_id = ?::uuid
                   and i.category = 'feed'
                   and i.uom_code = 'kg'
                   and inv_lot_block_reason(l.lot_id) is null
                """, BigDecimal.class, FARM);

        UUID wh = UUID.randomUUID();
        UUID bin = UUID.randomUUID();
        UUID item = UUID.randomUUID();
        UUID freeLot = UUID.randomUUID();
        UUID heldLot = UUID.randomUUID();
        jdbc.update("insert into inv_warehouses (id, organization_id, farm_id, code, name, created_by)"
                + " values (?, ?::uuid, ?::uuid, ?, 'Main', ?::uuid)", wh, ORG, FARM, "WH-" + suffix(), MANAGER);
        jdbc.update("insert into inv_bins (id, warehouse_id, farm_id, code, created_by)"
                + " values (?, ?, ?::uuid, ?, ?::uuid)", bin, wh, FARM, "BIN-" + suffix(), MANAGER);
        jdbc.update("insert into inv_items (id, organization_id, code, name, category, uom_code, created_by)"
                + " values (?, ?::uuid, ?, 'Feed', 'feed', 'kg', ?::uuid)", item, ORG, "FD-" + suffix(), MANAGER);
        jdbc.update("insert into inv_lots (id, organization_id, farm_id, item_id, lot_code, created_by)"
                + " values (?, ?::uuid, ?::uuid, ?, ?, ?::uuid)", freeLot, ORG, FARM, item, "FREE-" + suffix(), MANAGER);
        jdbc.update("insert into inv_lots (id, organization_id, farm_id, item_id, lot_code, created_by)"
                + " values (?, ?::uuid, ?::uuid, ?, ?, ?::uuid)", heldLot, ORG, FARM, item, "HELD-" + suffix(), MANAGER);
        jdbc.update("insert into inv_lot_hold_events (farm_id, lot_id, action, reason, recorded_by)"
                + " values (?::uuid, ?, 'hold', 'quality check', ?::uuid)", FARM, heldLot, MANAGER);
        jdbc.update("insert into inv_ledger (farm_id, item_id, lot_id, bin_id, movement_type, quantity, recorded_by)"
                + " values (?::uuid, ?, ?, ?, 'receipt', 25.0, ?::uuid)", FARM, item, freeLot, bin, MANAGER);
        jdbc.update("insert into inv_ledger (farm_id, item_id, lot_id, bin_id, movement_type, quantity, recorded_by)"
                + " values (?::uuid, ?, ?, ?, 'receipt', 20.0, ?::uuid)", FARM, item, heldLot, bin, MANAGER);

        // (baseline + 25.0 free) / 2.50 daily (20.0 held excluded).
        double expectedDays = baseline.add(new BigDecimal("25.0"))
                .divide(new BigDecimal("2.50"), 2, java.math.RoundingMode.HALF_UP)
                .doubleValue();
        getGrowth(c).andExpect(status().isOk())
                .andExpect(jsonPath("$.feedStockDays").value(expectedDays));
    }

    @Test
    void rerunSameDay_supersedesOldResult() throws Exception {
        String c = createCohort(createUnit(), globalVersionId("CATFISH"), ",'initialCount':100,'initialBiomassKg':10");
        sample(c, TODAY, 100);

        UUID farmId = UUID.fromString(FARM);
        UUID cohortId = UUID.fromString(c);
        UUID actor = UUID.fromString(OPERATOR);
        growthService.run(AquaGrowthModule.KEY, farmId, cohortId, TODAY, "run-1-" + suffix(), actor);
        growthService.run(AquaGrowthModule.KEY, farmId, cohortId, TODAY, "run-2-" + suffix(), actor);

        Integer total = jdbc.queryForObject(
                "select count(*) from calculation_results where farm_id = ? and subject_type = 'aqua_cohort'"
                        + " and subject_id = ? and module_key = ? and period_start::date = ?",
                Integer.class, farmId, cohortId, AquaGrowthModule.KEY, Date.valueOf(TODAY));
        Integer current = jdbc.queryForObject(
                "select count(*) from calculation_results where farm_id = ? and subject_type = 'aqua_cohort'"
                        + " and subject_id = ? and module_key = ? and period_start::date = ? and is_latest_accepted",
                Integer.class, farmId, cohortId, AquaGrowthModule.KEY, Date.valueOf(TODAY));
        assertEquals(2, total);
        assertEquals(1, current);
    }
}
