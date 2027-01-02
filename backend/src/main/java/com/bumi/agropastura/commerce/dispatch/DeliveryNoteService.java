package com.bumi.agropastura.commerce.dispatch;

import com.bumi.agropastura.commerce.CommerceDtos.LotDispatchCreateRequest;
import com.bumi.agropastura.commerce.CommerceService;
import com.bumi.agropastura.commerce.dispatch.DispatchDtos.*;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.lots.ProductionLotService;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.bumi.agropastura.commerce.dispatch.LoadingSheetService.blankToNull;

/** Delivery notes: the moment the goods leave. Append-only; a mistake is fixed by a correcting note. */
@Service
@RequiredArgsConstructor
public class DeliveryNoteService {

    private final JdbcTemplate jdbc;
    private final LoadingSheetService sheets;
    private final LotDispatchGuard guard;
    private final CommerceService commerce;
    private final DomainEventPublisher events;

    public List<DeliveryNoteDto> list(UUID farmId) {
        return query(farmId, null);
    }

    private DeliveryNoteDto get(UUID farmId, UUID noteId) {
        List<DeliveryNoteDto> found = query(farmId, noteId);
        if (found.isEmpty()) throw new IllegalArgumentException("delivery note not found");
        return found.get(0);
    }

    /** One transaction: every lot on the sheet is dispatched and the note exists, or nothing happens. */
    @Transactional
    public DeliveryNoteDto issue(UUID farmId, UUID orgId, UUID sheetId, DeliveryNoteRequest r, UUID actor) {
        LoadingSheetDto sheet = sheets.lock(farmId, sheetId);
        if (!"checked".equals(sheet.status())) {
            throw new ConflictException("SHEET_NOT_CHECKED", "loading sheet is " + sheet.status());
        }
        guard.requireSaleOrder(farmId, sheet.orderId());
        if (sheet.tripId() != null) {
            String trip = jdbc.queryForObject("select case when status = 'closed' and left_on is not null then 'left'"
                    + " else status end from lvs_trips where farm_id = ? and id = ? for update",
                    String.class, farmId, sheet.tripId());
            if (!"left".equals(trip)) {
                throw new ConflictException("TRIP_NOT_LEFT", "the animals have not left yet (trip is " + trip + ")");
            }
            // the trip could still be edited after check-off; the note must state what left
            sheets.requireTripHeads(farmId, sheet.tripId(), sheet.lines().stream().filter(n -> n.groupId() != null)
                    .collect(Collectors.toMap(LoadingSheetLineDto::groupId, LoadingSheetLineDto::headCount)));
        }
        String plate = blankToNull(r.vehiclePlate()) != null ? blankToNull(r.vehiclePlate()) : sheet.vehiclePlate();
        String driver = blankToNull(r.driverName()) != null ? blankToNull(r.driverName()) : sheet.driverName();
        String seal = blankToNull(r.sealNumber()) != null ? blankToNull(r.sealNumber()) : sheet.sealNumber();
        requireVehicle(plate, driver);
        requireTicket(farmId, r.weighbridgeTicketId(), sheet.orderId());

        UUID noteId = UUID.randomUUID();
        String noteNo = ProductionLotService.lotCode("DN", guard.farmToday(farmId), noteId);
        // Lots leave in id order so two notes cannot deadlock.
        for (LoadingSheetLineDto line : sheet.lines().stream().filter(n -> n.traceLotId() != null)
                .sorted(Comparator.comparing(LoadingSheetLineDto::traceLotId)).toList()) {
            commerce.createDispatch(farmId, orgId, new LotDispatchCreateRequest(noteNo + "-" + line.lineNo(),
                    sheet.orderId(), line.traceLotId(), r.weighbridgeTicketId(), line.quantity(), line.uomCode(),
                    line.weightKg(), guard.farmToday(farmId), null), actor);
        }
        insert(noteId, orgId, farmId, noteNo, sheetId, Instant.now(), plate, driver, seal,
                r.weighbridgeTicketId(), null, r.notes(), actor);
        jdbc.update("update com_loading_sheets set status = 'issued' where farm_id = ? and id = ?", farmId, sheetId);
        events.publish(farmId, DomainEventPublisher.COMMERCE_DELIVERY_NOTE_ISSUED, "com_delivery_notes", noteId,
                Map.of("deliveryNoteId", noteId.toString(), "sheetId", sheetId.toString(),
                        "orderId", sheet.orderId().toString()));
        return get(farmId, noteId);
    }

    /** Replaces the truck and paper details of a note. The goods and their dispatches stay as issued. */
    @Transactional
    public DeliveryNoteDto correct(UUID farmId, UUID orgId, UUID noteId, DeliveryNoteRequest r, UUID actor) {
        UUID sheetId = jdbc.query("select sheet_id from com_delivery_notes where farm_id = ? and id = ?",
                rs -> rs.next() ? rs.getObject(1, UUID.class) : null, farmId, noteId);
        if (sheetId == null) throw new IllegalArgumentException("delivery note not found");
        LoadingSheetDto sheet = sheets.lock(farmId, sheetId);
        if (sheet.receiptId() != null) {
            throw new ConflictException("ALREADY_HANDED_OVER", "the goods were already received against this note");
        }
        if (!noteId.equals(sheet.deliveryNoteId())) {
            throw new ConflictException("NOTE_SUPERSEDED", "this delivery note was already corrected");
        }
        String plate = blankToNull(r.vehiclePlate());
        String driver = blankToNull(r.driverName());
        requireVehicle(plate, driver);
        requireTicket(farmId, r.weighbridgeTicketId(), sheet.orderId());

        UUID id = UUID.randomUUID();
        insert(id, orgId, farmId, ProductionLotService.lotCode("DN", guard.farmToday(farmId), id), sheetId,
                get(farmId, noteId).dispatchedAt(), plate, driver, blankToNull(r.sealNumber()),
                r.weighbridgeTicketId(), noteId, r.notes(), actor);
        return get(farmId, id);
    }

    private static void requireVehicle(String plate, String driver) {
        if (plate == null || driver == null) {
            throw new IllegalArgumentException("vehiclePlate and driverName are required");
        }
    }

    private void requireTicket(UUID farmId, UUID ticketId, UUID orderId) {
        if (ticketId == null) return;
        List<UUID> found = jdbc.query("select order_id from current_com_weighbridge_tickets where farm_id = ? and id = ?",
                (rs, i) -> rs.getObject("order_id", UUID.class), farmId, ticketId);
        if (found.isEmpty()) {
            throw new ConflictException("TICKET_NOT_CURRENT", "the weighbridge ticket was voided, corrected or does not exist");
        }
        if (found.get(0) != null && !found.get(0).equals(orderId)) {
            throw new ConflictException("TICKET_OTHER_ORDER", "the weighbridge ticket belongs to another order");
        }
    }

    private void insert(UUID id, UUID orgId, UUID farmId, String noteNo, UUID sheetId, Instant dispatchedAt,
                        String plate, String driver, String seal, UUID ticketId, UUID correctsId, String notes,
                        UUID actor) {
        jdbc.update("insert into com_delivery_notes (id, organization_id, farm_id, note_no, sheet_id, dispatched_at,"
                        + " vehicle_plate, driver_name, seal_number, weighbridge_ticket_id, corrects_id, notes, created_by)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, orgId, farmId, noteNo, sheetId, Timestamp.from(dispatchedAt), plate, driver, seal, ticketId,
                correctsId, blankToNull(notes), actor);
    }

    private List<DeliveryNoteDto> query(UUID farmId, UUID noteId) {
        Map<UUID, LoadingSheetDto> bySheet = sheets.list(farmId).stream()
                .collect(Collectors.toMap(LoadingSheetDto::id, Function.identity()));
        List<Object> args = new ArrayList<>(List.of(farmId));
        if (noteId != null) args.add(noteId);
        // A listing shows current notes only; one note is also readable right after it is written.
        String table = noteId == null ? "current_com_delivery_notes" : "com_delivery_notes";
        return jdbc.query("select n.id, n.note_no, n.sheet_id, s.sheet_no, s.order_id, o.order_code,"
                        + " cp.name as buyer_name, cp.address as buyer_address, n.dispatched_at, n.vehicle_plate,"
                        + " n.driver_name, n.seal_number, n.weighbridge_ticket_id, t.ticket_no, t.gross_kg, t.tare_kg,"
                        + " n.corrects_id, n.notes, n.created_at"
                        + " from " + table + " n"
                        + " join com_loading_sheets s on s.id = n.sheet_id and s.farm_id = n.farm_id"
                        + " join com_orders o on o.id = s.order_id and o.farm_id = s.farm_id"
                        + " join com_counterparties cp on cp.id = o.counterparty_id and cp.farm_id = o.farm_id"
                        + " left join com_weighbridge_tickets t on t.id = n.weighbridge_ticket_id and t.farm_id = n.farm_id"
                        + " where n.farm_id = ?" + (noteId == null ? "" : " and n.id = ?")
                        + " order by n.dispatched_at desc, n.created_at desc limit 500",
                (rs, i) -> {
                    UUID sheetId = rs.getObject("sheet_id", UUID.class);
                    LoadingSheetDto sheet = bySheet.containsKey(sheetId) ? bySheet.get(sheetId) : sheets.get(farmId, sheetId);
                    BigDecimal gross = rs.getBigDecimal("gross_kg");
                    BigDecimal tare = rs.getBigDecimal("tare_kg");
                    return new DeliveryNoteDto(rs.getObject("id", UUID.class), farmId, rs.getString("note_no"),
                            sheetId, rs.getString("sheet_no"), rs.getObject("order_id", UUID.class),
                            rs.getString("order_code"), rs.getString("buyer_name"), rs.getString("buyer_address"),
                            rs.getTimestamp("dispatched_at").toInstant(), rs.getString("vehicle_plate"),
                            rs.getString("driver_name"), rs.getString("seal_number"),
                            rs.getObject("weighbridge_ticket_id", UUID.class), rs.getString("ticket_no"), gross, tare,
                            gross == null || tare == null ? null : gross.subtract(tare),
                            rs.getObject("corrects_id", UUID.class), rs.getString("notes"), sheet.receiptId() != null,
                            sheet.lines(), sheet.photos(), rs.getTimestamp("created_at").toInstant());
                }, args.toArray());
    }
}
