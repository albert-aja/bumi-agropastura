package com.bumi.agropastura.inventory;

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
import java.util.UUID;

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

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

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

    ResultActions read(String user, String url) throws Exception {
        return mvc.perform(get(url).with(jwt().jwt(j -> j.subject(user))));
    }

    String idOf(ResultActions r) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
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
                + "\",\"quantity\":6,\"referenceType\":\"zone\",\"referenceId\":\"" + UUID.randomUUID() + "\"}")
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
                + "\",\"quantity\":6,\"referenceType\":\"zone\",\"referenceId\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isConflict());
    }

    @Test
    void reservationHoldsStockFromOtherConsumers() throws Exception {
        String bin = newBin();
        String item = newItem();
        receipt(item, bin, "L-1", LocalDate.now().plusDays(60), 10);

        String res = idOf(send(SUPERVISOR, BASE + "/reservations", "{\"itemId\":\"" + item
                + "\",\"quantity\":8,\"referenceType\":\"herd\",\"referenceId\":\"" + UUID.randomUUID() + "\"}"));

        // only 2 are free for anyone else
        send(OPERATOR, BASE + "/issues", "{\"itemId\":\"" + item
                + "\",\"quantity\":3,\"referenceType\":\"zone\",\"referenceId\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isConflict());

        // the holder draws its own hold and fulfils it
        send(OPERATOR, BASE + "/issues", "{\"itemId\":\"" + item
                + "\",\"quantity\":8,\"referenceType\":\"herd\",\"referenceId\":\"" + UUID.randomUUID()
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
                + "\",\"quantity\":10,\"referenceType\":\"zone\",\"referenceId\":\"" + UUID.randomUUID() + "\"}"));

        send(SUPERVISOR, BASE + "/reservations/" + res + "/release", "").andExpect(status().isOk());

        send(OPERATOR, BASE + "/issues", "{\"itemId\":\"" + item
                + "\",\"quantity\":10,\"referenceType\":\"zone\",\"referenceId\":\"" + UUID.randomUUID() + "\"}")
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
        java.util.List<Number> onHand = JsonPath.read(stock, "$[?(@.itemId == '" + item + "')].onHand");
        org.assertj.core.api.Assertions.assertThat(onHand.get(0).intValue()).isEqualTo(7);
    }
}
