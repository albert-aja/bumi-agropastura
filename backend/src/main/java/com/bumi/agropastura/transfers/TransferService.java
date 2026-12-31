package com.bumi.agropastura.transfers;

import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.inventory.InventoryDtos.IssueRequest;
import com.bumi.agropastura.inventory.InventoryDtos.ReceiptRequest;
import com.bumi.agropastura.inventory.InventoryService;
import com.bumi.agropastura.manure.ManureLotService;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.transfers.TransferDtos.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Circular internal transfers (residue -> feed, manure -> soil, by-product -> feed, shared resources).
 * Writes the internal_transfers row, optional manure/inventory stock move, trace lot, trace edge,
 * and outbox event atomically inside one transaction. Missing costs stay NULL / incomplete.
 */
@Service
@RequiredArgsConstructor
public class TransferService {

    private static final String TRANSFER_SELECT =
            "select t.id, t.transfer_date, t.origin_domain, t.origin_entity_id,"
                    + " t.dest_domain, t.dest_entity_id, t.transfer_kind, t.item_label,"
                    + " t.quantity, t.uom_code, t.unit_cost, t.total_cost, t.currency,"
                    + " t.trace_lot_id, tl.lot_code as trace_lot_code,"
                    + " t.source_trace_lot_id, sl.lot_code as source_trace_lot_code,"
                    + " t.manure_lot_id, t.stock_action, t.inv_item_id, t.inv_bin_id,"
                    + " t.inv_ledger_id, t.notes, t.created_at"
                    + " from current_internal_transfers t"
                    + " left join trace_lots tl on tl.id = t.trace_lot_id"
                    + " left join trace_lots sl on sl.id = t.source_trace_lot_id";

    public static final String HOME_GROWN_HOLD_REASON = "HOME_GROWN_FEED_QA_PENDING";

    private final JdbcTemplate jdbc;
    private final InventoryService inventory;
    private final ManureLotService manureLots;
    private final DomainEventPublisher events;

    @Transactional
    public TransferDto create(UUID farmId, UUID orgId, UUID user, TransferCreateRequest r) {
        Integer uomOk = jdbc.queryForObject(
                "select count(*) from uom_definitions where code = ?", Integer.class, r.uomCode().trim());
        if (uomOk == null || uomOk == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown uomCode: " + r.uomCode());
        }

        if (r.originEntityId() != null) requireDomainEntity(farmId, orgId, r.originDomain(), r.originEntityId());
        if (r.destEntityId() != null) requireDomainEntity(farmId, orgId, r.destDomain(), r.destEntityId());

        UUID sourceLotId = r.sourceTraceLotId();
        if (r.manureLotId() != null) {
            List<Map<String, Object>> mRows = jdbc.queryForList(
                    "select trace_lot_id, uom_code from manure_lots where id = ? and farm_id = ? for update",
                    r.manureLotId(), farmId);
            if (mRows.isEmpty()) {
                throw new AccessDeniedException("access denied");
            }
            UUID manureTraceLotId = (UUID) mRows.get(0).get("trace_lot_id");
            if (sourceLotId != null && !sourceLotId.equals(manureTraceLotId)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "sourceTraceLotId does not match manureLotId");
            }
            sourceLotId = manureTraceLotId;
        }

        if (sourceLotId != null) {
            List<String> statuses = jdbc.queryForList(
                    "select status from trace_lots where id = ? and farm_id = ?",
                    String.class, sourceLotId, farmId);
            if (statuses.isEmpty()) {
                throw new AccessDeniedException("access denied");
            }
            String st = statuses.get(0);
            if ("voided".equals(st)) throw new ConflictException("source lot is voided");
            if ("quarantined".equals(st)) throw new ConflictException("source lot is quarantined");
        }

        UUID transferId = UUID.randomUUID();
        UUID transferLotId = UUID.randomUUID();
        String lotCode = "XFER-" + r.transferDate().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + transferId.toString().substring(0, 8).toUpperCase(Locale.ROOT);
        String uom = r.uomCode().trim();
        String notes = r.notes() == null || r.notes().isBlank() ? null : r.notes().trim();

        // 1. Draw manure stock if linked (enforces quarantine, balance, and marks lot consumed when empty)
        if (r.manureLotId() != null) {
            manureLots.draw(farmId, r.manureLotId(), transferId, "to_soil",
                    r.quantity(), transferId, r.transferDate(), notes, user);
        }

        // 2. Resolve costs & execute optional inventory stock move atomically
        BigDecimal unitCost = r.unitCost() == null ? null : r.unitCost().setScale(4, RoundingMode.HALF_UP);
        BigDecimal totalCost = r.totalCost() == null ? null : r.totalCost().setScale(4, RoundingMode.HALF_UP);
        if (unitCost != null && totalCost == null) {
            totalCost = r.quantity().multiply(unitCost).setScale(4, RoundingMode.HALF_UP);
        } else if (totalCost != null && unitCost == null) {
            unitCost = totalCost.divide(r.quantity(), 4, RoundingMode.HALF_UP);
        }

        UUID invLedgerId = null;
        UUID receivedInvLotId = null;
        if ("receive".equals(r.stockAction())) {
            if (r.invItemId() == null || r.invBinId() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "receive requires invItemId and invBinId");
            }
            BigDecimal receiptUnitCost = unitCost == null ? null : unitCost.setScale(2, RoundingMode.HALF_UP);
            InventoryService.ReceiptLedgerResult rec = inventory.receiveWithLedger(farmId, orgId, user,
                    new ReceiptRequest(r.invItemId(), r.invBinId(), lotCode, r.expiresOn(), r.quantity(), receiptUnitCost));
            invLedgerId = rec.ledgerId();
            receivedInvLotId = rec.lotId();
            // home-grown feed stays undrawable until a supervisor has inspected and released the lot
            if (isFeedItem(r.invItemId())) {
                jdbc.update("insert into inv_lot_hold_events (farm_id, lot_id, action, reason, reason_code, recorded_by)"
                        + " values (?, ?, 'hold', ?, 'QA_HOLD', ?)",
                        farmId, receivedInvLotId, HOME_GROWN_HOLD_REASON, user);
            }
        } else if ("issue".equals(r.stockAction())) {
            if (r.invItemId() == null || r.issueReferenceType() == null || r.issueReferenceId() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "issue requires invItemId, issueReferenceType, and issueReferenceId");
            }
            InventoryService.IssueLedgerResult iss = inventory.issueWithLedger(farmId, orgId, user,
                    new IssueRequest(r.invItemId(), r.quantity(), r.issueReferenceType(), r.issueReferenceId(), null),
                    true);
            invLedgerId = iss.firstLedgerId();
            if (unitCost == null && totalCost == null
                    && !iss.result().costIncomplete() && iss.result().totalCostIdr() != null) {
                totalCost = iss.result().totalCostIdr().setScale(4, RoundingMode.HALF_UP);
                unitCost = totalCost.divide(r.quantity(), 4, RoundingMode.HALF_UP);
            }
        }

        // 3. Create trace lot for this transfer + parent -> child edge
        jdbc.update("insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind, origin_domain,"
                        + " origin_entity_id, quantity, uom_code, status, harvested_on, created_by)"
                        + " values (?,?,?,?,'internal_transfer','internal_transfer',?,?,?,'active',?,?)",
                transferLotId, orgId, farmId, lotCode, transferId, r.quantity(), uom, Date.valueOf(r.transferDate()), user);

        if (sourceLotId != null) {
            jdbc.update("insert into trace_lot_edges (organization_id, farm_id, parent_lot_id, child_lot_id,"
                            + " relation_type, source_domain, source_event_id, quantity, uom_code)"
                            + " values (?,?,?,?,'internal_transfer','internal_transfer',?,?,?)",
                    orgId, farmId, sourceLotId, transferLotId, transferId, r.quantity(), uom);
        }

        if (receivedInvLotId != null) {
            inventory.linkTraceLot(farmId, receivedInvLotId, transferLotId, user);
            if (sourceLotId != null) {
                inventory.linkTraceLot(farmId, receivedInvLotId, sourceLotId, user);
            }
        }

        // 4. Insert internal_transfers row
        jdbc.update("insert into internal_transfers (id, organization_id, farm_id, transfer_date,"
                        + " origin_domain, origin_entity_id, dest_domain, dest_entity_id,"
                        + " transfer_kind, item_label, quantity, uom_code, unit_cost, total_cost,"
                        + " trace_lot_id, source_trace_lot_id, manure_lot_id, stock_action,"
                        + " inv_item_id, inv_bin_id, inv_ledger_id, notes, recorded_by)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                transferId, orgId, farmId, Date.valueOf(r.transferDate()),
                r.originDomain(), r.originEntityId(), r.destDomain(), r.destEntityId(),
                r.transferKind(), r.itemLabel().trim(), r.quantity(), uom, unitCost, totalCost,
                transferLotId, sourceLotId, r.manureLotId(), r.stockAction(),
                r.invItemId(), r.invBinId(), invLedgerId, notes, user);

        // 5. Publish domain outbox event
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("transferId", transferId);
        payload.put("transferKind", r.transferKind());
        payload.put("destDomain", r.destDomain());
        if (r.destEntityId() != null) payload.put("destEntityId", r.destEntityId());
        payload.put("quantity", r.quantity());
        payload.put("uomCode", uom);
        payload.put("traceLotId", transferLotId);
        if (sourceLotId != null) payload.put("sourceTraceLotId", sourceLotId);
        if (totalCost != null) payload.put("totalCost", totalCost);
        events.publish(farmId, DomainEventPublisher.INTERNAL_TRANSFER_RECORDED, "internal_transfer", transferId, payload);

        return jdbc.queryForObject(TRANSFER_SELECT + " where t.id = ? and t.farm_id = ?",
                (rs, i) -> mapRow(rs, true), transferId, farmId);
    }

    public List<TransferDto> list(UUID farmId, LocalDate from, LocalDate to, String kind,
                                  int limit, int offset, boolean includeCost) {
        int bounded = Math.max(1, Math.min(limit, 500));
        int off = Math.max(0, offset);
        StringBuilder sql = new StringBuilder(TRANSFER_SELECT + " where t.farm_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        if (from != null) {
            sql.append(" and t.transfer_date >= ?");
            args.add(Date.valueOf(from));
        }
        if (to != null) {
            sql.append(" and t.transfer_date <= ?");
            args.add(Date.valueOf(to));
        }
        if (kind != null && !kind.isBlank()) {
            sql.append(" and t.transfer_kind = ?");
            args.add(kind.trim());
        }
        sql.append(" order by t.transfer_date desc, t.created_at desc, t.id desc limit ? offset ?");
        args.add(bounded);
        args.add(off);
        return jdbc.query(sql.toString(), (rs, i) -> mapRow(rs, includeCost), args.toArray());
    }

    public TransferSummaryDto summary(UUID farmId, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from must not be after to");
        }
        int[] totalCount = {0};
        int[] unpricedTotal = {0};
        BigDecimal[] knownSum = {BigDecimal.ZERO};
        List<TransferKindSummaryDto> byKind = jdbc.query(
                "select transfer_kind, count(*) cnt,"
                        + " coalesce(sum(total_cost), 0) known_cost,"
                        + " count(*) filter (where total_cost is null) unpriced_cnt"
                        + " from current_internal_transfers"
                        + " where farm_id = ? and transfer_date between ? and ?"
                        + " group by transfer_kind order by transfer_kind",
                (rs, i) -> {
                    int cnt = rs.getInt("cnt");
                    int unpriced = rs.getInt("unpriced_cnt");
                    BigDecimal known = rs.getBigDecimal("known_cost");
                    boolean inc = unpriced > 0;
                    totalCount[0] += cnt;
                    unpricedTotal[0] += unpriced;
                    knownSum[0] = knownSum[0].add(known);
                    return new TransferKindSummaryDto(
                            rs.getString("transfer_kind"), cnt, known, unpriced, inc ? null : known, inc);
                }, farmId, Date.valueOf(from), Date.valueOf(to));
        boolean inc = unpricedTotal[0] > 0;
        return new TransferSummaryDto(from, to, "IDR", totalCount[0], unpricedTotal[0], inc,
                knownSum[0], inc ? null : knownSum[0], byKind);
    }

    private void requireDomainEntity(UUID farmId, UUID orgId, String domain, UUID entityId) {
        boolean ok = switch (domain) {
            case "crop", "horticulture_hydroponics" ->
                    exists("select 1 from blocks where id = ? and farm_id = ?", entityId, farmId)
                    || exists("select 1 from zones where id = ? and farm_id = ?", entityId, farmId);
            case "livestock" ->
                    exists("select 1 from animal_groups where id = ? and farm_id = ?", entityId, farmId)
                    || exists("select 1 from livestock_pens where id = ? and farm_id = ?", entityId, farmId);
            case "inventory" ->
                    exists("select 1 from inv_items where id = ? and organization_id = ?", entityId, orgId)
                    || exists("select 1 from inv_warehouses where id = ? and farm_id = ?", entityId, farmId)
                    || exists("select 1 from fertilizer_batches where id = ? and farm_id = ?", entityId, farmId);
            case "post_production" ->
                    exists("select 1 from trace_lots where id = ? and farm_id = ?", entityId, farmId);
            default -> false;
        };
        if (!ok) {
            throw new AccessDeniedException("access denied");
        }
    }

    private boolean isFeedItem(UUID itemId) {
        return exists("select 1 from inv_items where id = ? and category = 'feed'", itemId);
    }

    private boolean exists(String sql, Object... args) {
        return !jdbc.queryForList(sql, args).isEmpty();
    }

    private static TransferDto mapRow(java.sql.ResultSet rs, boolean includeCost) throws java.sql.SQLException {
        return new TransferDto(
                rs.getObject("id", UUID.class),
                rs.getObject("transfer_date", LocalDate.class),
                rs.getString("origin_domain"),
                rs.getObject("origin_entity_id", UUID.class),
                rs.getString("dest_domain"),
                rs.getObject("dest_entity_id", UUID.class),
                rs.getString("transfer_kind"),
                rs.getString("item_label"),
                rs.getBigDecimal("quantity"),
                rs.getString("uom_code"),
                includeCost ? rs.getBigDecimal("unit_cost") : null,
                includeCost ? rs.getBigDecimal("total_cost") : null,
                includeCost ? rs.getString("currency") : null,
                rs.getObject("trace_lot_id", UUID.class),
                rs.getString("trace_lot_code"),
                rs.getObject("source_trace_lot_id", UUID.class),
                rs.getString("source_trace_lot_code"),
                rs.getObject("manure_lot_id", UUID.class),
                rs.getString("stock_action"),
                rs.getObject("inv_item_id", UUID.class),
                rs.getObject("inv_bin_id", UUID.class),
                rs.getObject("inv_ledger_id", UUID.class),
                rs.getString("notes"),
                rs.getObject("created_at", OffsetDateTime.class));
    }
}
