package com.bumi.agropastura.commerce.dispatch;

import com.bumi.agropastura.commerce.dispatch.DispatchDtos.*;
import com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto;
import com.bumi.agropastura.lots.ProductionLotService;
import com.bumi.agropastura.service.AttachmentService;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Loading sheets: what goes on the truck, checked by a person before it leaves. Nothing is dispatched here. */
@Service
@RequiredArgsConstructor
public class LoadingSheetService {

    private final JdbcTemplate jdbc;
    private final LotDispatchGuard guard;
    private final AttachmentService attachments;

    // ------------------------------------------------------------------ pickers

    public List<DispatchableLotDto> dispatchableLots(UUID farmId) {
        return jdbc.query("select l.id, l.lot_code, l.quantity, l.uom_code, l.grade, l.weight_kg,"
                        + " coalesce(b.code, z.code, g.code) as origin_label,"
                        + " coalesce(case when l.status = 'quarantined' then coalesce(l.quarantine_reason, 'QA_HOLD') end, "
                        + LotDispatchGuard.INVENTORY_HOLD_SQL + ") as held_reason"
                        + " from trace_lots l"
                        + " left join blocks b on b.id = l.source_block_id and b.farm_id = l.farm_id"
                        + " left join zones z on z.id = l.source_zone_id and z.farm_id = l.farm_id"
                        + " left join animal_groups g on g.id = l.source_group_id and g.farm_id = l.farm_id"
                        + " where l.farm_id = ? and l.status in ('active', 'quarantined')"
                        + " order by l.created_at desc limit 500",
                (rs, i) -> new DispatchableLotDto(rs.getObject("id", UUID.class), rs.getString("lot_code"),
                        rs.getBigDecimal("quantity"), rs.getString("uom_code"), rs.getString("grade"),
                        rs.getBigDecimal("weight_kg"), rs.getString("origin_label"), rs.getString("held_reason")),
                farmId);
    }

    public List<DispatchableTripDto> dispatchableTrips(UUID farmId) {
        return jdbc.query("select t.id, t.code, t.purpose, t.status, t.vehicle_plate, t.driver from lvs_trips t"
                        + " where t.farm_id = ? and t.purpose in ('sale', 'slaughter') and (t.status in ('draft', 'left')"
                        // a sale trip is closed the moment it leaves; offer it until a sheet has used it
                        + " or (t.status = 'closed' and t.left_on is not null and not exists (select 1 from com_loading_sheets s"
                        + " where s.trip_id = t.id and s.farm_id = t.farm_id and s.status = 'issued')))"
                        + " and not exists (select 1 from com_loading_sheets s where s.farm_id = t.farm_id"
                        + "   and s.trip_id = t.id and s.status in ('checked', 'issued'))"
                        + " order by t.created_at desc limit 200",
                (rs, i) -> new DispatchableTripDto(rs.getObject("id", UUID.class), rs.getString("code"),
                        rs.getString("purpose"), rs.getString("status"), rs.getString("vehicle_plate"),
                        rs.getString("driver"), tripHeads(farmId, rs.getObject("id", UUID.class))),
                farmId);
    }

    private List<TripHeadsDto> tripHeads(UUID farmId, UUID tripId) {
        return jdbc.query("select x.group_id, g.code, sum(x.n) as heads from ("
                        + " select group_id, 1 as n from lvs_trip_animals where farm_id = ? and trip_id = ?"
                        + " union all select group_id, heads from lvs_trip_heads where farm_id = ? and trip_id = ?) x"
                        + " join animal_groups g on g.id = x.group_id group by x.group_id, g.code order by g.code",
                (rs, i) -> new TripHeadsDto(rs.getObject("group_id", UUID.class), rs.getString("code"), rs.getInt("heads")),
                farmId, tripId, farmId, tripId);
    }

    // ------------------------------------------------------------------ read

    public List<LoadingSheetDto> list(UUID farmId) {
        return query(farmId, null);
    }

    public LoadingSheetDto get(UUID farmId, UUID sheetId) {
        List<LoadingSheetDto> found = query(farmId, sheetId);
        if (found.isEmpty()) throw new IllegalArgumentException("loading sheet not found");
        return found.get(0);
    }

    /** Takes the row lock that serialises every change of one sheet. */
    public LoadingSheetDto lock(UUID farmId, UUID sheetId) {
        jdbc.query("select id from com_loading_sheets where farm_id = ? and id = ? for update", rs -> { }, farmId, sheetId);
        return get(farmId, sheetId);
    }

    private List<LoadingSheetDto> query(UUID farmId, UUID sheetId) {
        List<Object> args = new ArrayList<>(List.of(farmId));
        if (sheetId != null) args.add(sheetId);
        Map<UUID, List<LoadingSheetLineDto>> lines = new HashMap<>();
        jdbc.query("select n.id, n.sheet_id, n.line_no, n.trace_lot_id, l.lot_code, n.group_id, g.code as group_code,"
                        + " n.grade, n.quantity, n.uom_code, n.package_count, n.head_count, n.weight_kg, n.origin_label"
                        + " from com_loading_sheet_lines n"
                        + " left join trace_lots l on l.id = n.trace_lot_id and l.farm_id = n.farm_id"
                        + " left join animal_groups g on g.id = n.group_id and g.farm_id = n.farm_id"
                        + " where n.farm_id = ?" + (sheetId == null ? "" : " and n.sheet_id = ?")
                        + " order by n.sheet_id, n.line_no",
                rs -> {
                    lines.computeIfAbsent(rs.getObject("sheet_id", UUID.class), k -> new ArrayList<>())
                            .add(new LoadingSheetLineDto(rs.getObject("id", UUID.class), rs.getInt("line_no"),
                                    rs.getObject("trace_lot_id", UUID.class), rs.getString("lot_code"),
                                    rs.getObject("group_id", UUID.class), rs.getString("group_code"),
                                    rs.getString("grade"), rs.getBigDecimal("quantity"), rs.getString("uom_code"),
                                    rs.getObject("package_count", Integer.class),
                                    rs.getObject("head_count", Integer.class), rs.getBigDecimal("weight_kg"),
                                    rs.getString("origin_label")));
                }, args.toArray());
        Map<UUID, List<AttachmentRefDto>> photos = attachments.refs(farmId, "loading_sheet");
        return jdbc.query("select s.id, s.farm_id, s.sheet_no, s.order_id, o.order_code, cp.name as buyer_name,"
                        + " s.trip_id, t.code as trip_code, s.vehicle_plate, s.driver_name, s.seal_number, s.status,"
                        + " s.checked_by, s.checked_at, s.notes, d.id as note_id, r.id as receipt_id, s.created_at"
                        + " from com_loading_sheets s"
                        + " join com_orders o on o.id = s.order_id and o.farm_id = s.farm_id"
                        + " join com_counterparties cp on cp.id = o.counterparty_id and cp.farm_id = o.farm_id"
                        + " left join lvs_trips t on t.id = s.trip_id and t.farm_id = s.farm_id"
                        + " left join current_com_delivery_notes d on d.sheet_id = s.id and d.farm_id = s.farm_id"
                        + " left join com_handover_receipts r on r.sheet_id = s.id and r.farm_id = s.farm_id"
                        + " where s.farm_id = ?" + (sheetId == null ? "" : " and s.id = ?")
                        + " order by s.created_at desc, s.sheet_no desc limit 500",
                (rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    return new LoadingSheetDto(id, rs.getObject("farm_id", UUID.class), rs.getString("sheet_no"),
                            rs.getObject("order_id", UUID.class), rs.getString("order_code"), rs.getString("buyer_name"),
                            rs.getObject("trip_id", UUID.class), rs.getString("trip_code"), rs.getString("vehicle_plate"),
                            rs.getString("driver_name"), rs.getString("seal_number"), rs.getString("status"),
                            rs.getObject("checked_by", UUID.class), instant(rs.getTimestamp("checked_at")),
                            rs.getString("notes"), rs.getObject("note_id", UUID.class),
                            rs.getObject("receipt_id", UUID.class), lines.getOrDefault(id, List.of()),
                            photos.getOrDefault(id, List.of()), instant(rs.getTimestamp("created_at")));
                }, args.toArray());
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    // ------------------------------------------------------------------ write

    @Transactional
    public LoadingSheetDto create(UUID farmId, UUID orgId, LoadingSheetRequest r, UUID actor) {
        guard.requireSaleOrder(farmId, r.orderId());
        List<Line> lines = validate(farmId, r);
        String sheetNo = ProductionLotService.lotCode("LS", guard.farmToday(farmId), r.id());
        try {
            jdbc.update("insert into com_loading_sheets (id, organization_id, farm_id, sheet_no, order_id, trip_id,"
                            + " vehicle_plate, driver_name, seal_number, notes, created_by) values (?,?,?,?,?,?,?,?,?,?,?)",
                    r.id(), orgId, farmId, sheetNo, r.orderId(), r.tripId(), blankToNull(r.vehiclePlate()),
                    blankToNull(r.driverName()), blankToNull(r.sealNumber()), blankToNull(r.notes()), actor);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("loading sheet id already used");
        }
        insertLines(farmId, orgId, r.id(), lines, actor);
        return get(farmId, r.id());
    }

    @Transactional
    public LoadingSheetDto update(UUID farmId, UUID orgId, UUID sheetId, LoadingSheetRequest r, UUID actor) {
        LoadingSheetDto sheet = lock(farmId, sheetId);
        requireDraft(sheet);
        if (!sheet.orderId().equals(r.orderId())) {
            throw new IllegalArgumentException("the order of a loading sheet cannot change");
        }
        guard.requireSaleOrder(farmId, r.orderId());
        List<Line> lines = validate(farmId, r);
        jdbc.update("update com_loading_sheets set trip_id = ?, vehicle_plate = ?, driver_name = ?, seal_number = ?,"
                        + " notes = ? where farm_id = ? and id = ?", r.tripId(), blankToNull(r.vehiclePlate()),
                blankToNull(r.driverName()), blankToNull(r.sealNumber()), blankToNull(r.notes()), farmId, sheetId);
        jdbc.update("delete from com_loading_sheet_lines where farm_id = ? and sheet_id = ?", farmId, sheetId);
        insertLines(farmId, orgId, sheetId, lines, actor);
        return get(farmId, sheetId);
    }

    /** The operator's sign that the truck holds what the sheet says and that nothing on it is on hold. */
    @Transactional
    public LoadingSheetDto check(UUID farmId, UUID sheetId, UUID actor) {
        LoadingSheetDto sheet = lock(farmId, sheetId);
        requireDraft(sheet);
        guard.requireSaleOrder(farmId, sheet.orderId());
        // Lots are locked in id order so two check-offs cannot deadlock.
        for (LoadingSheetLineDto line : sheet.lines().stream().filter(n -> n.traceLotId() != null)
                .sorted(Comparator.comparing(LoadingSheetLineDto::traceLotId)).toList()) {
            requireWhole(guard.requireDispatchable(farmId, line.traceLotId()), line.quantity(), line.uomCode());
            if (onOtherSheet(farmId, sheetId, "n.trace_lot_id = ?", line.traceLotId())) {
                throw new ConflictException("LOT_ON_OTHER_SHEET", "lot " + line.lotCode() + " is already on another loading sheet");
            }
        }
        if (sheet.tripId() != null) {
            requireTripHeads(farmId, sheet.tripId(), sheet.lines().stream().filter(n -> n.groupId() != null)
                    .collect(Collectors.toMap(LoadingSheetLineDto::groupId, LoadingSheetLineDto::headCount)));
            if (onOtherSheet(farmId, sheetId, "s.trip_id = ?", sheet.tripId())) {
                throw new ConflictException("TRIP_ON_OTHER_SHEET", "this trip is already on another loading sheet");
            }
        }
        jdbc.update("update com_loading_sheets set status = 'checked', checked_by = ?, checked_at = now()"
                + " where farm_id = ? and id = ?", actor, farmId, sheetId);
        return get(farmId, sheetId);
    }

    @Transactional
    public LoadingSheetDto cancel(UUID farmId, UUID sheetId) {
        LoadingSheetDto sheet = lock(farmId, sheetId);
        if (!Set.of("draft", "checked").contains(sheet.status())) {
            throw new ConflictException("SHEET_CLOSED", "a " + sheet.status() + " loading sheet cannot be cancelled");
        }
        jdbc.update("update com_loading_sheets set status = 'cancelled' where farm_id = ? and id = ?", farmId, sheetId);
        return get(farmId, sheetId);
    }

    private static void requireDraft(LoadingSheetDto sheet) {
        if (!"draft".equals(sheet.status())) {
            throw new ConflictException("SHEET_NOT_DRAFT", "loading sheet is " + sheet.status());
        }
    }

    private boolean onOtherSheet(UUID farmId, UUID sheetId, String condition, UUID value) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists (select 1 from com_loading_sheets s"
                        + " left join com_loading_sheet_lines n on n.sheet_id = s.id and n.farm_id = s.farm_id"
                        + " where s.farm_id = ? and s.id <> ? and s.status in ('checked', 'issued') and " + condition + ")",
                Boolean.class, farmId, sheetId, value));
    }

    private record Line(UUID traceLotId, UUID groupId, String grade, BigDecimal quantity, String uomCode,
                        Integer packageCount, Integer headCount, BigDecimal weightKg, String originLabel) {}

    private List<Line> validate(UUID farmId, LoadingSheetRequest r) {
        List<Line> out = new ArrayList<>();
        Map<UUID, Integer> heads = new HashMap<>();
        Set<UUID> lots = new java.util.HashSet<>();
        for (LoadingSheetLineRequest line : r.lines()) {
            if ((line.traceLotId() == null) == (line.groupId() == null)) {
                throw new IllegalArgumentException("each line needs a lot or a herd, not both");
            }
            if (line.groupId() != null) {
                if (line.headCount() == null) throw new IllegalArgumentException("headCount is required for live animals");
                if (r.tripId() == null) throw new IllegalArgumentException("live animals need a movement trip");
                if (heads.put(line.groupId(), line.headCount()) != null) {
                    throw new IllegalArgumentException("a herd appears twice on the sheet");
                }
                String code = jdbc.query("select code from animal_groups where farm_id = ? and id = ?",
                        rs -> rs.next() ? rs.getString(1) : null, farmId, line.groupId());
                if (code == null) throw new IllegalArgumentException("herd not found");
                out.add(new Line(null, line.groupId(), blankToNull(line.grade()), BigDecimal.valueOf(line.headCount()),
                        "head", line.packageCount(), line.headCount(), line.weightKg(), code));
                continue;
            }
            if (!lots.add(line.traceLotId())) throw new IllegalArgumentException("a lot appears twice on the sheet");
            if (line.quantity() == null || line.uomCode() == null) {
                throw new IllegalArgumentException("quantity and unit are required for a lot");
            }
            record Lot(LotDispatchGuard.DispatchableLot facts, String grade, String originLabel) {}
            List<Lot> found = jdbc.query("select l.id, l.lot_code, l.quantity, l.uom_code, l.grade,"
                            + " coalesce(b.code, z.code, g.code) as origin_label from trace_lots l"
                            + " left join blocks b on b.id = l.source_block_id and b.farm_id = l.farm_id"
                            + " left join zones z on z.id = l.source_zone_id and z.farm_id = l.farm_id"
                            + " left join animal_groups g on g.id = l.source_group_id and g.farm_id = l.farm_id"
                            + " where l.farm_id = ? and l.id = ?",
                    (rs, i) -> new Lot(new LotDispatchGuard.DispatchableLot(rs.getObject("id", UUID.class),
                            rs.getString("lot_code"), rs.getBigDecimal("quantity"), rs.getString("uom_code")),
                            rs.getString("grade"), rs.getString("origin_label")), farmId, line.traceLotId());
            if (found.isEmpty()) throw new IllegalArgumentException("trace lot not found");
            Lot lot = found.get(0);
            requireWhole(lot.facts(), line.quantity(), line.uomCode().trim());
            String grade = blankToNull(line.grade()) == null ? lot.grade() : blankToNull(line.grade());
            out.add(new Line(line.traceLotId(), null, grade, line.quantity(), line.uomCode().trim(),
                    line.packageCount(), line.headCount(), line.weightKg(), lot.originLabel()));
        }
        if (r.tripId() != null) requireTripHeads(farmId, r.tripId(), heads);
        return out;
    }

    private static void requireWhole(LotDispatchGuard.DispatchableLot lot, BigDecimal quantity, String uomCode) {
        if (lot.quantity().compareTo(quantity) != 0 || !lot.uomCode().equals(uomCode)) {
            throw new ConflictException("LOT_PARTIAL", "lot " + lot.lotCode() + " ships whole: "
                    + lot.quantity().stripTrailingZeros().toPlainString() + " " + lot.uomCode());
        }
    }

    /** Locks the trip, so it cannot be edited and no second sheet can claim it meanwhile. */
    void requireTripHeads(UUID farmId, UUID tripId, Map<UUID, Integer> heads) {
        String trip = jdbc.query("select purpose || ':' || case when status = 'closed' and left_on is not null"
                        + " then 'left' else status end from lvs_trips where farm_id = ? and id = ? for update",
                rs -> rs.next() ? rs.getString(1) : null, farmId, tripId);
        if (trip == null) throw new IllegalArgumentException("movement trip not found");
        if (!trip.matches("(sale|slaughter):(draft|left)")) {
            throw new ConflictException("TRIP_NOT_FOR_SALE", "the trip must be an open sale or slaughter trip (" + trip + ")");
        }
        Map<UUID, Integer> onTrip = tripHeads(farmId, tripId).stream()
                .collect(Collectors.toMap(TripHeadsDto::groupId, TripHeadsDto::heads));
        if (!onTrip.equals(heads)) {
            throw new ConflictException("HEADS_MISMATCH", "heads per herd must match the movement trip");
        }
    }

    private void insertLines(UUID farmId, UUID orgId, UUID sheetId, List<Line> lines, UUID actor) {
        int no = 1;
        for (Line n : lines) {
            try {
                jdbc.update("insert into com_loading_sheet_lines (organization_id, farm_id, sheet_id, line_no, trace_lot_id,"
                                + " group_id, grade, quantity, uom_code, package_count, head_count, weight_kg, origin_label,"
                                + " created_by) values (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        orgId, farmId, sheetId, no++, n.traceLotId(), n.groupId(), n.grade(), n.quantity(), n.uomCode(),
                        n.packageCount(), n.headCount(), n.weightKg(), n.originLabel(), actor);
            } catch (DataIntegrityViolationException e) {
                throw new IllegalArgumentException("invalid loading sheet line (unit or value)");
            }
        }
    }

    static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
