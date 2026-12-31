package com.bumi.agropastura.procurement;

import com.bumi.agropastura.commerce.CommerceDtos.CounterpartyCreateRequest;
import com.bumi.agropastura.commerce.CommerceDtos.CounterpartyDto;
import com.bumi.agropastura.commerce.CounterpartyService;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.procurement.ProcurementDtos.StockOrderDto;
import com.bumi.agropastura.procurement.ProcurementDtos.StockOrderLineDto;
import com.bumi.agropastura.procurement.ProcurementDtos.StockOrderLineInput;
import com.bumi.agropastura.procurement.ProcurementDtos.StockOrderRequest;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Suppliers and stock orders. A stock order is a purchase order in com_orders
 * whose lines all point to a stock item.
 */
@Service
@RequiredArgsConstructor
public class StockOrderService {

    /** SQL test for "this order is a stock order", for a com_orders row aliased o. */
    static final String IS_STOCK_ORDER = "o.direction = 'purchase'"
            + " and exists (select 1 from com_order_lines x where x.order_id = o.id and x.inv_item_id is not null)"
            + " and not exists (select 1 from com_order_lines y where y.order_id = o.id and y.inv_item_id is null)";

    private final JdbcTemplate jdbc;
    private final CounterpartyService counterparties;
    private final DomainEventPublisher events;

    // ------------------------------------------------------------------ suppliers

    public List<CounterpartyDto> suppliers(UUID farmId, boolean includeContacts) {
        return counterparties.listCounterparties(farmId).stream()
                .filter(c -> isSupplierKind(c.partyKind()))
                .map(c -> includeContacts ? c : new CounterpartyDto(c.id(), c.farmId(), c.code(), c.name(),
                        c.partyKind(), null, null, null, null, null, c.paymentTermsDays(), c.active(), null,
                        c.createdAt()))
                .toList();
    }

    @Transactional
    public CounterpartyDto createSupplier(UUID farmId, UUID orgId, CounterpartyCreateRequest req, UUID actor) {
        if (!isSupplierKind(req.partyKind())) {
            throw new IllegalArgumentException("a supplier must be of kind supplier or both");
        }
        return counterparties.createCounterparty(farmId, orgId, req, actor);
    }

    private static boolean isSupplierKind(String kind) {
        return "supplier".equals(kind) || "both".equals(kind);
    }

    // ------------------------------------------------------------------ orders

    public List<StockOrderDto> orders(UUID farmId, List<String> statuses, boolean includePrices) {
        return load(farmId, null, statuses, includePrices);
    }

    public StockOrderDto order(UUID farmId, UUID orderId, boolean includePrices) {
        List<StockOrderDto> found = load(farmId, orderId, null, includePrices);
        if (found.isEmpty()) throw new AccessDeniedException("access denied");
        return found.get(0);
    }

    private List<StockOrderDto> load(UUID farmId, UUID orderId, List<String> statuses, boolean includePrices) {
        StringBuilder where = new StringBuilder("o.farm_id = ? and ").append(IS_STOCK_ORDER);
        List<Object> args = new ArrayList<>(List.of(farmId));
        if (orderId != null) {
            where.append(" and o.id = ?");
            args.add(orderId);
        }
        if (statuses != null && !statuses.isEmpty()) {
            where.append(" and o.status in (").append("?,".repeat(statuses.size() - 1)).append("?)");
            args.addAll(statuses);
        }

        // Lines of the newest 500 orders only, loaded in one query.
        String ids = "select o.id from com_orders o where " + where
                + " order by o.order_date desc, o.created_at desc limit 500";
        Map<UUID, List<StockOrderLineDto>> lines = new LinkedHashMap<>();
        jdbc.query("select l.order_id, l.id, l.inv_item_id, i.name, l.uom_code, l.quantity, l.unit_price_idr,"
                        + " coalesce((select sum(rl.accepted_qty) from prc_goods_receipt_lines rl"
                        + "   join prc_goods_receipts r on r.id = rl.receipt_id"
                        + "  where rl.order_line_id = l.id and r.status = 'confirmed'), 0) accepted"
                        + " from com_order_lines l join inv_items i on i.id = l.inv_item_id"
                        + " where l.order_id in (" + ids + ") order by l.order_id, l.line_no", rs -> {
            BigDecimal ordered = rs.getBigDecimal("quantity");
            BigDecimal accepted = rs.getBigDecimal("accepted");
            lines.computeIfAbsent(rs.getObject("order_id", UUID.class), k -> new ArrayList<>())
                    .add(new StockOrderLineDto(
                            rs.getObject("id", UUID.class),
                            rs.getObject("inv_item_id", UUID.class),
                            rs.getString("name"),
                            rs.getString("uom_code"),
                            ordered,
                            accepted,
                            ordered.subtract(accepted).max(BigDecimal.ZERO),
                            includePrices ? rs.getBigDecimal("unit_price_idr") : null));
        }, args.toArray());

        return jdbc.query("select o.id, o.order_code, o.counterparty_id, cp.name supplier_name, o.order_date,"
                        + " o.expected_date, o.status, o.closed_short_reason, o.notes"
                        + " from com_orders o join com_counterparties cp on cp.id = o.counterparty_id"
                        + " where " + where + " order by o.order_date desc, o.created_at desc limit 500",
                (rs, n) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    Date expected = rs.getDate("expected_date");
                    return new StockOrderDto(id, rs.getString("order_code"),
                            rs.getObject("counterparty_id", UUID.class), rs.getString("supplier_name"),
                            rs.getDate("order_date").toLocalDate(),
                            expected == null ? null : expected.toLocalDate(),
                            rs.getString("status"), rs.getString("closed_short_reason"), rs.getString("notes"),
                            lines.getOrDefault(id, List.of()));
                }, args.toArray());
    }

    @Transactional
    public StockOrderDto create(UUID farmId, UUID orgId, StockOrderRequest req, UUID actor) {
        if (req.expectedDate() != null && req.expectedDate().isBefore(req.orderDate())) {
            throw new IllegalArgumentException("expectedDate must be >= orderDate");
        }
        List<String> kinds = jdbc.queryForList(
                "select party_kind from com_counterparties where farm_id = ? and id = ?",
                String.class, farmId, req.supplierId());
        if (kinds.isEmpty()) throw new AccessDeniedException("access denied");
        if (!isSupplierKind(kinds.get(0))) throw new IllegalArgumentException("this party is not a supplier");

        UUID orderId = UUID.randomUUID();
        try {
            jdbc.update("insert into com_orders (id, organization_id, farm_id, order_code, direction,"
                            + " counterparty_id, order_date, expected_date, notes, created_by)"
                            + " values (?,?,?,?,'purchase',?,?,?,?,?)",
                    orderId, orgId, farmId, req.orderCode().trim(), req.supplierId(),
                    Date.valueOf(req.orderDate()),
                    req.expectedDate() == null ? null : Date.valueOf(req.expectedDate()),
                    req.notes() == null || req.notes().isBlank() ? null : req.notes().trim(), actor);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("order code already exists");
        }
        int lineNo = 1;
        for (StockOrderLineInput line : req.lines()) {
            addLine(farmId, orgId, orderId, lineNo++, line);
        }
        return order(farmId, orderId, true);
    }

    private void addLine(UUID farmId, UUID orgId, UUID orderId, int lineNo, StockOrderLineInput line) {
        List<Map<String, Object>> items = jdbc.queryForList(
                "select code, uom_code from inv_items where id = ? and organization_id = ?", line.itemId(), orgId);
        if (items.isEmpty()) throw new AccessDeniedException("access denied");
        if (line.requestLineId() != null) claimRequestLine(farmId, line);
        BigDecimal total = line.unitPriceIdr() == null ? null
                : line.quantity().multiply(line.unitPriceIdr()).setScale(2, RoundingMode.HALF_UP);
        jdbc.update("insert into com_order_lines (id, organization_id, farm_id, order_id, line_no, product_code,"
                        + " quantity, uom_code, unit_price_idr, line_total_idr, inv_item_id, purchase_request_line_id)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?)",
                UUID.randomUUID(), orgId, farmId, orderId, lineNo, items.get(0).get("code"), line.quantity(),
                items.get(0).get("uom_code"), line.unitPriceIdr(), total, line.itemId(), line.requestLineId());
    }

    /** An approved request line can be ordered once; cancelling that order frees it. */
    private void claimRequestLine(UUID farmId, StockOrderLineInput line) {
        List<Map<String, Object>> found = jdbc.queryForList(
                "select l.inv_item_id, r.status from prc_purchase_request_lines l"
                        + " join prc_purchase_requests r on r.id = l.request_id"
                        + " where l.farm_id = ? and l.id = ? for update of r", farmId, line.requestLineId());
        if (found.isEmpty() || !line.itemId().equals(found.get(0).get("inv_item_id"))) {
            throw new AccessDeniedException("access denied");
        }
        if (!"approved".equals(found.get(0).get("status"))) {
            throw new ConflictException("REQUEST_NOT_APPROVED", "this purchase request is not approved");
        }
        Integer ordered = jdbc.queryForObject("select count(*) from com_order_lines l join com_orders o"
                        + " on o.id = l.order_id where l.farm_id = ? and l.purchase_request_line_id = ?"
                        + " and o.status <> 'cancelled'", Integer.class, farmId, line.requestLineId());
        if (ordered != null && ordered > 0) {
            throw new ConflictException("REQUEST_ALREADY_ORDERED", "this request line is already on an order");
        }
    }

    @Transactional
    public StockOrderDto confirm(UUID farmId, UUID orderId) {
        String status = lockStatus(farmId, orderId);
        if (status.equals("confirmed")) return order(farmId, orderId, true);
        require(status.equals("draft"), status, "confirmed");
        setStatus(farmId, orderId, "confirmed");
        events.publish(farmId, DomainEventPublisher.COMMERCE_ORDER_CONFIRMED, "com_orders", orderId,
                Map.of("orderId", orderId.toString(), "status", "confirmed"));
        return order(farmId, orderId, true);
    }

    @Transactional
    public StockOrderDto cancel(UUID farmId, UUID orderId) {
        String status = lockStatus(farmId, orderId);
        if (status.equals("cancelled")) return order(farmId, orderId, true);
        require(status.equals("draft") || status.equals("confirmed"), status, "cancelled");
        setStatus(farmId, orderId, "cancelled");
        return order(farmId, orderId, true);
    }

    /** Ends a partly delivered order: the rest is not coming. */
    @Transactional
    public StockOrderDto closeShort(UUID farmId, UUID orderId, String reason) {
        String status = lockStatus(farmId, orderId);
        require(status.equals("partial"), status, "fulfilled");
        jdbc.update("update com_orders set status = 'fulfilled', closed_short_reason = ?"
                + " where farm_id = ? and id = ?", reason.trim(), farmId, orderId);
        return order(farmId, orderId, true);
    }

    /** Locks the order row and returns its status. Unknown, foreign, and free-text orders are refused. */
    String lockStatus(UUID farmId, UUID orderId) {
        List<String> status = jdbc.queryForList(
                "select o.status from com_orders o where o.farm_id = ? and o.id = ? and " + IS_STOCK_ORDER
                        + " for update of o", String.class, farmId, orderId);
        if (status.isEmpty()) throw new AccessDeniedException("access denied");
        return status.get(0);
    }

    void setStatus(UUID farmId, UUID orderId, String status) {
        jdbc.update("update com_orders set status = ? where farm_id = ? and id = ?", status, farmId, orderId);
    }

    private static void require(boolean allowed, String from, String to) {
        if (!allowed) {
            throw new ConflictException("INVALID_STATE_TRANSITION", "cannot transition order from " + from + " to " + to);
        }
    }
}
