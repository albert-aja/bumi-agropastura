package com.bumi.agropastura.fertilizer;

import com.jayway.jsonpath.JsonPath;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Dual-track fertilizer: quarantine gates, internal transfer, packing shrinkage, reservations, RLS. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class NutrientApiTest {

    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BASE = "/api/v1/farms/" + FARM + "/fertilizer";
    static final String BRAVO = "/api/v1/farms/c0000000-0000-0000-0000-000000000002/fertilizer";
    static final String MANAGER = "b0000000-0000-0000-0000-000000000002";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final String BLOCK = "d0000000-0000-0000-0000-000000000001";
    static final String OTHER_FARM_BLOCK = "d0000000-0000-0000-0000-000000000003";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void enableCommerce() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key = 'commerce_b2b'", ORG);
    }

    // ------------------------------------------------------------------ helpers
    ResultActions send(String user, String url, String body) throws Exception {
        return mvc.perform(post(url).with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    ResultActions read(String user, String url) throws Exception {
        return mvc.perform(get(url).with(jwt().jwt(j -> j.subject(user))));
    }

    @Test
    void nutrientReadsRequireInventoryScope() throws Exception {
        jdbc.update("update farm_memberships set scopes = array['crop'] where farm_id = ?::uuid"
                + " and user_id = ?::uuid", FARM, OPERATOR);
        read(OPERATOR, BASE + "/nutrient-plans").andExpect(status().isForbidden());

        jdbc.update("update farm_memberships set scopes = array['inventory'] where farm_id = ?::uuid"
                + " and user_id = ?::uuid", FARM, OPERATOR);
        read(OPERATOR, BASE + "/nutrient-plans").andExpect(status().isOk());
    }

    String idOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
    }

    /** 1000 kg of input becomes 800 kg output; cost 600000 inputs + 200000 labor + 0 freight = 1000 per kg. */
    String newBatch() throws Exception {
        String body = """
                {"batchCode":"F-%s","form":"solid","startedOn":"%s","outputQuantity":800,
                 "laborCost":200000,"freightCost":0,"lines":[
                  {"sourceKind":"internal_manure","itemLabel":"Cattle manure","quantity":900,"unitCost":500,
                   "nPct":1.5,"pPct":1.0,"kPct":1.0},
                  {"sourceKind":"purchased_booster","itemLabel":"Rock phosphate","quantity":100,"unitCost":1500,
                   "nPct":0,"pPct":20,"kPct":0}]}
                """.formatted(UUID.randomUUID(), LocalDate.now().minusDays(40));
        return idOf(send(SUPERVISOR, BASE + "/batches", body));
    }

    void qaLog(String batch, boolean lab) throws Exception {
        String cert = lab ? """
                ,"labCertificateRef":"LAB-77","labNPct":1.8,"labPPct":2.9,"labKPct":1.1,"expiresOn":"%s"
                """.formatted(LocalDate.now().plusDays(180)) : "";
        send(SUPERVISOR, BASE + "/batches/" + batch + "/qa-logs",
                "{\"temperatureC\":32,\"moisturePct\":35,\"cnRatio\":18" + cert + "}")
                .andExpect(status().isCreated());
    }

    ResultActions move(String batch, String to) throws Exception {
        return send(MANAGER, BASE + "/batches/" + batch + "/disposition",
                "{\"to\":\"" + to + "\",\"reason\":\"test\"}");
    }

    String released(String to) throws Exception {
        String batch = newBatch();
        qaLog(batch, "SELLABLE".equals(to));
        move(batch, to).andExpect(status().isOk());
        return batch;
    }


    // ------------------------------------------------------------------ policy
    static final String POLICY = BASE + "/policy";

    static String policyBody(int minDaysSolid, int lossSolid, LocalDate from) {
        return """
                {"effectiveFrom":"%s","minDaysSolid":%d,"minDaysLiquid":14,"maxTemperatureC":40,
                 "maxMoisturePct":50,"maxCnRatio":25,"nLossPctSolid":%d,"nLossPctLiquid":15}
                """.formatted(from, minDaysSolid, lossSolid);
    }

    void policy(int minDaysSolid, int lossSolid, LocalDate from) throws Exception {
        send(MANAGER, POLICY, policyBody(minDaysSolid, lossSolid, from)).andExpect(status().isCreated());
    }

    @Test
    void policyDefaultsWhenNoneSet() throws Exception {
        read(OPERATOR, POLICY).andExpect(status().isOk())
                .andExpect(jsonPath("$.current.isDefault").value(true))
                .andExpect(jsonPath("$.current.reviewed").value(false))
                .andExpect(jsonPath("$.current.minDaysSolid").value(21))
                .andExpect(jsonPath("$.current.nLossPctSolid").value(30));
    }

    @Test
    void stricterPolicyStopsRelease_andIsRecorded() throws Exception {
        String batch = newBatch();
        qaLog(batch, false);
        policy(60, 30, LocalDate.now());
        move(batch, "INTERNAL_READY").andExpect(status().isConflict());

        policy(30, 30, LocalDate.now());
        move(batch, "INTERNAL_READY").andExpect(status().isOk());
        UUID recorded = jdbc.queryForObject("select policy_version_id from fertilizer_lot_transitions"
                + " where batch_id = ?::uuid and to_disposition = 'INTERNAL_READY'", UUID.class, batch);
        UUID newest = jdbc.queryForObject("select id from fertilizer_policy_versions"
                + " where organization_id = ?::uuid order by version desc limit 1", UUID.class, ORG);
        assertThat(recorded).isEqualTo(newest);
    }

    @Test
    void futurePolicyDoesNotApplyYet() throws Exception {
        String batch = newBatch();
        qaLog(batch, false);
        policy(60, 30, LocalDate.now().plusDays(1));
        move(batch, "INTERNAL_READY").andExpect(status().isOk());
    }

    @Test
    void sameDatePolicies_highestVersionWins() throws Exception {
        policy(60, 30, LocalDate.now());
        policy(25, 40, LocalDate.now());
        read(OPERATOR, POLICY)
                .andExpect(jsonPath("$.current.isDefault").value(false))
                .andExpect(jsonPath("$.current.minDaysSolid").value(25))
                .andExpect(jsonPath("$.history.length()").value(2));
    }

    @Test
    void onlyManagersSetPolicy() throws Exception {
        send(SUPERVISOR, POLICY, policyBody(21, 30, LocalDate.now())).andExpect(status().isForbidden());
    }

    @Test
    void policyOutOfRangeIsRefused() throws Exception {
        send(MANAGER, POLICY, policyBody(0, 30, LocalDate.now())).andExpect(status().isBadRequest());
        send(MANAGER, POLICY, policyBody(21, 91, LocalDate.now())).andExpect(status().isBadRequest());
    }

    @Test
    void reviewerNeedsADate() throws Exception {
        String body = policyBody(21, 30, LocalDate.now()).strip();
        body = body.substring(0, body.length() - 1) + ",\"reviewerName\":\"Ir. Sari\"}";
        send(MANAGER, POLICY, body).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ balance
    static final String ENTRIES = BASE + "/nutrient-entries";

    String transfer(String batch, int quantity) {
        return """
                {"batchId":"%s","blockId":"%s","quantity":%d,"transferDate":"%s","freightCost":20000}
                """.formatted(batch, BLOCK, quantity, LocalDate.now());
    }

    void moveToBlock(int quantity) throws Exception {
        String batch = released("INTERNAL_READY");
        send(SUPERVISOR, BASE + "/internal-transfers", transfer(batch, quantity)).andExpect(status().isCreated());
    }

    static String entryBody(String kind, LocalDate date, String n, String p, String k) {
        return """
                {"blockId":"%s","kind":"%s","entryDate":"%s","nKg":%s,"pKg":%s,"kKg":%s}
                """.formatted(BLOCK, kind, date, n, p, k);
    }

    String entry(String kind, LocalDate date, String n, String p, String k) throws Exception {
        return idOf(send(SUPERVISOR, ENTRIES, entryBody(kind, date, n, p, k)));
    }

    /** The balance row of BLOCK, as JSON path prefix. */
    static final String ROW = "$[?(@.blockId=='" + BLOCK + "')]";

    ResultActions balances() throws Exception {
        return read(OPERATOR, BASE + "/nutrient-balances").andExpect(status().isOk());
    }

    @Test
    void balanceAddsUp() throws Exception {
        entry("soil_baseline", LocalDate.now(), "10", "10", "10");
        moveToBlock(100);
        entry("purchased_input", LocalDate.now(), "5", "0", "0");
        entry("crop_removal", LocalDate.now(), "2", "1", "1");
        balances().andExpect(jsonPath(ROW + ".status").value("OK"))
                .andExpect(jsonPath(ROW + ".homemade.n").value(1.1813))
                .andExpect(jsonPath(ROW + ".nitrogenLostKg").value(0.5062))
                .andExpect(jsonPath(ROW + ".closing.n").value(14.1813))
                .andExpect(jsonPath(ROW + ".closing.p").value(12.625))
                .andExpect(jsonPath(ROW + ".closing.k").value(10.125));
    }

    @Test
    void noBaseline_noClosing() throws Exception {
        moveToBlock(100);
        balances().andExpect(jsonPath(ROW + ".status").value("NO_BASELINE"))
                .andExpect(jsonPath(ROW + ".closing").value(org.hamcrest.Matchers.contains(org.hamcrest.Matchers.nullValue())))
                .andExpect(jsonPath(ROW + ".homemade.n").value(1.1813));
    }

    @Test
    void backdatedPolicyCorrectsOldCredits() throws Exception {
        moveToBlock(100);
        policy(21, 50, LocalDate.now().minusDays(1));
        balances().andExpect(jsonPath(ROW + ".homemade.n").value(0.8438));
        BigDecimal stored = jdbc.queryForObject("select n_kg from fertilizer_nutrient_credits where block_id = ?::uuid",
                BigDecimal.class, BLOCK);
        assertThat(stored).isEqualByComparingTo("1.6875");
    }

    @Test
    void voidedBaselineFallsBack() throws Exception {
        entry("soil_baseline", LocalDate.now().minusDays(10), "3", "3", "3");
        String newer = entry("soil_baseline", LocalDate.now(), "9", "9", "9");
        balances().andExpect(jsonPath(ROW + ".closing.n").value(9.0));

        String voidRow = idOf(send(SUPERVISOR, ENTRIES + "/" + newer + "/void", "{}"));
        balances().andExpect(jsonPath(ROW + ".closing.n").value(3.0));

        send(SUPERVISOR, ENTRIES + "/" + newer + "/void", "{}").andExpect(status().isConflict());
        send(SUPERVISOR, ENTRIES + "/" + voidRow + "/void", "{}").andExpect(status().isBadRequest());
    }

    @Test
    void otherFarmsBlockIsRefused() throws Exception {
        send(SUPERVISOR, ENTRIES, entryBody("soil_baseline", LocalDate.now(), "1", "1", "1")
                .replace(BLOCK, OTHER_FARM_BLOCK)).andExpect(status().isForbidden());
    }

    @Test
    void operatorsCannotWriteEntries() throws Exception {
        send(OPERATOR, ENTRIES, entryBody("soil_baseline", LocalDate.now(), "1", "1", "1"))
                .andExpect(status().isForbidden());
    }

    @Test
    void futureEntryDateIsRefused() throws Exception {
        send(SUPERVISOR, ENTRIES, entryBody("soil_baseline", LocalDate.now().plusDays(1), "1", "1", "1"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void retryPostsOnce() throws Exception {
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post(ENTRIES).with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                            .header("Idempotency-Key", "entry-retry-1").contentType(MediaType.APPLICATION_JSON)
                            .content(entryBody("purchased_input", LocalDate.now(), "1", "1", "1")))
                    .andExpect(status().isCreated());
        }
        read(OPERATOR, ENTRIES + "?blockId=" + BLOCK).andExpect(jsonPath("$.length()").value(1));
    }

    // ------------------------------------------------------------------ season plans
    static final String PLANS = BASE + "/nutrient-plans";

    static String planBody(LocalDate from, LocalDate to, String n, String p, String k) {
        return """
                {"blockId":"%s","season":"2027 A","startsOn":"%s","endsOn":"%s","nKg":%s,"pKg":%s,"kKg":%s}
                """.formatted(BLOCK, from, to, n, p, k);
    }

    /** A season around today. */
    String plan(String n, String p, String k) throws Exception {
        return idOf(send(MANAGER, PLANS,
                planBody(LocalDate.now().minusDays(10), LocalDate.now().plusDays(30), n, p, k)));
    }

    String hold(String batch, int quantity, LocalDate neededBy) throws Exception {
        String dated = neededBy == null ? "" : ",\"neededBy\":\"" + neededBy + "\"";
        return idOf(send(SUPERVISOR, BASE + "/reservations",
                "{\"type\":\"internal_block\",\"batchId\":\"%s\",\"quantity\":%d,\"blockId\":\"%s\"%s}"
                        .formatted(batch, quantity, BLOCK, dated)));
    }

    static String row(String id) {
        return "$[?(@.id=='" + id + "')]";
    }

    ResultActions plans() throws Exception {
        return read(OPERATOR, PLANS).andExpect(status().isOk());
    }

    @Test
    void holdCoversThePlan() throws Exception {
        String small = plan("1", "3", "1");
        hold(released("INTERNAL_READY"), 100, null);
        plans().andExpect(jsonPath(row(small) + ".covered").value(true))
                .andExpect(jsonPath(row(small) + ".held.n").value(1.1813));
    }

    @Test
    void shortHoldShowsTheShortfall() throws Exception {
        String big = plan("2", "3", "1");
        hold(released("INTERNAL_READY"), 100, null);
        plans().andExpect(jsonPath(row(big) + ".covered").value(false))
                .andExpect(jsonPath(row(big) + ".shortfall.n").value(0.8187))
                .andExpect(jsonPath(row(big) + ".shortfall.p").value(0));
    }

    @Test
    void partlyTransferredHoldIsNotCountedTwice() throws Exception {
        String id = plan("10", "10", "10");
        String batch = released("INTERNAL_READY");
        String held = hold(batch, 100, null);
        String move = transfer(batch, 40).strip();
        send(SUPERVISOR, BASE + "/internal-transfers",
                move.substring(0, move.length() - 1) + ",\"reservationId\":\"" + held + "\"}")
                .andExpect(status().isCreated());
        plans().andExpect(jsonPath(row(id) + ".supplied.p").value(1.45))
                .andExpect(jsonPath(row(id) + ".held.p").value(2.175));
    }

    @Test
    void transferBeforeThePlanWasMadeCounts() throws Exception {
        moveToBlock(100);
        String id = plan("10", "10", "10");
        plans().andExpect(jsonPath(row(id) + ".supplied.p").value(3.625));
    }

    @Test
    void expiredBatchHoldDoesNotCount() throws Exception {
        String id = plan("1", "1", "1");
        String batch = released("INTERNAL_READY");
        hold(batch, 100, null);
        // the API only takes a future date, so the passed shelf life is written directly
        jdbc.update("insert into fertilizer_qa_logs (batch_id, farm_id, logged_on, curing_days, expires_on, logged_by)"
                        + " values (?::uuid, ?::uuid, current_date, 40, ?, ?::uuid)",
                batch, FARM, LocalDate.now().minusDays(1), SUPERVISOR);
        plans().andExpect(jsonPath(row(id) + ".held.p").value(0));
    }

    @Test
    void releasedHoldDoesNotCount() throws Exception {
        String id = plan("1", "1", "1");
        String held = hold(released("INTERNAL_READY"), 100, null);
        send(SUPERVISOR, BASE + "/reservations/" + held + "/release", "{}").andExpect(status().isOk());
        plans().andExpect(jsonPath(row(id) + ".held.p").value(0));
    }

    @Test
    void undatedHoldCountsForOnePlanOnly() throws Exception {
        String current = plan("10", "10", "10");
        String next = idOf(send(MANAGER, PLANS,
                planBody(LocalDate.now().plusDays(31), LocalDate.now().plusDays(120), "10", "10", "10")));
        hold(released("INTERNAL_READY"), 100, null);
        plans().andExpect(jsonPath(row(current) + ".held.p").value(3.625))
                .andExpect(jsonPath(row(next) + ".held.p").value(0));
    }

    @Test
    void datedHoldCountsForItsSeason() throws Exception {
        String current = plan("10", "10", "10");
        String next = idOf(send(MANAGER, PLANS,
                planBody(LocalDate.now().plusDays(31), LocalDate.now().plusDays(120), "10", "10", "10")));
        hold(released("INTERNAL_READY"), 100, LocalDate.now().plusDays(60));
        plans().andExpect(jsonPath(row(current) + ".held.p").value(0))
                .andExpect(jsonPath(row(next) + ".held.p").value(3.625));
    }

    @Test
    void overlappingPlanIsRefused() throws Exception {
        String first = plan("1", "1", "1");
        String body = planBody(LocalDate.now().plusDays(30), LocalDate.now().plusDays(60), "1", "1", "1");
        send(MANAGER, PLANS, body).andExpect(status().isConflict());
        send(MANAGER, PLANS + "/" + first + "/cancel", "{}").andExpect(status().isOk());
        send(MANAGER, PLANS, body).andExpect(status().isCreated());
    }

    @Test
    void badPlansAreRefused() throws Exception {
        send(MANAGER, PLANS, planBody(LocalDate.now(), LocalDate.now().minusDays(1), "1", "1", "1"))
                .andExpect(status().isBadRequest());
        send(MANAGER, PLANS, planBody(LocalDate.now(), LocalDate.now(), "0", "0", "0"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void onlyManagersPlan() throws Exception {
        String body = planBody(LocalDate.now(), LocalDate.now().plusDays(5), "1", "1", "1");
        send(SUPERVISOR, PLANS, body).andExpect(status().isForbidden());
        send(MANAGER, PLANS, body.replace(BLOCK, OTHER_FARM_BLOCK)).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ shortfall alert
    @Autowired NutrientPlanAlerts shortfalls;

    private final LocalDate starts = LocalDate.now().plusDays(60);
    private final LocalDate ends = LocalDate.now().plusDays(90);

    private String laterPlan() throws Exception {
        return idOf(send(MANAGER, PLANS, planBody(starts, ends, "2", "3", "1")));
    }

    private List<Map<String, Object>> alertsOf(String plan) {
        return jdbc.queryForList("select severity, status, occurrence_count, zone_id, details::text as details"
                + " from anomaly_alerts where code = 'NUTRIENT_PLAN_SHORT' and details->>'planId' = ?", plan);
    }

    private void assertResolved(String plan) {
        assertThat(alertsOf(plan)).singleElement()
                .satisfies(a -> assertThat(a.get("status")).isEqualTo("RESOLVED"));
    }

    @Test
    void warnsFromThirtyDaysBeforeTheSeason_onceADay() throws Exception {
        String plan = laterPlan();
        shortfalls.sweep(starts.minusDays(31));
        assertThat(alertsOf(plan)).isEmpty();

        shortfalls.sweep(starts.minusDays(30));
        shortfalls.sweep(starts.minusDays(30));
        assertThat(alertsOf(plan)).singleElement().satisfies(a -> {
            assertThat(a.get("severity")).isEqualTo("WARNING");
            assertThat(a.get("occurrence_count")).isEqualTo(1);
            assertThat(a.get("zone_id")).isNull();
            assertThat((String) a.get("details")).contains("blockCode", "shortN", "2027 A");
        });
    }

    @Test
    void shortfallResolvesWhenEnoughIsHeld() throws Exception {
        String plan = laterPlan();
        shortfalls.sweep(starts);
        hold(released("INTERNAL_READY"), 200, null);
        shortfalls.sweep(starts);
        assertResolved(plan);
    }

    @Test
    void shortfallResolvesWhenThePlanIsCancelled() throws Exception {
        String plan = laterPlan();
        shortfalls.sweep(starts);
        send(MANAGER, PLANS + "/" + plan + "/cancel", "{}").andExpect(status().isOk());
        shortfalls.sweep(starts);
        assertResolved(plan);
    }

    @Test
    void shortfallResolvesAfterTheSeason() throws Exception {
        String plan = laterPlan();
        shortfalls.sweep(ends);
        shortfalls.sweep(ends.plusDays(1));
        assertResolved(plan);
    }

    // ------------------------------------------------------------------ review fixes
    static final String HOLDS = BASE + "/reservations";

    @Test
    void aManagerOfOneFarmCannotChangeTheOrganizationsLimits() throws Exception {
        jdbc.update("insert into farm_memberships (farm_id, user_id, role) values (?::uuid, ?::uuid, 'manager')"
                + " on conflict (farm_id, user_id) do update set role = 'manager'", FARM, OPERATOR);
        send(OPERATOR, POLICY, policyBody(30, 30, LocalDate.now())).andExpect(status().isForbidden());
        read(OPERATOR, POLICY).andExpect(jsonPath("$.canEdit").value(false));
        read(MANAGER, POLICY).andExpect(jsonPath("$.canEdit").value(true));
    }

    @Test
    void activeBlockHoldsAreListed_soTheyCanStillBeUsedAfterAReload() throws Exception {
        String batch = released("INTERNAL_READY");
        String held = hold(batch, 100, null);
        read(OPERATOR, HOLDS).andExpect(status().isOk())
                .andExpect(jsonPath(row(held) + ".batchId").value(batch))
                .andExpect(jsonPath(row(held) + ".blockId").value(BLOCK))
                .andExpect(jsonPath(row(held) + ".outstanding").value(100.0));
        read(MANAGER, BRAVO + "/reservations").andExpect(status().isOk()).andExpect(jsonPath(row(held)).isEmpty());
        send(SUPERVISOR, BASE + "/internal-transfers", transfer(batch, 40).replace("}",
                ",\"reservationId\":\"" + held + "\"}")).andExpect(status().isCreated());
        read(OPERATOR, HOLDS).andExpect(jsonPath(row(held) + ".outstanding").value(60.0));
        send(SUPERVISOR, HOLDS + "/" + held + "/release", "{}").andExpect(status().isOk());
        read(OPERATOR, HOLDS).andExpect(jsonPath(row(held)).isEmpty());
    }

    /** 26 hours apart, so at any hour at least one of them is on another date than the server. */
    static final List<String> FAR_ZONES = List.of("Pacific/Kiritimati", "Etc/GMT+12");

    private LocalDate farmToday(String zone) {
        jdbc.update("update farms set timezone = ? where id = ?::uuid", zone, FARM);
        return LocalDate.now(ZoneId.of(zone));
    }

    @Test
    void entryDatesFollowTheFarmsCalendar() throws Exception {
        for (String zone : FAR_ZONES) {
            LocalDate today = farmToday(zone);
            send(SUPERVISOR, ENTRIES, entryBody("purchased_input", today, "1", "1", "1"))
                    .andExpect(status().isCreated());
            send(SUPERVISOR, ENTRIES, entryBody("purchased_input", today.plusDays(1), "1", "1", "1"))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void policyStartsOnTheFarmsCalendar() throws Exception {
        for (String zone : FAR_ZONES) {
            LocalDate today = farmToday(zone);
            // the append-only trigger forbids deletes; the scratch DB superuser may switch it off for one transaction
            jdbc.execute("set local session_replication_role = replica");
            jdbc.update("delete from fertilizer_policy_versions where organization_id = ?::uuid", ORG);
            jdbc.execute("set local session_replication_role = origin");
            policy(30, 30, today.plusDays(1));
            read(OPERATOR, POLICY).andExpect(jsonPath("$.current.isDefault").value(true));
            policy(31, 30, today);
            read(OPERATOR, POLICY).andExpect(jsonPath("$.current.minDaysSolid").value(31));
        }
    }
}
