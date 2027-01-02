package com.bumi.agropastura.commerce.dispatch;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class DeliveryNoteApiTest extends DispatchApiFixture {

    @BeforeEach
    void setUp() {
        fixtures();
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table + " where farm_id = ?", Integer.class, farmId);
    }

    @Test
    void issue_dispatchesEveryLot_andMarksSheetIssued() throws Exception {
        UUID order = order("sale", "confirmed");
        UUID first = lot("L-1", 100);
        UUID second = lot("L-2", 50);
        UUID sheetId = checkedSheet(order, lotLine(first, 100), lotLine(second, 50));
        UUID ticket = ticket(9000, 4000, order);

        send(clerk, "/loading-sheets/" + sheetId + "/delivery-note", """
                {"sealNumber":"S-9","weighbridgeTicketId":"%s"}""".formatted(ticket))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.noteNo").value(org.hamcrest.Matchers.startsWith("DN-")))
                .andExpect(jsonPath("$.vehiclePlate").value("BM 1 AA"))
                .andExpect(jsonPath("$.sealNumber").value("S-9"))
                .andExpect(jsonPath("$.netKg").value(5000.0))
                .andExpect(jsonPath("$.buyerAddress").value("Jalan Pabrik 1"))
                .andExpect(jsonPath("$.handedOver").value(false))
                .andExpect(jsonPath("$.lines.length()").value(2));

        assertThat(lotStatus(first)).isEqualTo("dispatched");
        assertThat(lotStatus(second)).isEqualTo("dispatched");
        assertThat(count("com_lot_dispatches")).isEqualTo(2);
        call(clerk, "/loading-sheets").andExpect(jsonPath("$[0].status").value("issued"));
        call(clerk, "/delivery-notes").andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].buyerPhone").doesNotExist());
    }

    @Test
    void uncheckedSheet_cannotBeIssued() throws Exception {
        UUID sheetId = sheet(order("sale", "confirmed"), lotLine(lot("L-1", 100), 100));
        send(clerk, "/loading-sheets/" + sheetId + "/delivery-note", "{}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHEET_NOT_CHECKED"));
    }

    @Test
    void orderCancelledAfterCheck_returns409_andNothingLeaves() throws Exception {
        UUID order = order("sale", "confirmed");
        UUID lot = lot("L-1", 100);
        UUID sheetId = checkedSheet(order, lotLine(lot, 100));
        jdbc.update("update com_orders set status = 'cancelled' where id = ?", order);
        send(clerk, "/loading-sheets/" + sheetId + "/delivery-note", "{}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_NOT_DISPATCHABLE"));
        assertThat(lotStatus(lot)).isEqualTo("active");
        assertThat(count("com_delivery_notes")).isZero();
    }

    /** Runs without a test transaction: only then can a rollback of the request be observed. */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void lotHeldAfterCheck_rollsBackWholeNote() throws Exception {
        UUID order = order("sale", "confirmed");
        UUID a = lot("L-A", 100);
        UUID b = lot("L-B", 100);
        // Lots leave in id order, so hold the later one: the first dispatch must be undone.
        UUID first = a.toString().compareTo(b.toString()) < 0 ? a : b;
        UUID second = first.equals(a) ? b : a;
        UUID sheetId = checkedSheet(order, lotLine(a, 100), lotLine(b, 100));
        holdLot(second);

        send(clerk, "/loading-sheets/" + sheetId + "/delivery-note", "{}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LOT_HELD"));

        assertThat(lotStatus(first)).isEqualTo("active");
        assertThat(count("com_lot_dispatches")).isZero();
        assertThat(count("com_delivery_notes")).isZero();
        assertThat(jdbc.queryForObject("select status from com_loading_sheets where id = ?", String.class, sheetId))
                .isEqualTo("checked");
    }

    @Test
    void sameIdempotencyKey_returnsSameNote_dispatchedOnce() throws Exception {
        UUID sheetId = checkedSheet(order("sale", "confirmed"), lotLine(lot("L-1", 100), 100));
        JsonNode one = read(sendKeyed(clerk, "/loading-sheets/" + sheetId + "/delivery-note", "dn-1", "{}")
                .andExpect(status().isCreated()));
        JsonNode two = read(sendKeyed(clerk, "/loading-sheets/" + sheetId + "/delivery-note", "dn-1", "{}")
                .andExpect(status().isCreated()));
        assertThat(two.get("id").asText()).isEqualTo(one.get("id").asText());
        assertThat(count("com_lot_dispatches")).isEqualTo(1);
    }

    @Test
    void withoutTicket_weightsAreNull() throws Exception {
        JsonNode note = note(checkedSheet(order("sale", "confirmed"), lotLine(lot("L-1", 100), 100)));
        assertThat(note.get("grossKg").isNull()).isTrue();
        assertThat(note.get("tareKg").isNull()).isTrue();
        assertThat(note.get("netKg").isNull()).isTrue();
        assertThat(note.get("sealNumber").isNull()).isTrue();
    }

    @Test
    void voidedTicket_orTicketOfAnotherOrder_returns409() throws Exception {
        UUID order = order("sale", "confirmed");
        UUID sheetId = checkedSheet(order, lotLine(lot("L-1", 100), 100));
        UUID old = ticket(9000, 4000, order);
        jdbc.update("insert into com_weighbridge_tickets (id, organization_id, farm_id, ticket_no, order_id, vehicle_plate,"
                        + " gross_kg, tare_kg, weighed_at, corrects_id, voided) values (?, ?, ?, 'T-VOID', ?, 'BM 1 AA', 9000, 4000, now(), ?, true)",
                UUID.randomUUID(), orgId, farmId, order, old);
        send(clerk, "/loading-sheets/" + sheetId + "/delivery-note", "{\"weighbridgeTicketId\":\"" + old + "\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TICKET_NOT_CURRENT"));
        UUID other = ticket(9000, 4000, order("sale", "confirmed"));
        send(clerk, "/loading-sheets/" + sheetId + "/delivery-note", "{\"weighbridgeTicketId\":\"" + other + "\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TICKET_OTHER_ORDER"));
    }

    @Test
    void headsSheet_needsTripLeft() throws Exception {
        UUID order = order("sale", "confirmed");
        UUID group = herd();
        UUID trip = trip("sale", group, 5);
        JsonNode sheet = read(send(clerk, "/loading-sheets", headsBody(trip, order, group, 5))
                .andExpect(status().isCreated()));
        String sheetPath = "/loading-sheets/" + sheet.get("id").asText();
        send(clerk, sheetPath + "/check", "{}").andExpect(status().isOk());
        send(clerk, sheetPath + "/delivery-note", "{}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TRIP_NOT_LEFT"));

        jdbc.update("update lvs_trips set status = 'left', left_on = current_date, left_by = ? where id = ?", manager, trip);
        send(clerk, sheetPath + "/delivery-note", "{}").andExpect(status().isCreated());
        assertThat(count("com_lot_dispatches")).isZero();
    }

    /** What TripService does when a sale trip departs: it goes straight to closed. */
    private void depart(UUID trip) {
        jdbc.update("update lvs_trips set status = 'closed', left_on = current_date, left_by = ?, closed_on = current_date,"
                + " closed_by = ? where id = ?", manager, manager, trip);
    }

    @Test
    void headsSheet_issuesAfterTheSaleTripDeparted() throws Exception {
        UUID order = order("sale", "confirmed");
        UUID group = herd();
        UUID trip = trip("sale", group, 5);
        depart(trip);
        call(clerk, "/dispatchable-trips").andExpect(jsonPath("$[0].id").value(trip.toString()));
        JsonNode sheet = read(send(clerk, "/loading-sheets", headsBody(trip, order, group, 5))
                .andExpect(status().isCreated()));
        String sheetPath = "/loading-sheets/" + sheet.get("id").asText();
        send(clerk, sheetPath + "/check", "{}").andExpect(status().isOk());
        send(clerk, sheetPath + "/delivery-note", "{}").andExpect(status().isCreated());
    }

    @Test
    void headsChangedOnTheTripAfterCheck_blocksTheNote() throws Exception {
        UUID order = order("sale", "confirmed");
        UUID group = herd();
        UUID trip = trip("sale", group, 5);
        JsonNode sheet = read(send(clerk, "/loading-sheets", headsBody(trip, order, group, 5))
                .andExpect(status().isCreated()));
        String sheetPath = "/loading-sheets/" + sheet.get("id").asText();
        send(clerk, sheetPath + "/check", "{}").andExpect(status().isOk());
        jdbc.update("update lvs_trip_heads set heads = 4 where trip_id = ?", trip);
        depart(trip);
        send(clerk, sheetPath + "/delivery-note", "{}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HEADS_MISMATCH"));
    }

    @Test
    void correction_replacesCurrentNote_withoutNewDispatch() throws Exception {
        JsonNode note = note(checkedSheet(order("sale", "confirmed"), lotLine(lot("L-1", 100), 100)));
        send(clerk, "/delivery-notes/" + note.get("id").asText() + "/correct", """
                {"vehiclePlate":"BM 2 BB","driverName":"Sari","sealNumber":"S-2"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.correctsId").value(note.get("id").asText()))
                .andExpect(jsonPath("$.vehiclePlate").value("BM 2 BB"));
        call(clerk, "/delivery-notes").andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].driverName").value("Sari"));
        assertThat(count("com_lot_dispatches")).isEqualTo(1);
        send(clerk, "/delivery-notes/" + note.get("id").asText() + "/correct", """
                {"vehiclePlate":"BM 3 CC","driverName":"Sari"}""")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOTE_SUPERSEDED"));
    }

    @Test
    void correctionAfterHandover_returns409() throws Exception {
        JsonNode note = note(checkedSheet(order("sale", "confirmed"), lotLine(lot("L-1", 100), 100)));
        jdbc.update("insert into com_handover_receipts (id, organization_id, farm_id, receipt_no, sheet_id, delivery_note_id,"
                        + " received_at, receiver_name, signature_client_id, no_photo_reason)"
                        + " values (?, ?, ?, 'HR-T', ?, ?, now(), 'R', ?, 'x')", UUID.randomUUID(), orgId, farmId,
                UUID.fromString(note.get("sheetId").asText()), UUID.fromString(note.get("id").asText()), UUID.randomUUID());
        send(clerk, "/delivery-notes/" + note.get("id").asText() + "/correct", """
                {"vehiclePlate":"BM 2 BB","driverName":"Sari"}""")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_HANDED_OVER"));
    }
}
