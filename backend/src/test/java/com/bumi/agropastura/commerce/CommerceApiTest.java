package com.bumi.agropastura.commerce;

import com.fasterxml.jackson.databind.JsonNode;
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
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * H5 Selling integration tests (Slices 14-16).
 * Requires live Postgres with migrations 001-070 (set BUMI_IT_DB_URL / USER / PASSWORD).
 */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class CommerceApiTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    UUID manager, supervisor, noScopeUser, stranger, orgId, otherOrgId, farmId, otherFarmId;

    @BeforeEach
    void fixtures() {
        manager = UUID.randomUUID();
        supervisor = UUID.randomUUID();
        noScopeUser = UUID.randomUUID();
        stranger = UUID.randomUUID();
        for (UUID u : List.of(manager, supervisor, noScopeUser, stranger)) {
            jdbc.update("insert into auth.users(id) values (?)", u);
        }
        orgId = jdbc.queryForObject("insert into organizations (name) values ('PT Commerce Test') returning id", UUID.class);
        otherOrgId = jdbc.queryForObject("insert into organizations (name) values ('PT Other Com') returning id", UUID.class);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", orgId, manager);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, supervisor);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'supervisor')", orgId, noScopeUser);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')", otherOrgId, stranger);

        farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Farm Com', 'UTC') returning id",
                UUID.class, orgId, "FC-" + UUID.randomUUID().toString().substring(0, 6));
        otherFarmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Other Com', 'UTC') returning id",
                UUID.class, otherOrgId, "FX-" + UUID.randomUUID().toString().substring(0, 6));

        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])", farmId, manager);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['commerce'])", farmId, supervisor);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'supervisor', array['crop'])", farmId, noScopeUser);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])", otherFarmId, stranger);
    }

    private void enableCommerce() {
        jdbc.update("""
                update org_module_configs set enabled = true
                 where organization_id = ? and module_key = 'commerce_b2b'
                """, orgId);
    }

    private ResultActions postJson(UUID user, UUID targetFarm, String path, String idemKey, String body) throws Exception {
        var req = post("/api/v1/farms/" + targetFarm + path)
                .with(jwt().jwt(j -> j.subject(user.toString())))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (idemKey != null) req.header("Idempotency-Key", idemKey);
        return mvc.perform(req);
    }

    @Test
    void disabledModuleAndScopeAndCrossFarm_return403() throws Exception {
        // Default commerce_b2b is false
        mvc.perform(get("/api/v1/farms/" + farmId + "/commerce/summary")
                        .with(jwt().jwt(j -> j.subject(manager.toString()))))
                .andExpect(status().isForbidden());

        enableCommerce();

        // Missing 'commerce' scope
        mvc.perform(get("/api/v1/farms/" + farmId + "/commerce/summary")
                        .with(jwt().jwt(j -> j.subject(noScopeUser.toString()))))
                .andExpect(status().isForbidden());

        // Cross-farm stranger
        mvc.perform(get("/api/v1/farms/" + farmId + "/commerce/summary")
                        .with(jwt().jwt(j -> j.subject(stranger.toString()))))
                .andExpect(status().isForbidden());

        // Manager succeeds once enabled
        mvc.perform(get("/api/v1/farms/" + farmId + "/commerce/summary")
                        .with(jwt().jwt(j -> j.subject(manager.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pricesMasked").value(false));
    }

    @Test
    void supervisorSeesMaskedOrderPrices_andCannotAccessInvoicesOrContracts() throws Exception {
        enableCommerce();
        JsonNode cp = json.readTree(postJson(manager, farmId, "/commerce/counterparties", UUID.randomUUID().toString(),
                """
                {"code":"CUST-01","name":"PT Buyer","partyKind":"customer"}
                """).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String cpId = cp.get("id").asText();

        postJson(manager, farmId, "/commerce/orders", UUID.randomUUID().toString(), """
                {"orderCode":"SO-01","direction":"sale","counterpartyId":"%s","orderDate":"%s",
                 "lines":[{"productCode":"FFB","quantity":10,"uomCode":"kg","unitPriceIdr":2500}]}
                """.formatted(cpId, LocalDate.now()))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/farms/" + farmId + "/commerce/orders")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].lines[0].unitPriceIdr").doesNotExist())
                .andExpect(jsonPath("$[0].lines[0].lineTotalIdr").doesNotExist());

        mvc.perform(get("/api/v1/farms/" + farmId + "/commerce/contracts")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/farms/" + farmId + "/commerce/invoices")
                        .with(jwt().jwt(j -> j.subject(supervisor.toString()))))
                .andExpect(status().isForbidden());
    }

    @Test
    void operatorReadsSaleOrdersOnly_withoutPrices() throws Exception {
        enableCommerce();
        UUID operator = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?)", operator);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'field_operator')", orgId, operator);
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'field_operator', array['commerce'])", farmId, operator);
        String cpId = json.readTree(postJson(manager, farmId, "/commerce/counterparties", UUID.randomUUID().toString(),
                """
                {"code":"CUST-09","name":"PT Both","partyKind":"both"}
                """).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        for (String direction : new String[]{"sale", "purchase"}) {
            postJson(manager, farmId, "/commerce/orders", UUID.randomUUID().toString(), """
                    {"orderCode":"O-%s","direction":"%s","counterpartyId":"%s","orderDate":"%s",
                     "lines":[{"productCode":"FFB","quantity":10,"uomCode":"kg","unitPriceIdr":2500}]}
                    """.formatted(direction, direction, cpId, LocalDate.now())).andExpect(status().isCreated());
        }

        mvc.perform(get("/api/v1/farms/" + farmId + "/commerce/orders")
                        .with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].direction").value("sale"))
                .andExpect(jsonPath("$[0].lines[0].quantity").exists())
                .andExpect(jsonPath("$[0].lines[0].unitPriceIdr").isEmpty())
                .andExpect(jsonPath("$[0].lines[0].lineTotalIdr").isEmpty());
        postJson(operator, farmId, "/commerce/orders", UUID.randomUUID().toString(), """
                {"orderCode":"O-X","direction":"sale","counterpartyId":"%s","orderDate":"%s",
                 "lines":[{"productCode":"FFB","quantity":1,"uomCode":"kg"}]}
                """.formatted(cpId, LocalDate.now())).andExpect(status().isForbidden());
    }

    @Test
    void quarantinedLotDispatchBlocked_activeLotDispatches() throws Exception {
        enableCommerce();
        String cpId = json.readTree(postJson(manager, farmId, "/commerce/counterparties", UUID.randomUUID().toString(),
                """
                {"code":"CUST-02","name":"PT Mill","partyKind":"customer"}
                """).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        String orderId = json.readTree(postJson(manager, farmId, "/commerce/orders", UUID.randomUUID().toString(), """
                {"orderCode":"SO-02","direction":"sale","counterpartyId":"%s","orderDate":"%s",
                 "lines":[{"productCode":"FFB","quantity":100,"uomCode":"kg"}]}
                """.formatted(cpId, LocalDate.now())).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        jdbc.update("update com_orders set status = 'confirmed' where id = ?", UUID.fromString(orderId));

        UUID quarantinedLot = UUID.randomUUID();
        UUID activeLot = UUID.randomUUID();
        jdbc.update("""
                insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain, quantity, uom_code, status)
                values (?, ?, ?, 'LOT-Q1', 'crop_harvest', 'crop', 100, 'kg', 'quarantined')
                """, quarantinedLot, orgId, farmId);
        jdbc.update("""
                insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain, quantity, uom_code, status)
                values (?, ?, ?, 'LOT-A1', 'crop_harvest', 'crop', 100, 'kg', 'active')
                """, activeLot, orgId, farmId);

        postJson(supervisor, farmId, "/commerce/dispatches", UUID.randomUUID().toString(), """
                {"dispatchCode":"DSP-Q","orderId":"%s","traceLotId":"%s","quantity":100,"uomCode":"kg","dispatchedOn":"%s"}
                """.formatted(orderId, quarantinedLot, LocalDate.now()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOT_HELD"));

        postJson(supervisor, farmId, "/commerce/dispatches", UUID.randomUUID().toString(), """
                {"dispatchCode":"DSP-A","orderId":"%s","traceLotId":"%s","quantity":100,"uomCode":"kg","dispatchedOn":"%s"}
                """.formatted(orderId, activeLot, LocalDate.now()))
                .andExpect(status().isCreated());

        String statusAfter = jdbc.queryForObject("select status from trace_lots where id = ?", String.class, activeLot);
        assertThat(statusAfter).isEqualTo("dispatched");
    }

    @Test
    void exportBatch_isIdempotentAndNeverDoubleExportsInvoice() throws Exception {
        enableCommerce();
        String cpId = json.readTree(postJson(manager, farmId, "/commerce/counterparties", UUID.randomUUID().toString(),
                """
                {"code":"CUST-03","name":"PT Export","partyKind":"customer"}
                """).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        String invId = json.readTree(postJson(manager, farmId, "/commerce/invoices", UUID.randomUUID().toString(), """
                {"invoiceNo":"INV-001","direction":"sale","counterpartyId":"%s","issuedOn":"%s","subtotalIdr":1000000,"taxIdr":110000}
                """.formatted(cpId, LocalDate.now())).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        mvc.perform(patch("/api/v1/farms/" + farmId + "/commerce/invoices/" + invId + "/status")
                        .with(jwt().jwt(j -> j.subject(manager.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"issued\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("issued"));

        String idem = "batch-idem-" + UUID.randomUUID();
        String firstBody = postJson(manager, farmId, "/commerce/export-batches", idem, """
                {"batchCode":"EXP-01","invoiceIds":["%s"]}
                """.formatted(invId)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String firstBatchId = json.readTree(firstBody).get("id").asText();

        // Same idempotency key returns identical batch
        String replayBody = postJson(manager, farmId, "/commerce/export-batches", idem, """
                {"batchCode":"EXP-01","invoiceIds":["%s"]}
                """.formatted(invId)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(replayBody).get("id").asText()).isEqualTo(firstBatchId);

        // New batch targeting the already-exported invoice must be refused (409)
        postJson(manager, farmId, "/commerce/export-batches", UUID.randomUUID().toString(), """
                {"batchCode":"EXP-02","invoiceIds":["%s"]}
                """.formatted(invId)).andExpect(status().isConflict());
    }

    @Test
    void updateUnknownCounterparty_returns404NotFound() throws Exception {
        enableCommerce();
        mvc.perform(patch("/api/v1/farms/" + farmId + "/commerce/counterparties/" + UUID.randomUUID())
                        .with(jwt().jwt(j -> j.subject(manager.toString())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Ghost Buyer\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
}
