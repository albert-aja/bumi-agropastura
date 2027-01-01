package com.bumi.agropastura.procurement;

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

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The whole flow: request, order, delivery, scorecard, then a stock count. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class ProcurementApiTest {

    static final String FARM = "c0000000-0000-0000-0000-000000000001";
    static final String PRC = "/api/v1/farms/" + FARM + "/procurement";
    static final String INV = "/api/v1/farms/" + FARM + "/inventory";
    static final String BOSS = "b0000000-0000-0000-0000-000000000003";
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

    String item;
    String bin;
    String supplier;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.update("update org_module_configs set enabled = true where organization_id = ?::uuid"
                + " and module_key = 'inventory'", ORG);
        role("manager");
        String tag = UUID.randomUUID().toString().substring(0, 8);
        String warehouse = id(send(BOSS, INV + "/warehouses", "{\"code\":\"WH-" + tag + "\",\"name\":\"Store\"}"));
        bin = id(send(BOSS, INV + "/bins", "{\"warehouseId\":\"" + warehouse + "\",\"code\":\"A1\"}"));
        item = id(send(BOSS, INV + "/items", "{\"code\":\"ITM-" + tag
                + "\",\"name\":\"Feed\",\"category\":\"feed\",\"uomCode\":\"kg\"}"));
        supplier = id(send(BOSS, PRC + "/suppliers",
                "{\"code\":\"S-" + tag + "\",\"name\":\"Supplier\",\"partyKind\":\"supplier\"}"));
    }

    void role(String role) {
        jdbc.update("update farm_memberships set role = ? where farm_id = ?::uuid and user_id = ?::uuid",
                role, FARM, BOSS);
    }

    ResultActions send(String user, String url, String body) throws Exception {
        return mvc.perform(post(url).with(jwt().jwt(j -> j.subject(user)))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    ResultActions read(String user, String url) throws Exception {
        return mvc.perform(get(url).with(jwt().jwt(j -> j.subject(user))));
    }

    static String text(ResultActions r, String path) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), path);
    }

    static String id(ResultActions r) throws Exception {
        return text(r.andExpect(status().is2xxSuccessful()), "$.id");
    }

    ResultActions order(String requestLine) throws Exception {
        String line = requestLine == null ? "" : ",\"requestLineId\":\"" + requestLine + "\"";
        return send(BOSS, PRC + "/orders", "{\"orderCode\":\"PO-" + UUID.randomUUID().toString().substring(0, 8)
                + "\",\"supplierId\":\"" + supplier + "\",\"orderDate\":\"" + LocalDate.now()
                + "\",\"lines\":[{\"itemId\":\"" + item + "\",\"quantity\":100,\"unitPriceIdr\":900" + line + "}]}");
    }

    String deliver(String receiptId, String order, String line, int accepted) throws Exception {
        return id(send(OPERATOR, PRC + "/receipts", "{\"id\":\"" + receiptId + "\",\"orderId\":\"" + order
                + "\",\"deliveredOn\":\"" + LocalDate.now() + "\",\"lines\":[{\"orderLineId\":\"" + line
                + "\",\"acceptedQty\":" + accepted + ",\"rejectedQty\":0,\"lotCode\":\"L1\",\"binId\":\"" + bin
                + "\"}]}"));
    }

    int stockRows() {
        return jdbc.queryForObject("select count(*) from inv_ledger where item_id = ?::uuid", Integer.class, item);
    }

    @Test
    void requestOrderDeliveryAndScorecard() throws Exception {
        ResultActions request = send(BOSS, PRC + "/requests",
                "{\"lines\":[{\"itemId\":\"" + item + "\",\"quantity\":100}]}").andExpect(status().isCreated());
        String requestId = text(request, "$.id");
        String requestLine = text(request, "$.lines[0].id");
        order(requestLine).andExpect(status().isConflict());
        send(BOSS, PRC + "/requests/" + requestId + "/submit", "{}").andExpect(status().isOk());
        role("supervisor");
        send(BOSS, PRC + "/requests/" + requestId + "/approve", "{}").andExpect(status().isForbidden());
        role("manager");
        send(BOSS, PRC + "/requests/" + requestId + "/approve", "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.samePerson").value(true));

        ResultActions created = order(requestLine).andExpect(status().isCreated());
        String orderId = text(created, "$.id");
        String line = text(created, "$.lines[0].id");
        order(requestLine).andExpect(status().isConflict());
        send(BOSS, PRC + "/orders/" + orderId + "/confirm", "{}").andExpect(status().isOk());

        role("supervisor");
        read(OPERATOR, PRC + "/orders").andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id=='" + orderId + "')].lines[0].unitPriceIdr").value(
                        org.hamcrest.Matchers.contains(org.hamcrest.Matchers.nullValue())));

        String receiptId = UUID.randomUUID().toString();
        deliver(receiptId, orderId, line, 100);
        deliver(receiptId, orderId, line, 100);
        assertThat(stockRows()).isZero();

        send(BOSS, PRC + "/receipts/" + receiptId + "/confirm", "{}").andExpect(status().is4xxClientError());
        send(OPERATOR, PRC + "/receipts/" + receiptId + "/confirm", "{\"noPhotoReason\":\"rain\"}")
                .andExpect(status().isForbidden());
        send(BOSS, PRC + "/receipts/" + receiptId + "/confirm", "{\"noPhotoReason\":\"rain\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("confirmed"));
        send(BOSS, PRC + "/receipts/" + receiptId + "/confirm", "{\"noPhotoReason\":\"rain\"}")
                .andExpect(status().isConflict());
        assertThat(stockRows()).isEqualTo(1);

        read(BOSS, PRC + "/suppliers/scorecards").andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.supplierId=='" + supplier + "')].finishedOrders").value(1));
        read(OPERATOR, PRC + "/suppliers/scorecards").andExpect(status().isForbidden());
        read(BOSS, PRC + "/suggestions").andExpect(status().isOk());
    }

    @Test
    void blindCountPostsOneAdjustment() throws Exception {
        String lot = id(send(BOSS, INV + "/receipts", "{\"itemId\":\"" + item + "\",\"binId\":\"" + bin
                + "\",\"lotCode\":\"C1\",\"quantity\":50}"));
        lot = jdbc.queryForObject("select id::text from inv_lots where item_id = ?::uuid", String.class, item);
        role("supervisor");
        read(OPERATOR, INV + "/count-sheet").andExpect(status().isOk())
                .andExpect(jsonPath("$[0].onHand").doesNotExist());

        String countId = UUID.randomUUID().toString();
        String body = "{\"id\":\"" + countId + "\",\"binId\":\"" + bin + "\",\"countedAt\":\"" + Instant.now()
                + "\",\"lines\":[{\"lotId\":\"" + lot + "\",\"itemId\":\"" + item + "\",\"countedQty\":47}]}";
        ResultActions submitted = send(OPERATOR, INV + "/counts", body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.lines[0].bookAtCount").value(org.hamcrest.Matchers.nullValue()));
        String lineId = text(submitted, "$.lines[0].id");
        send(OPERATOR, INV + "/counts", body).andExpect(status().isCreated());
        assertThat(stockRows()).isEqualTo(1);

        String post = "{\"lines\":[{\"lineId\":\"" + lineId + "\",\"apply\":true}]}";
        send(OPERATOR, INV + "/counts/" + countId + "/post", post).andExpect(status().isForbidden());
        send(BOSS, INV + "/counts/" + countId + "/post", "{\"lines\":[]}").andExpect(status().isBadRequest());
        send(BOSS, INV + "/counts/" + countId + "/post", post).andExpect(status().isOk());
        send(BOSS, INV + "/counts/" + countId + "/post", post).andExpect(status().isOk());
        assertThat(stockRows()).isEqualTo(2);
        assertThat(jdbc.queryForObject("select sum(quantity) from inv_ledger where item_id = ?::uuid",
                java.math.BigDecimal.class, item)).isEqualByComparingTo("47");
    }
}
