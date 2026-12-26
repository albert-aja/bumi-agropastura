package com.bumi.agropastura.inventory;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.inventory.InventoryDtos.ReceiptRequest;
import com.bumi.agropastura.service.IdempotencyService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Generic inventory (D6): receipts, FEFO issue, reservations holding stock, transfers, adjustments. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class InventoryApiTest {

    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String BASE = "/api/v1/farms/" + FARM + "/inventory";
    static final String SUPERVISOR = "b0000000-0000-0000-0000-000000000003";
    static final String OPERATOR = "b0000000-0000-0000-0000-000000000004";
    static final String ORG = "a0000000-0000-0000-0000-000000000001";
    static final String OTHER_FARM = "c0000000-0000-0000-0000-000000000002";
    static final String ZONE = "e0000000-0000-0000-0000-000000000001";
    static final String OTHER_FARM_ZONE = "e0000000-0000-0000-0000-000000000004";
    static final String HERD = "00000000-0000-0000-0012-000000000101";
    static final String WORK_ORDER = "00000000-0000-0000-0010-000000000101";

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired IdempotencyService idempotency;
    @Autowired InventoryService inventory;

    @BeforeEach
    void enableInventory() {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key = 'inventory'", ORG);
    }

    // ------------------------------------------------------------------ helpers

    ResultActions send(String user, String url, String body) throws Exception {
        return mvc.perform(post(url).with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    ResultActions send(String user, String url, String key, String body) throws Exception {
        return mvc.perform(post(url).with(jwt().jwt(j -> j.subject(user))).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    static String issueBody(String item, String quantity, String type, String reference) {
        return "{\"itemId\":\"" + item + "\",\"quantity\":" + quantity + ",\"referenceType\":\"" + type
                + "\",\"referenceId\":\"" + reference + "\"}";
    }

    int ledgerRows(String item, String movement) {
        return jdbc.queryForObject("select count(*) from inv_ledger where item_id = ?::uuid and movement_type = ?",
                Integer.class, item, movement);
    }

    int keyRows(String key) {
        return jdbc.queryForObject("select count(*) from api_idempotency_keys where idempotency_key = ?",
                Integer.class, key);
    }

    static String bodyOf(ResultActions r) throws Exception {
        return r.andReturn().getResponse().getContentAsString();
    }

    ResultActions read(String user, String url) throws Exception {
        return mvc.perform(get(url).with(jwt().jwt(j -> j.subject(user))));
    }

    String idOf(ResultActions r) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }

    @Test
    void inventoryReadsRequireInventoryScope() throws Exception {
        jdbc.update("update farm_memberships set scopes = array['crop'] where farm_id = ?::uuid"
                + " and user_id = ?::uuid", FARM, OPERATOR);
        read(OPERATOR, BASE + "/stock").andExpect(status().isForbidden());

        jdbc.update("update farm_memberships set scopes = array['inventory'] where farm_id = ?::uuid"
                + " and user_id = ?::uuid", FARM, OPERATOR);
        read(OPERATOR, BASE + "/stock").andExpect(status().isOk());
    }

    String newWarehouse() throws Exception {
        return idOf(send(SUPERVISOR, BASE + "/warehouses",
                "{\"code\":\"WH-" + suffix() + "\",\"name\":\"Store\"}"));
    }

    String newBin() throws Exception {
        return bin(newWarehouse(), "A1");
    }

    String bin(String warehouse, String code) throws Exception {
        return idOf(send(SUPERVISOR, BASE + "/bins", "{\"warehouseId\":\"" + warehouse
                + "\",\"code\":\"" + code + "\"}"));
    }

    String newItem() throws Exception {
        return idOf(send(SUPERVISOR, BASE + "/items",
                "{\"code\":\"ITM-" + suffix() + "\",\"name\":\"Urea\",\"category\":\"fertilizer\",\"uomCode\":\"kg\"}"));
    }

    String receipt(String item, String bin, String lot, LocalDate expires, int qty) throws Exception {
        String exp = expires == null ? "null" : "\"" + expires + "\"";
        return idOf(send(SUPERVISOR, BASE + "/receipts", "{\"itemId\":\"" + item + "\",\"binId\":\"" + bin
                + "\",\"lotCode\":\"" + lot + "\",\"expiresOn\":" + exp + ",\"quantity\":" + qty + "}"));
    }

    static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    // ------------------------------------------------------------------ tests

    @Test
    void issueTakesEarliestExpiryFirst() throws Exception {
        String bin = newBin();
        String item = newItem();
        String late = receipt(item, bin, "L-LATE", LocalDate.now().plusDays(200), 10);
        String early = receipt(item, bin, "L-EARLY", LocalDate.now().plusDays(20), 4);

        send(SUPERVISOR, BASE + "/receipts", "{\"itemId\":\"" + item + "\",\"binId\":\"" + bin
                + "\",\"lotCode\":\"L-EARLY\",\"expiresOn\":\"" + LocalDate.now().plusDays(20)
                + "\",\"quantity\":1}").andExpect(status().isCreated());

        send(OPERATOR, BASE + "/issues", "{\"itemId\":\"" + item
                + "\",\"quantity\":6,\"referenceType\":\"zone\",\"referenceId\":\"" + ZONE + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allocations.length()").value(2))
                .andExpect(jsonPath("$.allocations[0].lotId").value(early))
                .andExpect(jsonPath("$.allocations[0].quantity").value(5))
                .andExpect(jsonPath("$.allocations[1].lotId").value(late))
                .andExpect(jsonPath("$.allocations[1].quantity").value(1));
    }

    @Test
    void overIssueIsRefused() throws Exception {
        String bin = newBin();
        String item = newItem();
        receipt(item, bin, "L-1", null, 5);

        send(OPERATOR, BASE + "/issues", "{\"itemId\":\"" + item
                + "\",\"quantity\":6,\"referenceType\":\"zone\",\"referenceId\":\"" + ZONE + "\"}")
                .andExpect(status().isConflict());
    }

    @Test
    void reservationHoldsStockFromOtherConsumers() throws Exception {
        String bin = newBin();
        String item = newItem();
        receipt(item, bin, "L-1", LocalDate.now().plusDays(60), 10);

        String res = idOf(send(SUPERVISOR, BASE + "/reservations", "{\"itemId\":\"" + item
                + "\",\"quantity\":8,\"referenceType\":\"herd\",\"referenceId\":\"" + HERD + "\"}"));

        // only 2 are free for anyone else
        send(OPERATOR, BASE + "/issues", "{\"itemId\":\"" + item
                + "\",\"quantity\":3,\"referenceType\":\"zone\",\"referenceId\":\"" + ZONE + "\"}")
                .andExpect(status().isConflict());

        // the holder draws its own hold and fulfils it
        send(OPERATOR, BASE + "/issues", "{\"itemId\":\"" + item
                + "\",\"quantity\":8,\"referenceType\":\"herd\",\"referenceId\":\"" + HERD
                + "\",\"reservationId\":\"" + res + "\"}")
                .andExpect(status().isOk());

        read(OPERATOR, BASE + "/reservations").andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("fulfilled"));
    }

    @Test
    void releasedReservationGivesStockBack() throws Exception {
        String bin = newBin();
        String item = newItem();
        receipt(item, bin, "L-1", null, 10);
        String res = idOf(send(SUPERVISOR, BASE + "/reservations", "{\"itemId\":\"" + item
                + "\",\"quantity\":10,\"referenceType\":\"zone\",\"referenceId\":\"" + ZONE + "\"}"));

        send(SUPERVISOR, BASE + "/reservations/" + res + "/release", "").andExpect(status().isOk());

        send(OPERATOR, BASE + "/issues", "{\"itemId\":\"" + item
                + "\",\"quantity\":10,\"referenceType\":\"zone\",\"referenceId\":\"" + ZONE + "\"}")
                .andExpect(status().isOk());
    }

    @Test
    void expiryOfExistingLotCannotChange() throws Exception {
        String bin = newBin();
        String item = newItem();
        receipt(item, bin, "L-1", LocalDate.now().plusDays(30), 2);

        send(SUPERVISOR, BASE + "/receipts", "{\"itemId\":\"" + item + "\",\"binId\":\"" + bin
                + "\",\"lotCode\":\"L-1\",\"expiresOn\":\"" + LocalDate.now().plusDays(90)
                + "\",\"quantity\":2}").andExpect(status().isConflict());
    }

    @Test
    void transferKeepsTotalAndAdjustmentCannotGoNegative() throws Exception {
        String warehouse = newWarehouse();
        String binA = bin(warehouse, "A1");
        String binB = bin(warehouse, "B2");
        String item = newItem();
        String lot = receipt(item, binA, "L-1", null, 7);

        send(OPERATOR, BASE + "/transfers", "{\"itemId\":\"" + item + "\",\"lotId\":\"" + lot
                + "\",\"fromBinId\":\"" + binA + "\",\"toBinId\":\"" + binB + "\",\"quantity\":3}")
                .andExpect(status().isCreated());

        send(SUPERVISOR, BASE + "/adjustments", "{\"itemId\":\"" + item + "\",\"lotId\":\"" + lot
                + "\",\"binId\":\"" + binB + "\",\"quantity\":-4,\"reason\":\"count\"}")
                .andExpect(status().isConflict());

        String stock = read(OPERATOR, BASE + "/stock").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Number> onHand = JsonPath.read(stock, "$[?(@.itemId == '" + item + "')].onHand");
        assertThat(onHand.get(0).intValue()).isEqualTo(7);
    }

    // ------------------------------------------------------------------ idempotency

    @Test
    void replayGivesTheFirstAnswerAndOneDeduction() throws Exception {
        String bin = newBin();
        String item = newItem();
        receipt(item, bin, "L-1", null, 10);
        String key = UUID.randomUUID().toString();
        String body = issueBody(item, "2.50", "zone", ZONE);

        String first = bodyOf(send(OPERATOR, BASE + "/issues", key, body).andExpect(status().isOk()));
        String again = bodyOf(send(OPERATOR, BASE + "/issues", key, body).andExpect(status().isOk()));

        assertThat(again).isEqualTo(first).contains("allocations");
        assertThat(ledgerRows(item, "issue")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from domain_events_outbox where event_type = 'INVENTORY_ISSUED'"
                + " and aggregate_id in (select id from inv_ledger where item_id = ?::uuid and movement_type = 'issue')"
                + " and payload->>'itemId' = ?", Integer.class, item, item)).isEqualTo(1);
    }

    @Test
    void everyMovementAndReservationReplays() throws Exception {
        String warehouse = newWarehouse();
        String binA = bin(warehouse, "A1");
        String binB = bin(warehouse, "B2");
        String item = newItem();
        String lot = receipt(item, binA, "L-1", null, 10);
        String common = "{\"itemId\":\"" + item + "\",\"lotId\":\"" + lot + "\",";

        assertReplays("/receipts", "{\"itemId\":\"" + item + "\",\"binId\":\"" + binA
                + "\",\"lotCode\":\"L-1\",\"quantity\":3}");
        assertReplays("/transfers", common + "\"fromBinId\":\"" + binA + "\",\"toBinId\":\"" + binB
                + "\",\"quantity\":2}");
        assertReplays("/adjustments", common + "\"binId\":\"" + binA + "\",\"quantity\":-1,\"reason\":\"count\"}");
        assertReplays("/reservations", issueBody(item, "4", "work_order", WORK_ORDER));

        assertThat(ledgerRows(item, "receipt")).isEqualTo(2);
        assertThat(ledgerRows(item, "transfer_out")).isEqualTo(1);
        assertThat(ledgerRows(item, "transfer_in")).isEqualTo(1);
        assertThat(ledgerRows(item, "adjustment")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from inv_reservations where item_id = ?::uuid",
                Integer.class, item)).isEqualTo(1);
    }

    void assertReplays(String path, String body) throws Exception {
        String key = UUID.randomUUID().toString();
        String first = bodyOf(send(SUPERVISOR, BASE + path, key, body).andExpect(status().isCreated()));
        String again = bodyOf(send(SUPERVISOR, BASE + path, key, body).andExpect(status().isCreated()));
        assertThat(again).as(path).isEqualTo(first);
    }

    @Test
    void sameKeyWithAnotherPayloadIsRefused() throws Exception {
        String bin = newBin();
        String item = newItem();
        receipt(item, bin, "L-1", null, 10);
        String key = UUID.randomUUID().toString();

        send(OPERATOR, BASE + "/issues", key, issueBody(item, "2", "zone", ZONE)).andExpect(status().isOk());
        send(OPERATOR, BASE + "/issues", key, issueBody(item, "3", "zone", ZONE)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

        assertThat(ledgerRows(item, "issue")).isEqualTo(1);
    }

    @Test
    void keyMustBe1To128Characters() throws Exception {
        String body = issueBody(newItem(), "1", "zone", ZONE);
        send(OPERATOR, BASE + "/issues", " ", body).andExpect(status().isBadRequest());
        send(OPERATOR, BASE + "/issues", "k".repeat(129), body).andExpect(status().isBadRequest());
    }

    // The next three need real commits and rollbacks, so they run outside the test transaction. Stock rows are
    // append-only and stay behind under fresh codes; only the keys are removed.

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void failedRequestCanBeRetriedWithTheSameKey() throws Exception {
        String bin = newBin();
        String item = newItem();
        String key = UUID.randomUUID().toString();
        String body = issueBody(item, "4", "zone", ZONE);
        try {
            send(OPERATOR, BASE + "/issues", key, body).andExpect(status().isConflict());
            assertThat(keyRows(key)).isZero();

            receipt(item, bin, "L-1", null, 10);
            send(OPERATOR, BASE + "/issues", key, body).andExpect(status().isOk());
            assertThat(ledgerRows(item, "issue")).isEqualTo(1);
            assertThat(keyRows(key)).isEqualTo(1);
        } finally {
            jdbc.update("delete from api_idempotency_keys where idempotency_key = ?", key);
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void failureAfterTheLedgerWriteRollsBackStockAndKey() throws Exception {
        String bin = newBin();
        String item = newItem();
        String key = UUID.randomUUID().toString();
        ReceiptRequest r = new ReceiptRequest(UUID.fromString(item), UUID.fromString(bin), "L-1", null, BigDecimal.TEN);

        assertThatThrownBy(() -> idempotency.executeAtomic(UUID.fromString(FARM), UUID.fromString(SUPERVISOR),
                "POST /inventory/receipts", key, r, 201, () -> {
                    inventory.receive(UUID.fromString(FARM), UUID.fromString(ORG), UUID.fromString(SUPERVISOR), r);
                    assertThat(ledgerRows(item, "receipt")).isEqualTo(1);
                    throw new IllegalStateException("late failure");
                }, IdDto.class)).hasMessage("late failure");

        assertThat(ledgerRows(item, "receipt")).isZero();
        assertThat(keyRows(key)).isZero();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentRetriesDeductOnce() throws Exception {
        String bin = newBin();
        String item = newItem();
        receipt(item, bin, "L-1", null, 100);
        String key = UUID.randomUUID().toString();
        String body = issueBody(item, "4", "zone", ZONE);
        int callers = 6;
        CyclicBarrier start = new CyclicBarrier(callers);
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        try {
            List<Future<MockHttpServletResponse>> calls = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                calls.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return send(OPERATOR, BASE + "/issues", key, body).andReturn().getResponse();
                }));
            }
            Set<String> answers = new HashSet<>();
            for (Future<MockHttpServletResponse> call : calls) {
                MockHttpServletResponse r = call.get(30, TimeUnit.SECONDS);
                assertThat(r.getStatus()).isEqualTo(200);
                answers.add(r.getContentAsString());
            }
            assertThat(answers).hasSize(1);
            assertThat(ledgerRows(item, "issue")).isEqualTo(1);
        } finally {
            pool.shutdownNow();
            jdbc.update("delete from api_idempotency_keys where idempotency_key = ?", key);
        }
    }

    // ------------------------------------------------------------------ references

    @Test
    void consumerMustExistOnThisFarm() throws Exception {
        String bin = newBin();
        String item = newItem();
        receipt(item, bin, "L-1", null, 10);
        String otherPen = jdbc.queryForObject("insert into livestock_pens (farm_id, code, name)"
                + " values (?::uuid, ?, 'Other') returning id::text", String.class, OTHER_FARM, "P-" + suffix());
        String otherHerd = jdbc.queryForObject("insert into animal_groups (farm_id, code, name, species, pen_id,"
                + " initial_head) values (?::uuid, ?, 'Other', 'cattle', ?::uuid, 1) returning id::text",
                String.class, OTHER_FARM, "G-" + suffix(), otherPen);
        String otherOrder = jdbc.queryForObject("insert into work_orders (farm_id, title, created_by)"
                + " values (?::uuid, 'Other', ?::uuid) returning id::text", String.class, OTHER_FARM, SUPERVISOR);

        for (String[] ref : new String[][]{{"zone", OTHER_FARM_ZONE}, {"herd", otherHerd}, {"work_order", otherOrder},
                {"zone", UUID.randomUUID().toString()}, {"herd", UUID.randomUUID().toString()},
                {"work_order", UUID.randomUUID().toString()}, {"zone", HERD}}) {
            String body = issueBody(item, "1", ref[0], ref[1]);
            send(OPERATOR, BASE + "/issues", body).andExpect(status().isNotFound());
            send(SUPERVISOR, BASE + "/reservations", body).andExpect(status().isNotFound());
        }
        for (String type : new String[]{"manual", "reservation"}) {
            send(OPERATOR, BASE + "/issues", issueBody(item, "1", type, ZONE)).andExpect(status().isBadRequest());
        }
        assertThat(ledgerRows(item, "issue")).isZero();

        for (String[] ref : new String[][]{{"zone", ZONE}, {"herd", HERD}, {"work_order", WORK_ORDER}}) {
            String body = issueBody(item, "1", ref[0], ref[1]);
            send(OPERATOR, BASE + "/issues", body).andExpect(status().isOk());
            send(SUPERVISOR, BASE + "/reservations", body).andExpect(status().isCreated());
        }
    }

    // ------------------------------------------------------------------ movement filters and paging

    @Test
    void movementsFilterByTextAndType() throws Exception {
        String bin = newBin();
        String code = "FLT-" + suffix();
        String item = idOf(send(SUPERVISOR, BASE + "/items",
                "{\"code\":\"" + code + "\",\"name\":\"FilterItem\",\"category\":\"fertilizer\",\"uomCode\":\"kg\"}"));
        receipt(item, bin, "L-FLT", null, 10);
        send(OPERATOR, BASE + "/issues", issueBody(item, "3", "zone", ZONE)).andExpect(status().isOk());

        read(OPERATOR, BASE + "/movements?q=" + code.toLowerCase())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        read(OPERATOR, BASE + "/movements?q=" + code.toLowerCase() + "&type=issue")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].quantity").value(-3));
    }

    @Test
    void movementsTreatPercentAsText() throws Exception {
        String bin = newBin();
        String item = newItem();
        receipt(item, bin, "L-PCT", null, 5);
        read(OPERATOR, BASE + "/movements?q=%25")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void movementsUseTheFarmDay() throws Exception {
        jdbc.update("update farms set timezone = 'Asia/Jakarta' where id = ?::uuid", FARM);
        String bin = newBin();
        String code = "TZ-" + suffix();
        String item = idOf(send(SUPERVISOR, BASE + "/items",
                "{\"code\":\"" + code + "\",\"name\":\"TzItem\",\"category\":\"fertilizer\",\"uomCode\":\"kg\"}"));
        String lot = jdbc.queryForObject(
                "insert into inv_lots (organization_id, farm_id, item_id, lot_code, created_by)"
                        + " values (?::uuid, ?::uuid, ?::uuid, 'L-TZ', ?::uuid) returning id::text",
                String.class, ORG, FARM, item, SUPERVISOR);
        // 2026-03-04T17:30:00Z = 2026-03-05 00:30 in Asia/Jakarta (UTC+7); inv_ledger is append-only so insert directly
        jdbc.update("insert into inv_ledger (farm_id, item_id, lot_id, bin_id, movement_type, quantity, recorded_by, created_at)"
                        + " values (?::uuid, ?::uuid, ?::uuid, ?::uuid, 'receipt', 4, ?::uuid, '2026-03-04T17:30:00Z'::timestamptz)",
                FARM, item, lot, bin, SUPERVISOR);

        read(OPERATOR, BASE + "/movements?q=" + code + "&from=2026-03-05&to=2026-03-05")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        read(OPERATOR, BASE + "/movements?q=" + code + "&to=2026-03-04")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void movementsPageWithoutRepeats() throws Exception {
        String bin = newBin();
        String code = "PG-" + suffix();
        String item = idOf(send(SUPERVISOR, BASE + "/items",
                "{\"code\":\"" + code + "\",\"name\":\"PageItem\",\"category\":\"fertilizer\",\"uomCode\":\"kg\"}"));
        receipt(item, bin, "L-1", null, 1);
        receipt(item, bin, "L-2", null, 2);
        receipt(item, bin, "L-3", null, 3);

        List<String> p1 = JsonPath.read(bodyOf(read(OPERATOR, BASE + "/movements?q=" + code + "&limit=2&offset=0")), "$[*].id");
        List<String> p2 = JsonPath.read(bodyOf(read(OPERATOR, BASE + "/movements?q=" + code + "&limit=2&offset=2")), "$[*].id");
        assertThat(p1).hasSize(2);
        assertThat(p2).hasSize(1);
        Set<String> ids = new HashSet<>(p1);
        ids.addAll(p2);
        assertThat(ids).hasSize(3);
    }
}
