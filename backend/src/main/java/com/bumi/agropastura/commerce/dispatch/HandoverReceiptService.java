package com.bumi.agropastura.commerce.dispatch;

import com.bumi.agropastura.commerce.dispatch.DispatchDtos.*;
import com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto;
import com.bumi.agropastura.lots.ProductionLotService;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.bumi.agropastura.commerce.dispatch.LoadingSheetService.blankToNull;

/**
 * Handover receipts: what the buyer took and refused. Append-only and one per loading sheet. The phone may
 * post a receipt before its signature and photo have uploaded, so the receipt stores the client ids it was
 * promised and reports {@code waiting_upload} until those uploads finish.
 */
@Service
@RequiredArgsConstructor
public class HandoverReceiptService {

    private final JdbcTemplate jdbc;
    private final LoadingSheetService sheets;
    private final LotDispatchGuard guard;

    public List<HandoverReceiptDto> list(UUID farmId) {
        return query(farmId, null);
    }

    private HandoverReceiptDto get(UUID farmId, UUID id) {
        return query(farmId, id).get(0);
    }

    @Transactional
    public HandoverReceiptDto create(UUID farmId, UUID orgId, HandoverReceiptRequest r, UUID actor) {
        String reason = blankToNull(r.noPhotoReason());
        if ((r.photoClientId() == null) == (reason == null)) {
            throw new IllegalArgumentException("send a delivery photo or the reason there is none");
        }
        if (r.signatureClientId().equals(r.photoClientId())) {
            throw new IllegalArgumentException("the signature and the photo are two different files");
        }
        UUID sheetId = jdbc.query("select sheet_id from com_delivery_notes where farm_id = ? and id = ?",
                rs -> rs.next() ? rs.getObject(1, UUID.class) : null, farmId, r.deliveryNoteId());
        if (sheetId == null) throw new IllegalArgumentException("delivery note not found");
        LoadingSheetDto sheet = sheets.lock(farmId, sheetId);
        if (sheet.receiptId() != null) {
            if (sheet.receiptId().equals(r.id()) && sameReceipt(get(farmId, r.id()), farmId, r, reason)) {
                return get(farmId, r.id());
            }
            throw new ConflictException("ALREADY_HANDED_OVER", "these goods were already received");
        }
        requireEveryLine(sheet, r.lines());

        String receiptNo = ProductionLotService.lotCode("HR", guard.farmToday(farmId), r.id());
        try {
            jdbc.update("insert into com_handover_receipts (id, organization_id, farm_id, receipt_no, sheet_id,"
                            + " delivery_note_id, received_at, receiver_name, received_weight_kg, signature_client_id,"
                            + " photo_client_id, no_photo_reason, notes, created_by) values (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    // The phone may have been offline, so the receipt goes to the note's current revision.
                    r.id(), orgId, farmId, receiptNo, sheetId, sheet.deliveryNoteId(),
                    Timestamp.from(r.receivedAt().toInstant()), r.receiverName().trim(), r.receivedWeightKg(),
                    r.signatureClientId(), r.photoClientId(), reason, blankToNull(r.notes()), actor);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("receipt id already used");
        }
        for (HandoverLineRequest line : r.lines()) {
            jdbc.update("insert into com_handover_receipt_lines (organization_id, farm_id, receipt_id, sheet_line_id,"
                            + " accepted_qty, rejected_qty, reject_reason, created_by) values (?,?,?,?,?,?,?,?)",
                    orgId, farmId, r.id(), line.sheetLineId(), line.acceptedQty(), line.rejectedQty(),
                    rejectReason(line), actor);
        }
        return get(farmId, r.id());
    }

    /** Says why a promised photo will never come. The receipt and its quantities are not touched. */
    @Transactional
    public HandoverReceiptDto waivePhoto(UUID farmId, UUID orgId, UUID receiptId, String reason, UUID actor) {
        // one waiver per receipt: lock it so two requests cannot both write
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> {}, "handover:" + receiptId);
        if (jdbc.queryForList("select id from com_handover_receipts where farm_id = ? and id = ?", farmId, receiptId)
                .isEmpty()) {
            throw new IllegalArgumentException("handover receipt not found");
        }
        HandoverReceiptDto receipt = get(farmId, receiptId);
        if (reason.trim().equals(receipt.noPhotoReason())) return receipt;
        if (receipt.photoClientId() == null || receipt.photo() != null || receipt.noPhotoReason() != null) {
            throw new ConflictException("PHOTO_NOT_MISSING", "this receipt is not waiting for a photo");
        }
        jdbc.update("insert into com_handover_proof_waivers (organization_id, farm_id, receipt_id, no_photo_reason,"
                + " created_by) values (?,?,?,?,?)", orgId, farmId, receiptId, reason.trim(), actor);
        return get(farmId, receiptId);
    }

    private static String rejectReason(HandoverLineRequest line) {
        return line.rejectedQty() == null || line.rejectedQty().signum() == 0 ? null : line.rejectReason();
    }

    private static void requireEveryLine(LoadingSheetDto sheet, List<HandoverLineRequest> lines) {
        List<UUID> sent = lines.stream().map(HandoverLineRequest::sheetLineId).toList();
        if (sent.size() != sheet.lines().size() || !sent.stream().collect(Collectors.toSet())
                .equals(sheet.lines().stream().map(LoadingSheetLineDto::id).collect(Collectors.toSet()))) {
            throw new IllegalArgumentException("answer every line of the delivery note once");
        }
        for (HandoverLineRequest line : lines) {
            if (line.rejectedQty() != null && line.rejectedQty().signum() > 0 && line.rejectReason() == null) {
                throw new IllegalArgumentException("say why goods were rejected");
            }
        }
    }

    private boolean sameReceipt(HandoverReceiptDto saved, UUID farmId, HandoverReceiptRequest r, String reason) {
        // compare with the reason the receipt was signed with, not with one added later
        Map<String, Object> proof = jdbc.queryForMap("select signature_client_id, photo_client_id, no_photo_reason"
                + " from com_handover_receipts where farm_id = ? and id = ?", farmId, r.id());
        if (!r.signatureClientId().equals(proof.get("signature_client_id"))
                || !Objects.equals(r.photoClientId(), proof.get("photo_client_id"))
                || !saved.receiverName().equals(r.receiverName().trim())
                || !Objects.equals(proof.get("no_photo_reason"), reason)
                || !sameNumber(saved.receivedWeightKg(), r.receivedWeightKg())) {
            return false;
        }
        Map<UUID, HandoverLineDto> lines = saved.lines().stream()
                .collect(Collectors.toMap(HandoverLineDto::sheetLineId, Function.identity()));
        return lines.size() == r.lines().size() && r.lines().stream().allMatch(line -> {
            HandoverLineDto old = lines.get(line.sheetLineId());
            return old != null && sameNumber(old.acceptedQty(), line.acceptedQty())
                    && sameNumber(old.rejectedQty(), line.rejectedQty())
                    && Objects.equals(old.rejectReason(), rejectReason(line));
        });
    }

    private static boolean sameNumber(BigDecimal a, BigDecimal b) {
        return a == null || b == null ? a == b : a.compareTo(b) == 0;
    }

    private List<HandoverReceiptDto> query(UUID farmId, UUID receiptId) {
        List<Object> args = new ArrayList<>(List.of(farmId));
        if (receiptId != null) args.add(receiptId);
        Map<UUID, List<HandoverLineDto>> lines = new HashMap<>();
        jdbc.query("select x.receipt_id, x.sheet_line_id, n.line_no, l.lot_code, g.code as group_code, n.uom_code,"
                        + " n.quantity as sent_qty, x.accepted_qty, x.rejected_qty, x.reject_reason"
                        + " from com_handover_receipt_lines x"
                        + " join com_loading_sheet_lines n on n.id = x.sheet_line_id and n.farm_id = x.farm_id"
                        + " left join trace_lots l on l.id = n.trace_lot_id and l.farm_id = n.farm_id"
                        + " left join animal_groups g on g.id = n.group_id and g.farm_id = n.farm_id"
                        + " where x.farm_id = ?" + (receiptId == null ? "" : " and x.receipt_id = ?")
                        + " order by n.line_no",
                rs -> {
                    BigDecimal sent = rs.getBigDecimal("sent_qty");
                    BigDecimal accepted = rs.getBigDecimal("accepted_qty");
                    BigDecimal rejected = rs.getBigDecimal("rejected_qty");
                    lines.computeIfAbsent(rs.getObject("receipt_id", UUID.class), k -> new ArrayList<>())
                            .add(new HandoverLineDto(rs.getObject("sheet_line_id", UUID.class), rs.getInt("line_no"),
                                    rs.getString("lot_code"), rs.getString("group_code"), rs.getString("uom_code"),
                                    sent, accepted, rejected, rs.getString("reject_reason"),
                                    // Unknown rejects leave the shortage unknown, never zero.
                                    rejected == null ? null : accepted.add(rejected).subtract(sent)));
                }, args.toArray());
        Map<UUID, Map<UUID, AttachmentRefDto>> files = new HashMap<>();
        jdbc.query("select id, client_id, subject_id, file_name, content_type, byte_size from attachments"
                        + " where farm_id = ? and subject_type = 'handover_receipt' and status = 'complete'",
                rs -> {
                    files.computeIfAbsent(rs.getObject("subject_id", UUID.class), k -> new HashMap<>())
                            .put(rs.getObject("client_id", UUID.class), new AttachmentRefDto(
                                    rs.getObject("id", UUID.class), rs.getString("file_name"),
                                    rs.getString("content_type"), rs.getLong("byte_size")));
                }, farmId);
        return jdbc.query("select r.id, r.receipt_no, r.sheet_id, s.sheet_no, r.delivery_note_id, d.note_no,"
                        + " o.order_code, cp.name as buyer_name, r.received_at, r.receiver_name, r.received_weight_kg,"
                        + " r.signature_client_id, r.photo_client_id, coalesce(r.no_photo_reason, w.no_photo_reason)"
                        + " as no_photo_reason, r.notes, r.created_at"
                        + " from com_handover_receipts r"
                        + " left join com_handover_proof_waivers w on w.receipt_id = r.id and w.farm_id = r.farm_id"
                        + " join com_loading_sheets s on s.id = r.sheet_id and s.farm_id = r.farm_id"
                        + " join com_delivery_notes d on d.id = r.delivery_note_id and d.farm_id = r.farm_id"
                        + " join com_orders o on o.id = s.order_id and o.farm_id = s.farm_id"
                        + " join com_counterparties cp on cp.id = o.counterparty_id and cp.farm_id = o.farm_id"
                        + " where r.farm_id = ?" + (receiptId == null ? "" : " and r.id = ?")
                        + " order by r.received_at desc limit 500",
                (rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    Map<UUID, AttachmentRefDto> mine = files.getOrDefault(id, Map.of());
                    UUID photoClientId = rs.getObject("photo_client_id", UUID.class);
                    AttachmentRefDto signature = mine.get(rs.getObject("signature_client_id", UUID.class));
                    AttachmentRefDto photo = photoClientId == null ? null : mine.get(photoClientId);
                    boolean complete = signature != null
                            && (photoClientId == null || photo != null || rs.getString("no_photo_reason") != null);
                    return new HandoverReceiptDto(id, farmId, rs.getString("receipt_no"),
                            rs.getObject("sheet_id", UUID.class), rs.getString("sheet_no"),
                            rs.getObject("delivery_note_id", UUID.class), rs.getString("note_no"),
                            rs.getString("order_code"), rs.getString("buyer_name"),
                            rs.getTimestamp("received_at").toInstant(), rs.getString("receiver_name"),
                            rs.getBigDecimal("received_weight_kg"), rs.getString("no_photo_reason"),
                            rs.getString("notes"), complete ? "complete" : "waiting_upload",
                            rs.getObject("signature_client_id", UUID.class), photoClientId, signature, photo,
                            lines.getOrDefault(id, List.of()), rs.getTimestamp("created_at").toInstant());
                }, args.toArray());
    }
}
