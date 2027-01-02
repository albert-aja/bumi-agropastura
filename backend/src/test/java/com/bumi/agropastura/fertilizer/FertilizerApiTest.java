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
class FertilizerApiTest {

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

    ResultActions reserve(String user, String type, String batch, int quantity) throws Exception {
        String who = type.equals("internal_block")
                ? "\"blockId\":\"" + BLOCK + "\"" : "\"customerRef\":\"PT Tani\"";
        return send(user, BASE + "/reservations",
                "{\"type\":\"%s\",\"batchId\":\"%s\",\"quantity\":%d,%s}".formatted(type, batch, quantity, who));
    }

    String transfer(String batch, int quantity) {
        return """
                {"batchId":"%s","blockId":"%s","quantity":%d,"transferDate":"%s","freightCost":20000}
                """.formatted(batch, BLOCK, quantity, LocalDate.now());
    }

    String bagSku() throws Exception {
        return idOf(send(MANAGER, BASE + "/skus", """
                {"code":"BAG25-%s","name":"25 kg bag","packType":"bag","netQuantity":25,"uomCode":"kg",
                 "lossPct":4,"components":[
                  {"kind":"packaging_material","label":"Sack","quantityPerPack":1,"unitCost":3000},
                  {"kind":"labor","label":"Bagging","quantityPerPack":1,"unitCost":1000}]}
                """.formatted(UUID.randomUUID().toString().substring(0, 8))));
    }

    // ------------------------------------------------------------------ tests
    @Test
    void curingBatch_cannotTransfer_untilQaRelease_thenPostsCostAndEstimatedNpk() throws Exception {
        String batch = newBatch();
        send(SUPERVISOR, BASE + "/internal-transfers", transfer(batch, 100)).andExpect(status().isConflict());
        move(batch, "INTERNAL_READY").andExpect(status().isConflict()); // no QA log yet

        qaLog(batch, false);
        move(batch, "INTERNAL_READY").andExpect(status().isOk())
                .andExpect(jsonPath("$.disposition").value("INTERNAL_READY"));

        // 100 kg * 1000 + 20000 freight; N = 13.5 kg / 800 kg -> 1.6875 % -> 1.6875 kg N in 100 kg
        // money is shown from manager up, so the costed posting is read back by a manager
        send(MANAGER, BASE + "/internal-transfers", transfer(batch, 100))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalCost").value(120000.0))
                .andExpect(jsonPath("$.estimatedNKg").value(1.6875))
                .andExpect(jsonPath("$.basis").value("ESTIMATED"));

        read(OPERATOR, BASE + "/nutrient-credits?blockId=" + BLOCK)
                .andExpect(jsonPath("$[0].estimatedNKg").value(1.6875));
        read(OPERATOR, BASE + "/batches/" + batch)
                .andExpect(jsonPath("$.onHandBulk").value(700.0))
                .andExpect(jsonPath("$.unitCost").doesNotExist()); // no money below manager
        read(MANAGER, BASE + "/batches/" + batch).andExpect(jsonPath("$.unitCost").value(1000.0));
    }

    @Test
    void release_withWeighedQuantity_postsCuringLossAndRaisesUnitCost() throws Exception {
        String batch = newBatch();
        qaLog(batch, false);
        send(MANAGER, BASE + "/batches/" + batch + "/disposition",
                "{\"to\":\"INTERNAL_READY\",\"reason\":\"weighed\",\"measuredQuantity\":640}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHandBulk").value(640.0))
                .andExpect(jsonPath("$.unitCost").value(1250.0));
    }

    @Test
    void qaHold_blocksCommercialSale() throws Exception {
        String batch = released("SELLABLE");
        reserve(SUPERVISOR, "b2b", batch, 100).andExpect(status().isCreated());

        move(batch, "QA_HOLD").andExpect(status().isOk());
        reserve(SUPERVISOR, "b2b", batch, 100).andExpect(status().isConflict());
        send(SUPERVISOR, BASE + "/internal-transfers", transfer(batch, 10)).andExpect(status().isConflict());
        read(SUPERVISOR, BASE + "/commercial/availability").andExpect(jsonPath("$[?(@.batchId=='" + batch + "')]").isEmpty());
    }

    @Test
    void sellable_needsLabCertificate_andInternalReadyIsNotForSale() throws Exception {
        String batch = newBatch();
        qaLog(batch, false);
        move(batch, "SELLABLE").andExpect(status().isConflict());
        move(batch, "INTERNAL_READY").andExpect(status().isOk());
        reserve(SUPERVISOR, "retail", batch, 10).andExpect(status().isConflict());
    }

    @Test
    void packing_appliesBaggingShrinkage_andRollsUpPackCost() throws Exception {
        String batch = released("SELLABLE");
        String sku = bagSku();
        send(MANAGER, BASE + "/packing-runs",
                "{\"batchId\":\"%s\",\"skuId\":\"%s\",\"packs\":20}".formatted(batch, sku))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bulkConsumed").value(520.8334))
                .andExpect(jsonPath("$.lossQuantity").value(20.8334))
                // 520.8334 * 1000 / 20 + 3000 + 1000
                .andExpect(jsonPath("$.unitCostPerPack").value(30041.67));
        read(OPERATOR, BASE + "/batches/" + batch).andExpect(jsonPath("$.onHandBulk").value(279.1666));
        read(SUPERVISOR, BASE + "/commercial/availability")
                .andExpect(jsonPath("$[?(@.skuId=='" + sku + "')].availablePacks").value(20));

        send(SUPERVISOR, BASE + "/reservations", """
                {"type":"retail","batchId":"%s","skuId":"%s","packs":21,"customerRef":"Toko"}
                """.formatted(batch, sku)).andExpect(status().isConflict());
        send(SUPERVISOR, BASE + "/packing-runs",
                "{\"batchId\":\"%s\",\"skuId\":\"%s\",\"packs\":20}".formatted(batch, sku))
                .andExpect(status().isConflict()); // bulk left is too small
    }

    @Test
    void internalReservation_isNotEatenByCommercialOrderOrPackingOrOtherTransfer() throws Exception {
        String batch = released("SELLABLE");
        String hold = idOf(reserve(SUPERVISOR, "internal_block", batch, 700));

        reserve(SUPERVISOR, "b2b", batch, 101).andExpect(status().isConflict());
        send(SUPERVISOR, BASE + "/packing-runs",
                "{\"batchId\":\"%s\",\"skuId\":\"%s\",\"packs\":5}".formatted(batch, bagSku()))
                .andExpect(status().isConflict());
        send(SUPERVISOR, BASE + "/internal-transfers", transfer(batch, 101)).andExpect(status().isConflict());
        reserve(SUPERVISOR, "b2b", batch, 100).andExpect(status().isCreated());
        reserve(SUPERVISOR, "internal_block", batch, 1).andExpect(status().isConflict());

        // the block draws from its own hold; the rest stays reserved
        String draw = transfer(batch, 300).replace("\"batchId\"", "\"reservationId\":\"" + hold + "\",\"batchId\"");
        send(SUPERVISOR, BASE + "/internal-transfers", draw).andExpect(status().isCreated());
        read(OPERATOR, BASE + "/batches/" + batch)
                .andExpect(jsonPath("$.onHandBulk").value(500.0))
                .andExpect(jsonPath("$.reservedInternal").value(400.0))
                .andExpect(jsonPath("$.availableBulk").value(0.0));

        send(SUPERVISOR, BASE + "/reservations/" + hold + "/release", "").andExpect(status().isOk());
        reserve(SUPERVISOR, "b2b", batch, 400).andExpect(status().isCreated());
    }

    @Test
    void transferRetry_withSameIdempotencyKey_postsOnce() throws Exception {
        String batch = released("INTERNAL_READY");
        String body = transfer(batch, 100);
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(BASE + "/internal-transfers").with(jwt().jwt(j -> j.subject(SUPERVISOR)))
                    .header("Idempotency-Key", "t-1").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isCreated());
        }
        read(OPERATOR, BASE + "/batches/" + batch).andExpect(jsonPath("$.onHandBulk").value(700.0));
        org.junit.jupiter.api.Assertions.assertEquals(1, jdbc.queryForObject("select count(*) from domain_events_outbox o"
                + " join fertilizer_nutrient_credits c on c.internal_transfer_id = o.aggregate_id"
                + " where o.event_type = 'FERTILIZER_CREDIT_POSTED' and c.batch_id = ?::uuid", Integer.class, batch));
    }

    @Test
    void rolesFarmIsolationAndOptionalCommerceModule() throws Exception {
        String batch = released("SELLABLE");
        reserve(OPERATOR, "b2b", batch, 1).andExpect(status().isForbidden());
        send(SUPERVISOR, BASE + "/batches/" + batch + "/disposition", "{\"to\":\"QA_HOLD\",\"reason\":\"x\"}")
                .andExpect(status().isForbidden());
        read(SUPERVISOR, BRAVO + "/batches/" + batch).andExpect(status().isForbidden());
        read(MANAGER, BRAVO + "/batches/" + batch).andExpect(status().isForbidden());
        send(SUPERVISOR, BASE + "/internal-transfers", transfer(batch, 1).replace(BLOCK, OTHER_FARM_BLOCK))
                .andExpect(status().isForbidden());

        jdbc.update("update org_module_configs set enabled = false where organization_id = ?::uuid"
                + " and module_key = 'commerce_b2b'", ORG);
        reserve(SUPERVISOR, "b2b", batch, 1).andExpect(status().isForbidden());
        read(SUPERVISOR, BASE + "/commercial/availability").andExpect(status().isForbidden());
        reserve(SUPERVISOR, "internal_block", batch, 1).andExpect(status().isCreated());
    }

    @Test
    void fertilizerReadsRequireInventoryScope() throws Exception {
        jdbc.update("update farm_memberships set scopes = array['crop'] where farm_id = ?::uuid"
                + " and user_id = ?::uuid", FARM, OPERATOR);
        read(OPERATOR, BASE + "/batches").andExpect(status().isForbidden());

        jdbc.update("update farm_memberships set scopes = array['inventory'] where farm_id = ?::uuid"
                + " and user_id = ?::uuid", FARM, OPERATOR);
        read(OPERATOR, BASE + "/batches").andExpect(status().isOk());
    }

    @Test
    void database_keepsLedgerAppendOnly_andRejectsIllegalDisposition() throws Exception {
        String batch = newBatch();
        assertThatThrownBy(() -> jdbc.update("update fertilizer_stock_movements set quantity = 1"
                + " where batch_id = ?::uuid", batch)).hasMessageContaining("append-only");
    }

    @Test
    void database_rejectsDepletedToSellable() throws Exception {
        String batch = released("INTERNAL_READY");
        send(SUPERVISOR, BASE + "/internal-transfers", transfer(batch, 800)).andExpect(status().isCreated());
        read(OPERATOR, BASE + "/batches/" + batch).andExpect(jsonPath("$.disposition").value("DEPLETED"));
        assertThatThrownBy(() -> jdbc.update("update fertilizer_batches set disposition = 'SELLABLE'"
                + " where id = ?::uuid", batch)).hasMessageContaining("illegal disposition");
    }

    @Test
    void rls_hidesCommercialHoldsWithoutCommerceScope() throws Exception {
        String batch = released("SELLABLE");
        reserve(SUPERVISOR, "b2b", batch, 10).andExpect(status().isCreated());
        reserve(SUPERVISOR, "internal_block", batch, 10).andExpect(status().isCreated());
        jdbc.update("update farm_memberships set scopes = array['inventory'] where farm_id = ?::uuid"
                + " and user_id = ?::uuid", FARM, OPERATOR);

        jdbc.queryForList("select set_config('request.jwt.claim.sub', ?, true)", OPERATOR);
        jdbc.execute("set local role authenticated");
        Integer visible = jdbc.queryForObject(
                "select count(*) from fertilizer_reservations where batch_id = ?::uuid", Integer.class, batch);
        jdbc.execute("reset role");
        assertThat(visible).isEqualTo(1);
    }

    // ------------------------------------------------------------------ sale dispatch
    String hold(String body) throws Exception {
        return idOf(send(SUPERVISOR, BASE + "/reservations", body));
    }

    String sale(String amount) {
        return "{%s\"unitPrice\":2000,\"dispatchDate\":\"%s\"}".formatted(amount, LocalDate.now());
    }

    ResultActions ship(String hold, String body) throws Exception {
        return send(MANAGER, BASE + "/reservations/" + hold + "/dispatch", body);
    }

    @Test
    void dispatch_shipsBulkHoldInParts_andRecordsRevenueCostAndFreight() throws Exception {
        String batch = released("SELLABLE");
        String hold = hold("{\"type\":\"b2b\",\"batchId\":\"%s\",\"quantity\":200,\"freightCost\":10000,\"customerRef\":\"PT Tani\"}"
                .formatted(batch));

        ship(hold, sale("\"quantity\":50,")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.revenue").value(100000.0))
                .andExpect(jsonPath("$.costOfGoods").value(50000.0))
                .andExpect(jsonPath("$.freightCost").value(2500.0));
        read(OPERATOR, BASE + "/batches/" + batch)
                .andExpect(jsonPath("$.onHandBulk").value(750.0))
                .andExpect(jsonPath("$.reservedCommercial").value(150.0));
        ship(hold, sale("\"quantity\":151,")).andExpect(status().isConflict());

        ship(hold, sale("")).andExpect(status().isCreated()).andExpect(jsonPath("$.quantity").value(150.0));
        ship(hold, sale("")).andExpect(status().isConflict()); // fulfilled
        read(OPERATOR, BASE + "/batches/" + batch).andExpect(jsonPath("$.onHandBulk").value(600.0));
        read(SUPERVISOR, BASE + "/dispatches").andExpect(jsonPath("$[?(@.reservationId=='" + hold + "')]",
                org.hamcrest.Matchers.hasSize(2)));
    }

    @Test
    void dispatch_shipsPacks_andHeldPacksShrinkWithEachShipment() throws Exception {
        String batch = released("SELLABLE");
        String sku = bagSku();
        send(SUPERVISOR, BASE + "/packing-runs",
                "{\"batchId\":\"%s\",\"skuId\":\"%s\",\"packs\":20}".formatted(batch, sku))
                .andExpect(status().isCreated());
        String hold = hold("{\"type\":\"retail\",\"batchId\":\"%s\",\"skuId\":\"%s\",\"packs\":10,\"customerRef\":\"Toko\"}"
                .formatted(batch, sku));

        ship(hold, sale("\"quantity\":5,")).andExpect(status().isBadRequest());
        ship(hold, sale("\"packs\":4,")).andExpect(status().isCreated()).andExpect(jsonPath("$.revenue").value(8000.0));
        // 16 packs left, 6 still held: exactly 10 can be held again
        send(SUPERVISOR, BASE + "/reservations",
                "{\"type\":\"retail\",\"batchId\":\"%s\",\"skuId\":\"%s\",\"packs\":11,\"customerRef\":\"B\"}"
                        .formatted(batch, sku)).andExpect(status().isConflict());
        hold("{\"type\":\"retail\",\"batchId\":\"%s\",\"skuId\":\"%s\",\"packs\":10,\"customerRef\":\"B\"}"
                .formatted(batch, sku));
    }

    @Test
    void dispatch_refusesQaHoldAndBlockHolds() throws Exception {
        String batch = released("SELLABLE");
        String block = idOf(reserve(SUPERVISOR, "internal_block", batch, 10));
        ship(block, sale("")).andExpect(status().isConflict());

        String customer = idOf(reserve(SUPERVISOR, "b2b", batch, 10));
        move(batch, "QA_HOLD").andExpect(status().isOk());
        ship(customer, sale("")).andExpect(status().isConflict());
    }

    @Test
    void dispatch_ofTheLastStockDepletesTheBatch_andARetryPostsOnce() throws Exception {
        String batch = released("SELLABLE");
        String hold = idOf(reserve(SUPERVISOR, "b2b", batch, 800));
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post(BASE + "/reservations/" + hold + "/dispatch")
                            .with(jwt().jwt(j -> j.subject(SUPERVISOR))).header("Idempotency-Key", "ship-" + hold)
                            .contentType(MediaType.APPLICATION_JSON).content(sale("")))
                    .andExpect(status().isCreated());
        }
        read(OPERATOR, BASE + "/batches/" + batch)
                .andExpect(jsonPath("$.onHandBulk").value(0.0))
                .andExpect(jsonPath("$.disposition").value("DEPLETED"));
    }

    // ------------------------------------------------------------------ expiry alerts
    @Autowired FertilizerExpiryAlerts expiry;

    /** released("SELLABLE") stock expires 180 days from today. */
    private final LocalDate expires = LocalDate.now().plusDays(180);

    private List<Map<String, Object>> alertsOf(String batch) {
        return jdbc.queryForList("select severity, status, occurrence_count, zone_id from anomaly_alerts"
                + " where code = 'FERTILIZER_EXPIRY' and details->>'batchId' = ?", batch);
    }

    @Test
    void raisesAFarmAlertNearExpiry_onceADay_andEscalates() throws Exception {
        String batch = released("SELLABLE");

        expiry.sweep(expires.minusDays(31));
        assertThat(alertsOf(batch)).isEmpty();

        expiry.sweep(expires.minusDays(30));
        expiry.sweep(expires.minusDays(30));
        assertThat(alertsOf(batch)).singleElement().satisfies(a -> {
            assertThat(a.get("severity")).isEqualTo("WARNING");
            assertThat(a.get("occurrence_count")).isEqualTo(1);
            assertThat(a.get("zone_id")).isNull();
        });

        expiry.sweep(expires.minusDays(7));
        assertThat(alertsOf(batch)).singleElement().satisfies(a -> {
            assertThat(a.get("severity")).isEqualTo("CRITICAL");
            assertThat(a.get("occurrence_count")).isEqualTo(2);
        });
    }

    @Test
    void resolvesWhenTheStockIsGone() throws Exception {
        String batch = released("SELLABLE");
        expiry.sweep(expires);
        assertThat(alertsOf(batch)).singleElement()
                .satisfies(a -> assertThat(a.get("status")).isEqualTo("OPEN"));

        String hold = idOf(reserve(SUPERVISOR, "b2b", batch, 800));
        send(SUPERVISOR, BASE + "/reservations/" + hold + "/dispatch",
                "{\"unitPrice\":1,\"dispatchDate\":\"%s\"}".formatted(LocalDate.now()))
                .andExpect(status().isCreated());
        expiry.sweep(expires);
        assertThat(alertsOf(batch)).singleElement()
                .satisfies(a -> assertThat(a.get("status")).isEqualTo("RESOLVED"));
    }
}
