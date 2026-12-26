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
}
