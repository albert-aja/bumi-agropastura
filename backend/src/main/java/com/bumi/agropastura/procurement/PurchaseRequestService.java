package com.bumi.agropastura.procurement;

import com.bumi.agropastura.procurement.ProcurementDtos.PurchaseRequestDto;
import com.bumi.agropastura.procurement.ProcurementDtos.PurchaseRequestInput;
import com.bumi.agropastura.procurement.ProcurementDtos.PurchaseRequestLineDto;
import com.bumi.agropastura.procurement.ProcurementDtos.PurchaseRequestLineInput;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Requests to buy: draft, submitted, then approved or rejected by a manager. */
@Service
@RequiredArgsConstructor
public class PurchaseRequestService {

    private final JdbcTemplate jdbc;

    public List<PurchaseRequestDto> list(UUID farmId) {
        return load(farmId, null);
    }

    public PurchaseRequestDto get(UUID farmId, UUID id) {
        List<PurchaseRequestDto> found = load(farmId, id);
        if (found.isEmpty()) throw new AccessDeniedException("access denied");
        return found.get(0);
    }

    private List<PurchaseRequestDto> load(UUID farmId, UUID id) {
        String where = "r.farm_id = ?" + (id == null ? "" : " and r.id = ?");
        Object[] args = id == null ? new Object[]{farmId} : new Object[]{farmId, id};
        Map<UUID, List<PurchaseRequestLineDto>> lines = new LinkedHashMap<>();
        jdbc.query("select l.request_id, l.id, l.inv_item_id, i.name, i.uom_code, l.quantity, l.needed_by, l.source,"
                + " (select o.order_code from com_order_lines ol join com_orders o on o.id = ol.order_id"
                + "   where ol.purchase_request_line_id = l.id and o.status <> 'cancelled' limit 1) order_code"
                + " from prc_purchase_request_lines l join inv_items i on i.id = l.inv_item_id"
                + " where l.request_id in (select r.id from prc_purchase_requests r where " + where
                + " order by r.created_at desc limit 200) order by i.name", rs -> {
            Date needed = rs.getDate("needed_by");
            lines.computeIfAbsent(rs.getObject("request_id", UUID.class), k -> new ArrayList<>())
                    .add(new PurchaseRequestLineDto(rs.getObject("id", UUID.class),
                            rs.getObject("inv_item_id", UUID.class), rs.getString("name"), rs.getString("uom_code"),
                            rs.getBigDecimal("quantity"), needed == null ? null : needed.toLocalDate(),
                            rs.getString("source"), rs.getString("order_code")));
        }, args);
        return jdbc.query("select r.* from prc_purchase_requests r where " + where
                + " order by r.created_at desc limit 200", (rs, n) -> {
            UUID requestId = rs.getObject("id", UUID.class);
            UUID createdBy = rs.getObject("created_by", UUID.class);
            UUID decidedBy = rs.getObject("decided_by", UUID.class);
            Timestamp decidedAt = rs.getTimestamp("decided_at");
            return new PurchaseRequestDto(requestId, rs.getString("status"), rs.getString("note"), createdBy,
                    rs.getTimestamp("created_at").toInstant(), decidedBy,
                    decidedAt == null ? null : decidedAt.toInstant(), rs.getString("decision_note"),
                    Objects.equals(createdBy, decidedBy), lines.getOrDefault(requestId, List.of()));
        }, args);
    }

    @Transactional
    public PurchaseRequestDto create(UUID farmId, UUID orgId, UUID user, PurchaseRequestInput input) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into prc_purchase_requests (id, organization_id, farm_id, note, created_by)"
                + " values (?,?,?,?,?)", id, orgId, farmId, blankToNull(input.note()), user);
        writeLines(farmId, orgId, id, input.lines());
        return get(farmId, id);
    }

    @Transactional
    public PurchaseRequestDto update(UUID farmId, UUID orgId, UUID id, PurchaseRequestInput input) {
        requireStatus(farmId, id, "draft");
        jdbc.update("update prc_purchase_requests set note = ? where farm_id = ? and id = ?",
                blankToNull(input.note()), farmId, id);
        jdbc.update("delete from prc_purchase_request_lines where farm_id = ? and request_id = ?", farmId, id);
        writeLines(farmId, orgId, id, input.lines());
        return get(farmId, id);
    }

    private void writeLines(UUID farmId, UUID orgId, UUID requestId, List<PurchaseRequestLineInput> lines) {
        long items = lines.stream().map(PurchaseRequestLineInput::itemId).distinct().count();
        if (items != lines.size()) throw new IllegalArgumentException("an item can appear once on a request");
        for (PurchaseRequestLineInput line : lines) {
            Integer known = jdbc.queryForObject("select count(*) from inv_items where id = ? and organization_id = ?",
                    Integer.class, line.itemId(), orgId);
            if (known == null || known == 0) throw new AccessDeniedException("access denied");
            jdbc.update("insert into prc_purchase_request_lines (organization_id, farm_id, request_id, inv_item_id,"
                            + " quantity, needed_by, source) values (?,?,?,?,?,?,?)",
                    orgId, farmId, requestId, line.itemId(), line.quantity(),
                    line.neededBy() == null ? null : Date.valueOf(line.neededBy()),
                    line.source() == null ? "manual" : line.source());
        }
    }

    @Transactional
    public PurchaseRequestDto submit(UUID farmId, UUID id) {
        requireStatus(farmId, id, "draft");
        jdbc.update("update prc_purchase_requests set status = 'submitted' where farm_id = ? and id = ?", farmId, id);
        return get(farmId, id);
    }

    @Transactional
    public PurchaseRequestDto decide(UUID farmId, UUID id, UUID user, boolean approve, String note) {
        if (!approve && blankToNull(note) == null) throw new IllegalArgumentException("a rejection needs a note");
        requireStatus(farmId, id, "submitted");
        jdbc.update("update prc_purchase_requests set status = ?, decided_by = ?, decided_at = now(),"
                        + " decision_note = ? where farm_id = ? and id = ?",
                approve ? "approved" : "rejected", user, blankToNull(note), farmId, id);
        return get(farmId, id);
    }

    @Transactional
    public PurchaseRequestDto cancel(UUID farmId, UUID id, Role role) {
        String status = lock(farmId, id);
        if (status.equals("cancelled")) return get(farmId, id);
        if (status.equals("rejected")) throw conflict("a rejected request cannot be cancelled");
        if (status.equals("approved")) {
            if (!role.atLeast(Role.MANAGER)) throw new AccessDeniedException("a manager must cancel an approved request");
            if (get(farmId, id).lines().stream().anyMatch(l -> l.orderCode() != null)) {
                throw conflict("cancel the order made from this request first");
            }
        }
        jdbc.update("update prc_purchase_requests set status = 'cancelled' where farm_id = ? and id = ?", farmId, id);
        return get(farmId, id);
    }

    private void requireStatus(UUID farmId, UUID id, String expected) {
        String status = lock(farmId, id);
        if (!status.equals(expected)) throw conflict("this request is " + status);
    }

    private String lock(UUID farmId, UUID id) {
        List<String> status = jdbc.queryForList(
                "select status from prc_purchase_requests where farm_id = ? and id = ? for update",
                String.class, farmId, id);
        if (status.isEmpty()) throw new AccessDeniedException("access denied");
        return status.get(0);
    }

    private static ConflictException conflict(String message) {
        return new ConflictException("INVALID_STATE_TRANSITION", message);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
