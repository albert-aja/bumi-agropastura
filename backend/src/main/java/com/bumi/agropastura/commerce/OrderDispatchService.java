package com.bumi.agropastura.commerce;

import com.bumi.agropastura.commerce.CommerceDtos.*;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.util.*;
import static com.bumi.agropastura.commerce.CommerceMath.*;
import static com.bumi.agropastura.commerce.CommerceRows.*;

/** Orders, weighbridge tickets, and lot dispatch. */
@Service
@RequiredArgsConstructor
class OrderDispatchService {

    private final JdbcTemplate jdbc;
    private final DomainEventPublisher events;
    private final CommerceRows rows;

    // --------------------------------------------------------- Slice 15: Orders, Weighbridge, Lot Dispatch

    public List<OrderDto> listOrders(UUID farmId, boolean includePrices) {
        List<OrderDto> headers = jdbc.query("""
                select o.id, o.farm_id, o.order_code, o.direction, o.counterparty_id, cp.name as counterparty_name,
                       o.contract_id, o.quote_id, o.order_date, o.expected_date, o.status, o.notes, o.created_at
                  from com_orders o
                  join com_counterparties cp on cp.id = o.counterparty_id and cp.farm_id = o.farm_id
                 where o.farm_id = ?
                 order by o.order_date desc, o.created_at desc
                 limit 500
                """, (rs, i) -> new OrderDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getString("order_code"),
                rs.getString("direction"),
                rs.getObject("counterparty_id", UUID.class),
                rs.getString("counterparty_name"),
                rs.getObject("contract_id", UUID.class),
                rs.getObject("quote_id", UUID.class),
                rs.getDate("order_date").toLocalDate(),
                toLocalDate(rs.getDate("expected_date")),
                rs.getString("status"),
                rs.getString("notes"),
                List.of(),
                toInstant(rs.getTimestamp("created_at"))), farmId);
        if (headers.isEmpty()) return headers;

        Map<UUID, List<OrderLineDto>> linesByOrder = new HashMap<>();
        jdbc.query("""
                select id, order_id, line_no, product_code, grade, quantity, uom_code, unit_price_idr, line_total_idr
                  from com_order_lines
                 where farm_id = ?
                 order by order_id, line_no
                """, rs -> {
            UUID orderId = rs.getObject("order_id", UUID.class);
            OrderLineDto line = new OrderLineDto(
                    rs.getObject("id", UUID.class),
                    rs.getInt("line_no"),
                    rs.getString("product_code"),
                    rs.getString("grade"),
                    rs.getBigDecimal("quantity"),
                    rs.getString("uom_code"),
                    includePrices ? rs.getBigDecimal("unit_price_idr") : null,
                    includePrices ? rs.getBigDecimal("line_total_idr") : null);
            linesByOrder.computeIfAbsent(orderId, k -> new ArrayList<>()).add(line);
        }, farmId);

        return headers.stream().map(o -> new OrderDto(
                o.id(), o.farmId(), o.orderCode(), o.direction(), o.counterpartyId(), o.counterpartyName(),
                o.contractId(), o.quoteId(), o.orderDate(), o.expectedDate(), o.status(), o.notes(),
                linesByOrder.getOrDefault(o.id(), List.of()), o.createdAt())).toList();
    }

    @Transactional
    public OrderDto createOrder(UUID farmId, UUID orgId, OrderCreateRequest req, UUID actor) {
        rows.requireCounterparty(farmId, req.counterpartyId());
        if (req.contractId() != null) rows.requireContract(farmId, req.contractId());
        if (req.quoteId() != null) rows.requireQuote(farmId, req.quoteId());
        if (req.expectedDate() != null && req.expectedDate().isBefore(req.orderDate())) {
            throw new IllegalArgumentException("expectedDate must be >= orderDate");
        }
        UUID orderId = UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into com_orders (
                        id, organization_id, farm_id, order_code, direction, counterparty_id,
                        contract_id, quote_id, order_date, expected_date, notes, created_by
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, orderId, orgId, farmId, req.orderCode().trim(), req.direction(), req.counterpartyId(),
                    req.contractId(), req.quoteId(), Date.valueOf(req.orderDate()),
                    req.expectedDate() == null ? null : Date.valueOf(req.expectedDate()),
                    blankToNull(req.notes()), actor);
            int lineNo = 1;
            for (OrderLineInput line : req.lines()) {
                BigDecimal lineTotal = computeOrderLineTotal(line.quantity(), line.unitPriceIdr());
                jdbc.update("""
                        insert into com_order_lines (
                            id, organization_id, farm_id, order_id, line_no, product_code, grade,
                            quantity, uom_code, unit_price_idr, line_total_idr
                        ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, UUID.randomUUID(), orgId, farmId, orderId, lineNo++, line.productCode().trim(),
                        blankToNull(line.grade()), line.quantity(), line.uomCode().trim(),
                        line.unitPriceIdr(), lineTotal);
            }
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("order code or unit invalid");
        }
        return getOrder(farmId, orderId, true);
    }

    private static final Map<String, Set<String>> ALLOWED_ORDER_TRANSITIONS = Map.of(
            "draft", Set.of("confirmed", "cancelled"),
            "confirmed", Set.of("partial", "fulfilled", "cancelled"),
            "partial", Set.of("fulfilled", "cancelled"),
            "fulfilled", Set.of(),
            "cancelled", Set.of()
    );

    @Transactional
    public OrderDto updateOrderStatus(UUID farmId, UUID orderId, String status) {
        if (!ALLOWED_ORDER_TRANSITIONS.containsKey(status)) {
            throw new IllegalArgumentException("invalid order status: " + status);
        }
        String prev = jdbc.query("select status from com_orders where farm_id = ? and id = ? for update",
                rs -> rs.next() ? rs.getString(1) : null, farmId, orderId);
        if (prev == null) throw new IllegalArgumentException("order not found");
        if (prev.equals(status)) {
            return getOrder(farmId, orderId, true);
        }
        // A stock order's quantities come from goods receipts, so it cannot be marked delivered by hand.
        boolean deliveredByHand = status.equals("partial") || status.equals("fulfilled")
                || (status.equals("cancelled") && prev.equals("partial"));
        if (deliveredByHand && isStockOrder(farmId, orderId)) {
            throw new ConflictException("USE_GOODS_RECEIPT", "this stock order changes through goods receipts");
        }
        if (!ALLOWED_ORDER_TRANSITIONS.getOrDefault(prev, Set.of()).contains(status)) {
            throw new ConflictException("INVALID_STATE_TRANSITION",
                    "cannot transition order from " + prev + " to " + status);
        }
        jdbc.update("update com_orders set status = ? where farm_id = ? and id = ?", status, farmId, orderId);
        if ("confirmed".equals(status)) {
            events.publish(farmId, DomainEventPublisher.COMMERCE_ORDER_CONFIRMED, "com_orders", orderId,
                    Map.of("orderId", orderId.toString(), "status", status));
        }
        return getOrder(farmId, orderId, true);
    }

    private boolean isStockOrder(UUID farmId, UUID orderId) {
        Integer n = jdbc.queryForObject("select count(*) from com_order_lines"
                + " where farm_id = ? and order_id = ? and inv_item_id is not null", Integer.class, farmId, orderId);
        return n != null && n > 0;
    }

    public List<WeighbridgeTicketDto> listWeighbridgeTickets(UUID farmId) {
        return jdbc.query("""
                select t.id, t.farm_id, t.ticket_no, t.order_id, o.order_code, t.truck_load_id, t.mill_ticket_id,
                       t.vehicle_plate, t.driver_name, t.gross_kg, t.tare_kg, t.net_kg, t.deduction_kg,
                       t.weighed_at, t.corrects_id, t.voided, t.notes, t.created_at
                  from current_com_weighbridge_tickets t
                  left join com_orders o on o.id = t.order_id and o.farm_id = t.farm_id
                 where t.farm_id = ?
                 order by t.weighed_at desc, t.created_at desc
                 limit 500
                """, rows::mapWeighbridgeTicket, farmId);
    }

    @Transactional
    public WeighbridgeTicketDto createWeighbridgeTicket(UUID farmId, UUID orgId, WeighbridgeTicketCreateRequest req, UUID actor) {
        if (req.orderId() != null) rows.requireOrder(farmId, req.orderId());
        if (req.truckLoadId() != null) rows.requireExists(farmId, "truck_loads", req.truckLoadId(), "truck load not found");
        if (req.millTicketId() != null) rows.requireExists(farmId, "mill_tickets", req.millTicketId(), "mill ticket not found");
        if (req.correctsId() != null) rows.requireExists(farmId, "com_weighbridge_tickets", req.correctsId(), "original ticket not found");
        computeWeighbridgeNet(req.grossKg(), req.tareKg(), req.deductionKg());
        BigDecimal ded = req.deductionKg() == null ? BigDecimal.ZERO : req.deductionKg();
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into com_weighbridge_tickets (
                        id, organization_id, farm_id, ticket_no, order_id, truck_load_id, mill_ticket_id,
                        vehicle_plate, driver_name, gross_kg, tare_kg, deduction_kg, weighed_at,
                        corrects_id, notes, created_by
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, orgId, farmId, req.ticketNo().trim(), req.orderId(), req.truckLoadId(), req.millTicketId(),
                    req.vehiclePlate().trim(), blankToNull(req.driverName()), req.grossKg(), req.tareKg(), ded,
                    Timestamp.from(req.weighedAt()), req.correctsId(), blankToNull(req.notes()), actor);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("weighbridge ticket conflicts with existing correction");
        }
        return getWeighbridgeTicket(farmId, id);
    }

    public List<LotDispatchDto> listDispatches(UUID farmId) {
        return jdbc.query("""
                select d.id, d.farm_id, d.dispatch_code, d.order_id, o.order_code,
                       d.trace_lot_id, l.lot_code, d.weighbridge_ticket_id, t.ticket_no,
                       d.quantity, d.uom_code, d.weight_kg, d.dispatched_on, d.notes, d.created_at
                  from com_lot_dispatches d
                  join com_orders o on o.id = d.order_id and o.farm_id = d.farm_id
                  join trace_lots l on l.id = d.trace_lot_id and l.farm_id = d.farm_id
                  left join com_weighbridge_tickets t on t.id = d.weighbridge_ticket_id and t.farm_id = d.farm_id
                 where d.farm_id = ?
                 order by d.dispatched_on desc, d.created_at desc
                 limit 500
                """, rows::mapDispatch, farmId);
    }

    @Transactional
    public LotDispatchDto createDispatch(UUID farmId, UUID orgId, LotDispatchCreateRequest req, UUID actor) {
        String orderStatus = jdbc.query("select status from com_orders where farm_id = ? and id = ?",
                rs -> rs.next() ? rs.getString(1) : null, farmId, req.orderId());
        if (orderStatus == null) throw new IllegalArgumentException("order not found");
        if ("cancelled".equals(orderStatus)) {
            throw new ConflictException("cannot dispatch against a cancelled order");
        }
        String lotStatus = jdbc.query("select status from trace_lots where farm_id = ? and id = ? for update",
                rs -> rs.next() ? rs.getString(1) : null, farmId, req.traceLotId());
        if (lotStatus == null) throw new IllegalArgumentException("trace lot not found");
        if (!"active".equals(lotStatus)) {
            throw new ConflictException("LOT_HELD", "cannot dispatch lot in status: " + lotStatus);
        }
        Boolean invHeld = jdbc.queryForObject("""
                select exists (
                    select 1
                    from inv_lot_trace_links lnk
                    where lnk.farm_id = ?
                      and lnk.trace_lot_id = ?
                      and (
                          select h.action
                          from inv_lot_hold_events h
                          where h.farm_id = lnk.farm_id and h.lot_id = lnk.inv_lot_id
                          order by h.created_at desc, h.id desc
                          limit 1
                      ) = 'hold'
                )
                """, Boolean.class, farmId, req.traceLotId());
        if (Boolean.TRUE.equals(invHeld)) {
            throw new ConflictException("LOT_HELD",
                    "cannot dispatch trace lot linked to an inventory lot currently on hold");
        }
        if (req.weighbridgeTicketId() != null) {
            rows.requireExists(farmId, "com_weighbridge_tickets", req.weighbridgeTicketId(), "weighbridge ticket not found");
        }

        UUID id = UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into com_lot_dispatches (
                        id, organization_id, farm_id, dispatch_code, order_id, trace_lot_id,
                        weighbridge_ticket_id, quantity, uom_code, weight_kg, dispatched_on, notes, created_by
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, orgId, farmId, req.dispatchCode().trim(), req.orderId(), req.traceLotId(),
                    req.weighbridgeTicketId(), req.quantity(), req.uomCode().trim(), req.weightKg(),
                    Date.valueOf(req.dispatchedOn()), blankToNull(req.notes()), actor);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("dispatch code already exists or unit invalid");
        }

        jdbc.update("update trace_lots set status = 'dispatched' where farm_id = ? and id = ?",
                farmId, req.traceLotId());
        events.publish(farmId, DomainEventPublisher.COMMERCE_LOT_DISPATCHED, "com_lot_dispatches", id,
                Map.of("dispatchId", id.toString(), "orderId", req.orderId().toString(),
                        "traceLotId", req.traceLotId().toString()));
        return getDispatch(farmId, id);
    }

    private OrderDto getOrder(UUID farmId, UUID id, boolean includePrices) {
        OrderDto header = jdbc.queryForObject("""
                select o.id, o.farm_id, o.order_code, o.direction, o.counterparty_id, cp.name as counterparty_name,
                       o.contract_id, o.quote_id, o.order_date, o.expected_date, o.status, o.notes, o.created_at
                  from com_orders o
                  join com_counterparties cp on cp.id = o.counterparty_id and cp.farm_id = o.farm_id
                 where o.farm_id = ? and o.id = ?
                """, (rs, i) -> new OrderDto(
                rs.getObject("id", UUID.class), rs.getObject("farm_id", UUID.class),
                rs.getString("order_code"), rs.getString("direction"),
                rs.getObject("counterparty_id", UUID.class), rs.getString("counterparty_name"),
                rs.getObject("contract_id", UUID.class), rs.getObject("quote_id", UUID.class),
                rs.getDate("order_date").toLocalDate(), toLocalDate(rs.getDate("expected_date")),
                rs.getString("status"), rs.getString("notes"), List.of(),
                toInstant(rs.getTimestamp("created_at"))), farmId, id);
        List<OrderLineDto> lines = jdbc.query("""
                select id, line_no, product_code, grade, quantity, uom_code, unit_price_idr, line_total_idr
                  from com_order_lines
                 where farm_id = ? and order_id = ?
                 order by line_no
                """, (rs, i) -> new OrderLineDto(
                rs.getObject("id", UUID.class), rs.getInt("line_no"), rs.getString("product_code"),
                rs.getString("grade"), rs.getBigDecimal("quantity"), rs.getString("uom_code"),
                includePrices ? rs.getBigDecimal("unit_price_idr") : null,
                includePrices ? rs.getBigDecimal("line_total_idr") : null), farmId, id);
        return new OrderDto(header.id(), header.farmId(), header.orderCode(), header.direction(),
                header.counterpartyId(), header.counterpartyName(), header.contractId(), header.quoteId(),
                header.orderDate(), header.expectedDate(), header.status(), header.notes(), lines, header.createdAt());
    }

    private WeighbridgeTicketDto getWeighbridgeTicket(UUID farmId, UUID id) {
        return jdbc.queryForObject("""
                select t.id, t.farm_id, t.ticket_no, t.order_id, o.order_code, t.truck_load_id, t.mill_ticket_id,
                       t.vehicle_plate, t.driver_name, t.gross_kg, t.tare_kg, t.net_kg, t.deduction_kg,
                       t.weighed_at, t.corrects_id, t.voided, t.notes, t.created_at
                  from com_weighbridge_tickets t
                  left join com_orders o on o.id = t.order_id and o.farm_id = t.farm_id
                 where t.farm_id = ? and t.id = ?
                """, rows::mapWeighbridgeTicket, farmId, id);
    }

    private LotDispatchDto getDispatch(UUID farmId, UUID id) {
        return jdbc.queryForObject("""
                select d.id, d.farm_id, d.dispatch_code, d.order_id, o.order_code,
                       d.trace_lot_id, l.lot_code, d.weighbridge_ticket_id, t.ticket_no,
                       d.quantity, d.uom_code, d.weight_kg, d.dispatched_on, d.notes, d.created_at
                  from com_lot_dispatches d
                  join com_orders o on o.id = d.order_id and o.farm_id = d.farm_id
                  join trace_lots l on l.id = d.trace_lot_id and l.farm_id = d.farm_id
                  left join com_weighbridge_tickets t on t.id = d.weighbridge_ticket_id and t.farm_id = d.farm_id
                 where d.farm_id = ? and d.id = ?
                """, rows::mapDispatch, farmId, id);
    }
}
