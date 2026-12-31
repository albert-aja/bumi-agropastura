package com.bumi.agropastura.procurement;

import com.bumi.agropastura.inventory.InventoryDtos.ReceiptRequest;
import com.bumi.agropastura.inventory.InventoryService;
import com.bumi.agropastura.procurement.ProcurementDtos.ConfirmReceiptRequest;
import com.bumi.agropastura.procurement.ProcurementDtos.GoodsReceiptDto;
import com.bumi.agropastura.procurement.ProcurementDtos.GoodsReceiptLineDto;
import com.bumi.agropastura.procurement.ProcurementDtos.GoodsReceiptLineInput;
import com.bumi.agropastura.procurement.ProcurementDtos.GoodsReceiptRequest;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Deliveries against stock orders. Stock changes only when a delivery is confirmed. */
@Service
@RequiredArgsConstructor
public class GoodsReceiptService {

    private final JdbcTemplate jdbc;
    private final InventoryService inventory;
    private final StockOrderService orders;

    /** Totals of one order line within one delivery. */
    public record FlagLine(BigDecimal ordered, BigDecimal previouslyAccepted, BigDecimal accepted,
                           BigDecimal rejected, boolean expired) {
    }

    /** What a reviewer must look at. Pure, so it can be tested without a database. */
    public static List<String> flags(List<FlagLine> lines, boolean orderCancelled, boolean duplicateNote,
                                     int photoCount) {
        Set<String> out = new LinkedHashSet<>();
        for (FlagLine l : lines) {
            BigDecimal total = l.previouslyAccepted().add(l.accepted());
            if (total.compareTo(l.ordered()) < 0) out.add("SHORT");
            if (l.accepted().signum() > 0 && total.compareTo(l.ordered()) > 0) out.add("OVER");
            if (l.rejected().signum() > 0) out.add("REJECTED");
            if (l.expired()) out.add("EXPIRED");
        }
        if (photoCount == 0) out.add("NO_PHOTO");
        if (orderCancelled) out.add("ORDER_CANCELLED");
        if (duplicateNote) out.add("DUPLICATE_DELIVERY_NOTE");
        return List.copyOf(out);
    }

    // ------------------------------------------------------------------ submit

    @Transactional
    public GoodsReceiptDto submit(UUID farmId, UUID orgId, UUID user, GoodsReceiptRequest r) {
        List<UUID> existing = jdbc.queryForList("select farm_id from prc_goods_receipts where id = ?",
                UUID.class, r.id());
        if (!existing.isEmpty()) {
            if (!existing.get(0).equals(farmId)) throw new AccessDeniedException("access denied");
            return get(farmId, r.id());
        }
        ZoneId zone = ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId));
        if (r.deliveredOn().isAfter(LocalDate.now(zone))) {
            throw new IllegalArgumentException("deliveredOn is in the future");
        }
        if (orders.lockStatus(farmId, r.orderId()).equals("draft")) {
            throw new ConflictException("ORDER_NOT_CONFIRMED", "this order has not been confirmed");
        }
        jdbc.update("insert into prc_goods_receipts (id, organization_id, farm_id, order_id, delivered_on,"
                        + " delivery_note_no, notes, recorded_by) values (?,?,?,?,?,?,?,?)",
                r.id(), orgId, farmId, r.orderId(), Date.valueOf(r.deliveredOn()), blankToNull(r.deliveryNoteNo()),
                blankToNull(r.notes()), user);
        for (GoodsReceiptLineInput line : r.lines()) {
            addLine(farmId, orgId, r.orderId(), r.id(), line);
        }
        return get(farmId, r.id());
    }

    private void addLine(UUID farmId, UUID orgId, UUID orderId, UUID receiptId, GoodsReceiptLineInput line) {
        if (count("select count(*) from com_order_lines where farm_id = ? and order_id = ? and id = ?",
                farmId, orderId, line.orderLineId()) == 0) {
            throw new AccessDeniedException("access denied");
        }
        if (line.binId() != null && count("select count(*) from inv_bins where farm_id = ? and id = ?",
                farmId, line.binId()) == 0) {
            throw new AccessDeniedException("access denied");
        }
        BigDecimal rejected = line.rejectedQty() == null ? BigDecimal.ZERO : line.rejectedQty();
        if (line.acceptedQty().add(rejected).signum() <= 0) {
            throw new IllegalArgumentException("a line needs an accepted or a rejected quantity");
        }
        if ((rejected.signum() > 0) != (line.rejectReason() != null)) {
            throw new IllegalArgumentException("a rejected quantity needs a reason, and only a rejected quantity");
        }
        if (line.acceptedQty().signum() > 0 && (blankToNull(line.lotCode()) == null || line.binId() == null)) {
            throw new IllegalArgumentException("accepted goods need a lot code and a bin");
        }
        jdbc.update("insert into prc_goods_receipt_lines (organization_id, farm_id, receipt_id, order_line_id,"
                        + " accepted_qty, rejected_qty, reject_reason, lot_code, expires_on, bin_id)"
                        + " values (?,?,?,?,?,?,?,?,?,?)",
                orgId, farmId, receiptId, line.orderLineId(), line.acceptedQty(), rejected, line.rejectReason(),
                blankToNull(line.lotCode()), line.expiresOn() == null ? null : Date.valueOf(line.expiresOn()),
                line.binId());
    }

    // ------------------------------------------------------------------ decide

    private record Booking(UUID itemId, UUID binId, String lotCode, LocalDate expiresOn, BigDecimal quantity,
                           BigDecimal unitPrice) {
    }

    @Transactional
    public GoodsReceiptDto confirm(UUID farmId, UUID orgId, UUID user, Role role, UUID receiptId,
                                   ConfirmReceiptRequest r) {
        // Order first, then receipt: every path locks in this order.
        String orderStatus = orders.lockStatus(farmId, orderOf(farmId, receiptId));
        lockSubmitted(farmId, receiptId);
        GoodsReceiptDto receipt = get(farmId, receiptId);
        if (orderStatus.equals("cancelled")) {
            throw new ConflictException("ORDER_CANCELLED", "the order was cancelled; reject this delivery");
        }
        String note = blankToNull(r.note());
        String noPhotoReason = blankToNull(r.noPhotoReason());
        if (receipt.flags().contains("OVER")) {
            if (!role.atLeast(Role.MANAGER)) throw new AccessDeniedException("a manager must confirm an over-delivery");
            if (note == null) throw new IllegalArgumentException("an over-delivery needs a note");
        }
        if (receipt.flags().contains("EXPIRED") && note == null) {
            throw new IllegalArgumentException("expired goods need a note");
        }
        if (receipt.photoCount() == 0 && noPhotoReason == null) {
            throw new IllegalArgumentException("confirming without a photo needs a reason");
        }

        List<Booking> bookings = jdbc.query("select ol.inv_item_id, rl.bin_id, rl.lot_code, rl.expires_on,"
                        + " rl.accepted_qty, ol.unit_price_idr from prc_goods_receipt_lines rl"
                        + " join com_order_lines ol on ol.id = rl.order_line_id"
                        + " where rl.farm_id = ? and rl.receipt_id = ? and rl.accepted_qty > 0",
                (rs, n) -> {
                    Date expires = rs.getDate("expires_on");
                    return new Booking(rs.getObject("inv_item_id", UUID.class), rs.getObject("bin_id", UUID.class),
                            rs.getString("lot_code"), expires == null ? null : expires.toLocalDate(),
                            rs.getBigDecimal("accepted_qty"), rs.getBigDecimal("unit_price_idr"));
                }, farmId, receiptId);
        // Sorted by item so two confirmations lock items in the same order.
        bookings.stream().sorted(Comparator.comparing((Booking b) -> b.itemId().toString())).forEach(b ->
                inventory.receiveWithLedger(farmId, orgId, user,
                        new ReceiptRequest(b.itemId(), b.binId(), b.lotCode(), b.expiresOn(), b.quantity(),
                                b.unitPrice()), "goods_receipt", receiptId));

        jdbc.update("update prc_goods_receipts set status = 'confirmed', decided_by = ?, decided_at = now(),"
                        + " decision_note = ?, no_photo_reason = ? where farm_id = ? and id = ?",
                user, note, receipt.photoCount() == 0 ? noPhotoReason : null, farmId, receiptId);
        updateOrderStatus(farmId, receipt.orderId(), orderStatus);
        return get(farmId, receiptId);
    }

    @Transactional
    public GoodsReceiptDto reject(UUID farmId, UUID user, UUID receiptId, String note) {
        orders.lockStatus(farmId, orderOf(farmId, receiptId));
        lockSubmitted(farmId, receiptId);
        jdbc.update("update prc_goods_receipts set status = 'rejected', decided_by = ?, decided_at = now(),"
                + " decision_note = ? where farm_id = ? and id = ?", user, note.trim(), farmId, receiptId);
        return get(farmId, receiptId);
    }

    private void updateOrderStatus(UUID farmId, UUID orderId, String current) {
        if (current.equals("fulfilled")) return;
        var lines = orders.order(farmId, orderId, false).lines();
        boolean complete = lines.stream().allMatch(l -> l.acceptedQty().compareTo(l.orderedQty()) >= 0);
        boolean any = lines.stream().anyMatch(l -> l.acceptedQty().signum() > 0);
        if (complete) orders.setStatus(farmId, orderId, "fulfilled");
        else if (any) orders.setStatus(farmId, orderId, "partial");
    }

    private UUID orderOf(UUID farmId, UUID receiptId) {
        List<UUID> ids = jdbc.queryForList("select order_id from prc_goods_receipts where farm_id = ? and id = ?",
                UUID.class, farmId, receiptId);
        if (ids.isEmpty()) throw new AccessDeniedException("access denied");
        return ids.get(0);
    }

    private void lockSubmitted(UUID farmId, UUID receiptId) {
        String status = jdbc.queryForObject(
                "select status from prc_goods_receipts where farm_id = ? and id = ? for update",
                String.class, farmId, receiptId);
        if (!"submitted".equals(status)) {
            throw new ConflictException("INVALID_STATE_TRANSITION", "this delivery was already " + status);
        }
    }

    // ------------------------------------------------------------------ read

    public GoodsReceiptDto get(UUID farmId, UUID id) {
        List<GoodsReceiptDto> found = load(farmId, "r.id = ?", id);
        if (found.isEmpty()) throw new AccessDeniedException("access denied");
        return found.get(0);
    }

    public List<GoodsReceiptDto> list(UUID farmId, String status) {
        return status == null || status.isBlank() ? load(farmId, null, null) : load(farmId, "r.status = ?", status);
    }

    private List<GoodsReceiptDto> load(UUID farmId, String condition, Object arg) {
        String where = "r.farm_id = ?" + (condition == null ? "" : " and " + condition);
        Object[] args = condition == null ? new Object[]{farmId} : new Object[]{farmId, arg};
        String ids = "select r.id from prc_goods_receipts r where " + where
                + " order by r.delivered_on desc, r.created_at desc limit 200";

        Map<UUID, List<GoodsReceiptLineDto>> lines = new LinkedHashMap<>();
        // "previously" means confirmed before this delivery was decided (or before now, while it waits).
        jdbc.query("select rl.receipt_id, rl.order_line_id, ol.inv_item_id, i.name, ol.uom_code, ol.quantity,"
                        + " coalesce((select sum(p.accepted_qty) from prc_goods_receipt_lines p"
                        + "   join prc_goods_receipts pr on pr.id = p.receipt_id"
                        + "  where p.order_line_id = rl.order_line_id and pr.status = 'confirmed' and pr.id <> r.id"
                        + "    and (r.decided_at is null or pr.decided_at <= r.decided_at)), 0) previous,"
                        + " rl.accepted_qty, rl.rejected_qty, rl.reject_reason, rl.lot_code, rl.expires_on, rl.bin_id"
                        + " from prc_goods_receipt_lines rl"
                        + " join prc_goods_receipts r on r.id = rl.receipt_id"
                        + " join com_order_lines ol on ol.id = rl.order_line_id"
                        + " join inv_items i on i.id = ol.inv_item_id"
                        + " where rl.receipt_id in (" + ids + ") order by ol.line_no, rl.lot_code", rs -> {
            Date expires = rs.getDate("expires_on");
            lines.computeIfAbsent(rs.getObject("receipt_id", UUID.class), k -> new ArrayList<>())
                    .add(new GoodsReceiptLineDto(
                            rs.getObject("order_line_id", UUID.class), rs.getObject("inv_item_id", UUID.class),
                            rs.getString("name"), rs.getString("uom_code"), rs.getBigDecimal("quantity"),
                            rs.getBigDecimal("previous"), rs.getBigDecimal("accepted_qty"),
                            rs.getBigDecimal("rejected_qty"), rs.getString("reject_reason"),
                            rs.getString("lot_code"), expires == null ? null : expires.toLocalDate(),
                            rs.getObject("bin_id", UUID.class)));
        }, args);

        Map<UUID, List<UUID>> photos = new LinkedHashMap<>();
        jdbc.query("select subject_id, id from attachments where farm_id = ? and subject_type = 'goods_receipt'"
                        + " and status = 'complete' order by completed_at, id",
                rs -> {
                    photos.computeIfAbsent(rs.getObject("subject_id", UUID.class), k -> new ArrayList<>())
                            .add(rs.getObject("id", UUID.class));
                }, farmId);

        return jdbc.query("select r.id, r.order_id, o.order_code, cp.name supplier_name, o.status order_status,"
                        + " r.delivered_on, r.delivery_note_no, r.notes, r.status, r.recorded_by, r.decided_by,"
                        + " r.decided_at, r.decision_note, r.no_photo_reason,"
                        + " exists (select 1 from prc_goods_receipts d where d.order_id = r.order_id and d.id <> r.id"
                        + "   and d.status <> 'rejected' and d.delivery_note_no = r.delivery_note_no) duplicate_note"
                        + " from prc_goods_receipts r join com_orders o on o.id = r.order_id"
                        + " join com_counterparties cp on cp.id = o.counterparty_id"
                        + " where " + where + " order by r.delivered_on desc, r.created_at desc limit 200",
                (rs, n) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    LocalDate deliveredOn = rs.getDate("delivered_on").toLocalDate();
                    List<GoodsReceiptLineDto> own = lines.getOrDefault(id, List.of());
                    List<UUID> ownPhotos = photos.getOrDefault(id, List.of());
                    Timestamp decidedAt = rs.getTimestamp("decided_at");
                    UUID recordedBy = rs.getObject("recorded_by", UUID.class);
                    UUID decidedBy = rs.getObject("decided_by", UUID.class);
                    return new GoodsReceiptDto(id, rs.getObject("order_id", UUID.class), rs.getString("order_code"),
                            rs.getString("supplier_name"), deliveredOn, rs.getString("delivery_note_no"),
                            rs.getString("notes"), rs.getString("status"), recordedBy, decidedBy,
                            decidedAt == null ? null : decidedAt.toInstant(), rs.getString("decision_note"),
                            rs.getString("no_photo_reason"), own,
                            flags(flagLines(own, deliveredOn), "cancelled".equals(rs.getString("order_status")),
                                    rs.getBoolean("duplicate_note"), ownPhotos.size()),
                            ownPhotos.size(), ownPhotos, Objects.equals(recordedBy, decidedBy));
                }, args);
    }

    /** One order line can arrive as several lots, so quantities are added per order line. */
    private static List<FlagLine> flagLines(List<GoodsReceiptLineDto> lines, LocalDate deliveredOn) {
        Map<UUID, FlagLine> byOrderLine = new LinkedHashMap<>();
        for (GoodsReceiptLineDto l : lines) {
            boolean expired = l.expiresOn() != null && l.expiresOn().isBefore(deliveredOn);
            byOrderLine.merge(l.orderLineId(),
                    new FlagLine(l.orderedQty(), l.previouslyAcceptedQty(), l.acceptedQty(), l.rejectedQty(), expired),
                    (a, b) -> new FlagLine(a.ordered(), a.previouslyAccepted(), a.accepted().add(b.accepted()),
                            a.rejected().add(b.rejected()), a.expired() || b.expired()));
        }
        return List.copyOf(byOrderLine.values());
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
