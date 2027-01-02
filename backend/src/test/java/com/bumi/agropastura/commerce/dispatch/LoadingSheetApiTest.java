package com.bumi.agropastura.commerce.dispatch;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class LoadingSheetApiTest extends DispatchApiFixture {

    @BeforeEach
    void setUp() {
        fixtures();
    }

    @Test
    void operatorWithCommerceScope_preparesAndChecksSheet() throws Exception {
        UUID order = order("sale", "confirmed");
        UUID lot = lot("L-1", 100);
        UUID id = UUID.randomUUID();
        send(clerk, "/loading-sheets", sheetBody(id, order, lotLine(lot, 100)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("draft"))
                .andExpect(jsonPath("$.sheetNo").value(org.hamcrest.Matchers.startsWith("LS-")));
        send(clerk, "/loading-sheets/" + id + "/check", "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("checked"))
                .andExpect(jsonPath("$.checkedBy").value(clerk.toString()))
                .andExpect(jsonPath("$.checkedAt").exists());
        call(clerk, "/loading-sheets").andExpect(status().isOk())
                .andExpect(jsonPath("$[0].buyerName").value("PT Buyer"))
                .andExpect(jsonPath("$[0].lines[0].lotCode").value("L-1"));
        assertThat(lotStatus(lot)).isEqualTo("active");
    }

    @Test
    void wrongScope_disabledModule_otherFarm_return403() throws Exception {
        call(noScope, "/loading-sheets").andExpect(status().isForbidden());
        call(noScope, "/dispatchable-lots").andExpect(status().isForbidden());
        mvc.perform(get(base(otherFarmId) + "/loading-sheets").with(jwt().jwt(j -> j.subject(clerk.toString()))))
                .andExpect(status().isForbidden());
        jdbc.update("update org_module_configs set enabled = false where organization_id = ? and module_key = 'commerce_b2b'", orgId);
        call(manager, "/loading-sheets").andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @CsvSource({"sale,draft", "sale,fulfilled", "sale,cancelled", "purchase,confirmed"})
    void onlyOpenSaleOrders(String direction, String state) throws Exception {
        UUID order = order(direction, state);
        UUID lot = lot("L-1", 100);
        send(clerk, "/loading-sheets", sheetBody(UUID.randomUUID(), order, lotLine(lot, 100)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_DISPATCHABLE"));
        send(manager, "/dispatches", """
                {"dispatchCode":"D-1","orderId":"%s","traceLotId":"%s","quantity":100,"uomCode":"kg","dispatchedOn":"%s"}
                """.formatted(order, lot, LocalDate.now()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_DISPATCHABLE"));
        assertThat(lotStatus(lot)).isEqualTo("active");
    }

    @Test
    void partialSaleOrder_canStillShip() throws Exception {
        UUID order = order("sale", "partial");
        send(clerk, "/loading-sheets", sheetBody(UUID.randomUUID(), order, lotLine(lot("L-1", 100), 100)))
                .andExpect(status().isCreated());
    }

    @ParameterizedTest
    @CsvSource({"quarantined,PHI_HOLD", "quarantined,WITHDRAWAL_HOLD", "inventory,QA_HOLD"})
    void heldLot_cannotBeChecked(String how, String reason) throws Exception {
        UUID lot = lot("L-1", 100);
        UUID id = sheet(order("sale", "confirmed"), lotLine(lot, 100));
        hold(lot, how, reason);

        send(clerk, "/loading-sheets/" + id + "/check", "{}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOT_HELD"));
        call(clerk, "/dispatchable-lots").andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.lotCode=='L-1')].heldReason").value(reason));
    }

    private void hold(UUID lot, String how, String reason) {
        if (how.equals("quarantined")) {
            jdbc.update("update trace_lots set status = 'quarantined', quarantine_reason = ? where id = ?", reason, lot);
            return;
        }
        UUID item = UUID.randomUUID();
        UUID invLot = UUID.randomUUID();
        jdbc.update("insert into inv_items (id, organization_id, code, name, category, uom_code, created_by)"
                + " values (?, ?, 'IT-1', 'Item', 'other', 'kg', ?)", item, orgId, manager);
        jdbc.update("insert into inv_lots (id, organization_id, farm_id, item_id, lot_code, created_by)"
                + " values (?, ?, ?, ?, 'IL-1', ?)", invLot, orgId, farmId, item, manager);
        jdbc.update("insert into inv_lot_trace_links (inv_lot_id, trace_lot_id, farm_id) values (?, ?, ?)", invLot, lot, farmId);
        jdbc.update("insert into inv_lot_hold_events (farm_id, lot_id, action, reason, reason_code, recorded_by)"
                + " values (?, ?, 'hold', 'test', ?, ?)", farmId, invLot, reason, manager);
    }

    @Test
    void partialLot_returns409_LOT_PARTIAL() throws Exception {
        UUID order = order("sale", "confirmed");
        send(clerk, "/loading-sheets", sheetBody(UUID.randomUUID(), order, lotLine(lot("L-1", 100), 60)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOT_PARTIAL"));
    }

    @Test
    void lotOnAnotherCheckedSheet_returns409() throws Exception {
        UUID order = order("sale", "confirmed");
        UUID lot = lot("L-1", 100);
        UUID first = sheet(order, lotLine(lot, 100));
        UUID second = sheet(order, lotLine(lot, 100));
        send(clerk, "/loading-sheets/" + first + "/check", "{}").andExpect(status().isOk());
        send(clerk, "/loading-sheets/" + second + "/check", "{}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOT_ON_OTHER_SHEET"));
        send(clerk, "/loading-sheets/" + first + "/cancel", "{}").andExpect(status().isOk());
        send(clerk, "/loading-sheets/" + second + "/check", "{}").andExpect(status().isOk());
    }

    @Test
    void headsLine_needsSaleTrip_andMatchingHeads() throws Exception {
        UUID order = order("sale", "confirmed");
        UUID group = herd();
        UUID trip = trip("sale", group, 5);
        UUID other = trip("there_and_back", group, 5);

        send(clerk, "/loading-sheets", headsBody(null, order, group, 5))
                .andExpect(status().isBadRequest());
        send(clerk, "/loading-sheets", headsBody(other, order, group, 5))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TRIP_NOT_FOR_SALE"));
        send(clerk, "/loading-sheets", headsBody(trip, order, group, 4))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HEADS_MISMATCH"));
        send(clerk, "/loading-sheets", headsBody(trip, order, group, 5))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lines[0].headCount").value(5))
                .andExpect(jsonPath("$.lines[0].uomCode").value("head"))
                .andExpect(jsonPath("$.lines[0].groupCode").value("G1"));
    }

    private static String headsBody(UUID trip, UUID order, UUID group, int heads) {
        return """
                {"id":"%s","orderId":"%s","tripId":%s,"lines":[{"groupId":"%s","headCount":%d}]}
                """.formatted(UUID.randomUUID(), order, trip == null ? "null" : "\"" + trip + "\"", group, heads);
    }

    private UUID herd() {
        UUID pen = jdbc.queryForObject("insert into livestock_pens (farm_id, code, name) values (?, 'P1', 'Pen') returning id",
                UUID.class, farmId);
        return jdbc.queryForObject("insert into animal_groups (farm_id, pen_id, code, name, species, initial_head)"
                + " values (?, ?, 'G1', 'Herd', 'cattle', 10) returning id", UUID.class, farmId, pen);
    }

    private UUID trip(String purpose, UUID group, int heads) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into lvs_trips (id, organization_id, farm_id, code, purpose, route, species, created_by)"
                        + " values (?, ?, ?, ?, ?, 'within_regency', 'cattle', ?)",
                id, orgId, farmId, "T-" + id.toString().substring(0, 6), purpose, manager);
        jdbc.update("insert into lvs_trip_heads (trip_id, farm_id, group_id, heads) values (?, ?, ?, ?)",
                id, farmId, group, heads);
        return id;
    }

    @Test
    void checkedSheet_linesAreFrozen() throws Exception {
        UUID order = order("sale", "confirmed");
        UUID lot = lot("L-1", 100);
        UUID id = sheet(order, lotLine(lot, 100));
        replace(clerk, "/loading-sheets/" + id, sheetBody(id, order, lotLine(lot("L-2", 50), 50)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[0].lotCode").value("L-2"));
        send(clerk, "/loading-sheets/" + id + "/check", "{}").andExpect(status().isOk());
        replace(clerk, "/loading-sheets/" + id, sheetBody(id, order, lotLine(lot, 100)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SHEET_NOT_DRAFT"));
    }

    @Test
    void missingWeight_staysNull() throws Exception {
        UUID id = sheet(order("sale", "confirmed"), lotLine(lot("L-1", 100), 100));
        var body = read(call(clerk, "/loading-sheets"));
        assertThat(body.get(0).get("id").asText()).isEqualTo(id.toString());
        assertThat(body.get(0).get("lines").get(0).get("weightKg").isNull()).isTrue();
        assertThat(body.get(0).get("lines").get(0).get("packageCount").isNull()).isTrue();
    }

    @Test
    void sameIdempotencyKey_createsOneSheet() throws Exception {
        UUID order = order("sale", "confirmed");
        String body = sheetBody(UUID.randomUUID(), order, lotLine(lot("L-1", 100), 100));
        sendKeyed(clerk, "/loading-sheets", "key-1", body).andExpect(status().isCreated());
        sendKeyed(clerk, "/loading-sheets", "key-1", body).andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("select count(*) from com_loading_sheets where farm_id = ?", Integer.class, farmId))
                .isEqualTo(1);
    }
}
