package com.bumi.agropastura.commerce;

import com.bumi.agropastura.commerce.CommerceDtos.*;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/**
 * H5 Selling operations (Slices 14-16), gated by {@code commerce_b2b} (OFF by default) and scope {@code commerce}.
 * Commercial records and repeat-safe plain CSV export only — NO payment processing, NO banking, NO general ledger.
 * Missing prices stay {@code null} (never coerced to 0).
 */
@Service
@RequiredArgsConstructor
public class CommerceService {

    private final JdbcTemplate jdbc;
    private final DomainEventPublisher events;

    record WeighbridgeCalc(BigDecimal netKg, BigDecimal payableKg) {}

    // --------------------------------------------------------- Pure math validators (offline-tested)

    static WeighbridgeCalc computeWeighbridgeNet(BigDecimal grossKg, BigDecimal tareKg, BigDecimal deductionKg) {
        if (grossKg == null || grossKg.signum() <= 0) {
            throw new IllegalArgumentException("grossKg must be > 0");
        }
        if (tareKg == null || tareKg.signum() < 0) {
            throw new IllegalArgumentException("tareKg must be >= 0");
        }
        if (tareKg.compareTo(grossKg) >= 0) {
            throw new IllegalArgumentException("tareKg must be < grossKg");
        }
        BigDecimal net = grossKg.subtract(tareKg).setScale(3, RoundingMode.HALF_UP);
        BigDecimal ded = deductionKg == null ? BigDecimal.ZERO : deductionKg.setScale(3, RoundingMode.HALF_UP);
        if (ded.signum() < 0) {
            throw new IllegalArgumentException("deductionKg must be >= 0");
        }
        if (ded.compareTo(net) > 0) {
            throw new IllegalArgumentException("deductionKg cannot exceed netKg");
        }
        return new WeighbridgeCalc(net, net.subtract(ded).setScale(3, RoundingMode.HALF_UP));
    }

    static BigDecimal computeOrderLineTotal(BigDecimal quantity, BigDecimal unitPriceIdr) {
        if (quantity == null || quantity.signum() <= 0) {
            throw new IllegalArgumentException("quantity must be > 0");
        }
        if (unitPriceIdr == null) {
            return null;
        }
        if (unitPriceIdr.signum() < 0) {
            throw new IllegalArgumentException("unitPriceIdr must be >= 0");
        }
        return quantity.multiply(unitPriceIdr).setScale(2, RoundingMode.HALF_UP);
    }

    static BigDecimal computeInvoiceTotals(BigDecimal subtotalIdr, BigDecimal taxIdr) {
        if (subtotalIdr == null || subtotalIdr.signum() < 0) {
            throw new IllegalArgumentException("subtotalIdr must be >= 0");
        }
        BigDecimal sub = subtotalIdr.setScale(2, RoundingMode.HALF_UP);
        BigDecimal tax = taxIdr == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : taxIdr.setScale(2, RoundingMode.HALF_UP);
        if (tax.signum() < 0) {
            throw new IllegalArgumentException("taxIdr must be >= 0");
        }
        return sub.add(tax).setScale(2, RoundingMode.HALF_UP);
    }

    static List<UUID> selectExportableInvoiceIds(List<UUID> candidateIds, Set<UUID> alreadyExportedIds) {
        if (candidateIds == null || candidateIds.isEmpty()) {
            throw new ConflictException("no unexported issued invoices match");
        }
        LinkedHashSet<UUID> selected = new LinkedHashSet<>();
        for (UUID id : candidateIds) {
            if (id != null && (alreadyExportedIds == null || !alreadyExportedIds.contains(id))) {
                selected.add(id);
            }
        }
        if (selected.isEmpty()) {
            throw new ConflictException("selected invoices have already been exported");
        }
        return List.copyOf(selected);
    }

    // --------------------------------------------------------- Summary

    public CommerceSummaryDto summary(UUID farmId, boolean includePrices) {
        int counterparties = count(farmId, "select count(*) from com_counterparties where farm_id = ? and active");
        int activeContracts = count(farmId, "select count(*) from com_contracts where farm_id = ? and status = 'active'");
        int pendingOrders = count(farmId, "select count(*) from com_orders where farm_id = ? and status in ('draft', 'confirmed', 'partial')");
        int tickets = count(farmId, "select count(*) from current_com_weighbridge_tickets where farm_id = ?");
        int dispatches = count(farmId, "select count(*) from com_lot_dispatches where farm_id = ?");
        int issuedInvoices = count(farmId, "select count(*) from com_invoices where farm_id = ? and status in ('issued', 'exported')");
        int unexported = count(farmId, """
                select count(*) from com_invoices i
                 where i.farm_id = ? and i.status = 'issued'
                   and not exists (select 1 from com_export_batch_items b where b.farm_id = i.farm_id and b.invoice_id = i.id)
                """);
        BigDecimal invoicedTotal = null;
        BigDecimal exportedTotal = null;
        if (includePrices) {
            invoicedTotal = jdbc.queryForObject(
                    "select coalesce(sum(total_idr), 0) from com_invoices where farm_id = ? and status in ('issued', 'exported')",
                    BigDecimal.class, farmId);
            exportedTotal = jdbc.queryForObject(
                    "select coalesce(sum(total_amount_idr), 0) from com_export_batches where farm_id = ?",
                    BigDecimal.class, farmId);
        }
        return new CommerceSummaryDto(
                counterparties, activeContracts, pendingOrders, tickets, dispatches,
                issuedInvoices, unexported, invoicedTotal, exportedTotal, !includePrices);
    }

    // --------------------------------------------------------- Slice 14: Counterparties, Contracts, Quotes

    public List<CounterpartyDto> listCounterparties(UUID farmId) {
        return jdbc.query("""
                select id, farm_id, code, name, party_kind, tax_id, contact_name, phone, email,
                       address, payment_terms_days, active, notes, created_at
                  from com_counterparties
                 where farm_id = ?
                 order by active desc, code
                 limit 500
                """, this::mapCounterparty, farmId);
    }

    @Transactional
    public CounterpartyDto createCounterparty(UUID farmId, UUID orgId, CounterpartyCreateRequest req, UUID actor) {
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into com_counterparties (
                        id, organization_id, farm_id, code, name, party_kind, tax_id, contact_name,
                        phone, email, address, payment_terms_days, notes, created_by
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, orgId, farmId, req.code().trim(), req.name().trim(), req.partyKind(),
                    blankToNull(req.taxId()), blankToNull(req.contactName()), blankToNull(req.phone()),
                    blankToNull(req.email()), blankToNull(req.address()), req.paymentTermsDays(),
                    blankToNull(req.notes()), actor);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("counterparty code already exists");
        }
        return getCounterparty(farmId, id);
    }

    @Transactional
    public CounterpartyDto updateCounterparty(UUID farmId, UUID counterpartyId, CounterpartyUpdateRequest req) {
        CounterpartyDto current = getCounterparty(farmId, counterpartyId);
        jdbc.update("""
                update com_counterparties
                   set name = ?, party_kind = ?, tax_id = ?, contact_name = ?, phone = ?,
                       email = ?, address = ?, payment_terms_days = ?, active = ?, notes = ?
                 where farm_id = ? and id = ?
                """,
                req.name() == null ? current.name() : req.name().trim(),
                req.partyKind() == null ? current.partyKind() : req.partyKind(),
                req.taxId() == null ? current.taxId() : blankToNull(req.taxId()),
                req.contactName() == null ? current.contactName() : blankToNull(req.contactName()),
                req.phone() == null ? current.phone() : blankToNull(req.phone()),
                req.email() == null ? current.email() : blankToNull(req.email()),
                req.address() == null ? current.address() : blankToNull(req.address()),
                req.paymentTermsDays() == null ? current.paymentTermsDays() : req.paymentTermsDays(),
                req.active() == null ? current.active() : req.active(),
                req.notes() == null ? current.notes() : blankToNull(req.notes()),
                farmId, counterpartyId);
        return getCounterparty(farmId, counterpartyId);
    }

    public List<ContractDto> listContracts(UUID farmId) {
        return jdbc.query("""
                select c.id, c.farm_id, c.contract_code, c.direction, c.counterparty_id, cp.name as counterparty_name,
                       c.product_code, c.uom_code, c.unit_price_idr, c.min_qty, c.max_qty,
                       c.valid_from, c.valid_to, c.status, c.notes, c.created_at
                  from com_contracts c
                  join com_counterparties cp on cp.id = c.counterparty_id and cp.farm_id = c.farm_id
                 where c.farm_id = ?
                 order by c.valid_from desc, c.contract_code
                 limit 500
                """, this::mapContract, farmId);
    }

    @Transactional
    public ContractDto createContract(UUID farmId, UUID orgId, ContractCreateRequest req, UUID actor) {
        requireCounterparty(farmId, req.counterpartyId());
        if (req.validTo() != null && req.validTo().isBefore(req.validFrom())) {
            throw new IllegalArgumentException("validTo must be >= validFrom");
        }
        if (req.minQty() != null && req.maxQty() != null && req.maxQty().compareTo(req.minQty()) < 0) {
            throw new IllegalArgumentException("maxQty must be >= minQty");
        }
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into com_contracts (
                        id, organization_id, farm_id, contract_code, direction, counterparty_id,
                        product_code, uom_code, unit_price_idr, min_qty, max_qty, valid_from, valid_to,
                        notes, created_by
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, orgId, farmId, req.contractCode().trim(), req.direction(), req.counterpartyId(),
                    req.productCode().trim(), req.uomCode().trim(), req.unitPriceIdr(), req.minQty(), req.maxQty(),
                    Date.valueOf(req.validFrom()), req.validTo() == null ? null : Date.valueOf(req.validTo()),
                    blankToNull(req.notes()), actor);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("contract code or unit invalid");
        }
        return getContract(farmId, id);
    }

    @Transactional
    public ContractDto updateContractStatus(UUID farmId, UUID contractId, String status) {
        if (!Set.of("draft", "active", "expired", "cancelled").contains(status)) {
            throw new IllegalArgumentException("invalid contract status: " + status);
        }
        int updated = jdbc.update("update com_contracts set status = ? where farm_id = ? and id = ?",
                status, farmId, contractId);
        if (updated == 0) throw new IllegalArgumentException("contract not found");
        return getContract(farmId, contractId);
    }

    public List<QuoteDto> listQuotes(UUID farmId) {
        return jdbc.query("""
                select q.id, q.farm_id, q.quote_code, q.direction, q.counterparty_id, cp.name as counterparty_name,
                       q.contract_id, q.product_code, q.quantity, q.uom_code, q.unit_price_idr, q.total_amount_idr,
                       q.valid_until, q.status, q.notes, q.created_at
                  from com_quotes q
                  join com_counterparties cp on cp.id = q.counterparty_id and cp.farm_id = q.farm_id
                 where q.farm_id = ?
                 order by q.created_at desc
                 limit 500
                """, this::mapQuote, farmId);
    }

    @Transactional
    public QuoteDto createQuote(UUID farmId, UUID orgId, QuoteCreateRequest req, UUID actor) {
        requireCounterparty(farmId, req.counterpartyId());
        if (req.contractId() != null) requireContract(farmId, req.contractId());
        BigDecimal total = computeOrderLineTotal(req.quantity(), req.unitPriceIdr());
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into com_quotes (
                        id, organization_id, farm_id, quote_code, direction, counterparty_id, contract_id,
                        product_code, quantity, uom_code, unit_price_idr, total_amount_idr, valid_until,
                        notes, created_by
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, orgId, farmId, req.quoteCode().trim(), req.direction(), req.counterpartyId(),
                    req.contractId(), req.productCode().trim(), req.quantity(), req.uomCode().trim(),
                    req.unitPriceIdr(), total, req.validUntil() == null ? null : Date.valueOf(req.validUntil()),
                    blankToNull(req.notes()), actor);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("quote code or unit invalid");
        }
        QuoteDto base = getQuote(farmId, id);
        if (!"sale".equals(req.direction()) || req.unitPriceIdr() == null) {
            return base;
        }
        return attachBreakevenWarning(base, orgId);
    }

    private QuoteDto attachBreakevenWarning(QuoteDto q, UUID orgId) {
        Boolean agEnabled = jdbc.query(
                "select enabled from org_module_configs where organization_id = ? and module_key = 'ag_business'",
                (rs, i) -> rs.getBoolean(1), orgId).stream().findFirst().orElse(false);
        if (!Boolean.TRUE.equals(agEnabled)) {
            return q;
        }
        // Match latest accepted costing.batch run for the lot code (or latest accepted farm costing run).
        List<String> outputs = jdbc.queryForList("""
                select cr.outputs::text
                  from calculation_results cr
                  left join trace_lots tl
                    on cr.subject_type = 'lot' and cr.subject_id = tl.id and tl.farm_id = cr.farm_id
                 where cr.farm_id = ?
                   and cr.module_key = 'costing.batch'
                   and cr.is_latest_accepted = true
                   and tl.lot_code = ?
                 order by cr.period_end desc, cr.created_at desc
                 limit 1
                """, String.class, q.farmId(), q.productCode());
        if (outputs.isEmpty()) {
            return q;
        }
        BigDecimal breakeven = extractBreakevenPrice(outputs.get(0));
        if (breakeven != null && q.unitPriceIdr() != null && q.unitPriceIdr().compareTo(breakeven) < 0) {
            return new QuoteDto(
                    q.id(), q.farmId(), q.quoteCode(), q.direction(), q.counterpartyId(),
                    q.counterpartyName(), q.contractId(), q.productCode(), q.quantity(), q.uomCode(),
                    q.unitPriceIdr(), q.totalAmountIdr(), q.validUntil(), q.status(), q.notes(),
                    q.createdAt(), "QUOTE_BELOW_BREAKEVEN", breakeven);
        }
        return q;
    }

    private static BigDecimal extractBreakevenPrice(String jsonText) {
        if (jsonText == null || jsonText.isBlank()) return null;
        try {
            com.fasterxml.jackson.databind.JsonNode node = new com.fasterxml.jackson.databind.ObjectMapper().readTree(jsonText);
            com.fasterxml.jackson.databind.JsonNode val = node.hasNonNull("breakevenPricePerKg")
                    ? node.get("breakevenPricePerKg")
                    : node.get("breakeven_price_per_kg");
            if (val != null && val.isNumber()) {
                return val.decimalValue();
            }
        } catch (Exception ignored) {
            // unreadable JSON -> omit advisory warning
        }
        return null;
    }

    @Transactional
    public QuoteDto updateQuoteStatus(UUID farmId, UUID quoteId, String status) {
        if (!Set.of("draft", "sent", "accepted", "rejected", "expired").contains(status)) {
            throw new IllegalArgumentException("invalid quote status: " + status);
        }
        int updated = jdbc.update("update com_quotes set status = ? where farm_id = ? and id = ?",
                status, farmId, quoteId);
        if (updated == 0) throw new IllegalArgumentException("quote not found");
        return getQuote(farmId, quoteId);
    }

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
        requireCounterparty(farmId, req.counterpartyId());
        if (req.contractId() != null) requireContract(farmId, req.contractId());
        if (req.quoteId() != null) requireQuote(farmId, req.quoteId());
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
                """, this::mapWeighbridgeTicket, farmId);
    }

    @Transactional
    public WeighbridgeTicketDto createWeighbridgeTicket(UUID farmId, UUID orgId, WeighbridgeTicketCreateRequest req, UUID actor) {
        if (req.orderId() != null) requireOrder(farmId, req.orderId());
        if (req.truckLoadId() != null) requireExists(farmId, "truck_loads", req.truckLoadId(), "truck load not found");
        if (req.millTicketId() != null) requireExists(farmId, "mill_tickets", req.millTicketId(), "mill ticket not found");
        if (req.correctsId() != null) requireExists(farmId, "com_weighbridge_tickets", req.correctsId(), "original ticket not found");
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
                """, this::mapDispatch, farmId);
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
            requireExists(farmId, "com_weighbridge_tickets", req.weighbridgeTicketId(), "weighbridge ticket not found");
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

    // --------------------------------------------------------- Slice 16: Invoices & Repeat-Safe CSV Export

    public List<InvoiceDto> listInvoices(UUID farmId) {
        return jdbc.query("""
                select i.id, i.farm_id, i.invoice_no, i.direction, i.counterparty_id, cp.name as counterparty_name,
                       i.order_id, o.order_code, i.issued_on, i.due_on, i.subtotal_idr, i.tax_idr, i.total_idr,
                       i.currency, i.status, i.notes, i.created_at,
                       exists (select 1 from com_export_batch_items b where b.farm_id = i.farm_id and b.invoice_id = i.id) as exported
                  from com_invoices i
                  join com_counterparties cp on cp.id = i.counterparty_id and cp.farm_id = i.farm_id
                  left join com_orders o on o.id = i.order_id and o.farm_id = i.farm_id
                 where i.farm_id = ?
                 order by i.issued_on desc, i.created_at desc
                 limit 500
                """, this::mapInvoice, farmId);
    }

    @Transactional
    public InvoiceDto createInvoice(UUID farmId, UUID orgId, InvoiceCreateRequest req, UUID actor) {
        requireCounterparty(farmId, req.counterpartyId());
        if (req.orderId() != null) requireOrder(farmId, req.orderId());
        if (req.dueOn() != null && req.dueOn().isBefore(req.issuedOn())) {
            throw new IllegalArgumentException("dueOn must be >= issuedOn");
        }
        BigDecimal subtotal = req.subtotalIdr();
        if (subtotal == null) {
            if (req.orderId() == null) {
                throw new IllegalArgumentException("subtotalIdr is required when orderId is omitted");
            }
            List<BigDecimal> lineTotals = jdbc.query(
                    "select line_total_idr from com_order_lines where farm_id = ? and order_id = ?",
                    (rs, i) -> rs.getBigDecimal(1), farmId, req.orderId());
            if (lineTotals.isEmpty() || lineTotals.stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException("cannot derive invoice subtotal: order has unpriced lines");
            }
            subtotal = lineTotals.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        }
        BigDecimal tax = req.taxIdr() == null ? BigDecimal.ZERO : req.taxIdr();
        BigDecimal total = computeInvoiceTotals(subtotal, tax);

        UUID id = UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into com_invoices (
                        id, organization_id, farm_id, invoice_no, direction, counterparty_id, order_id,
                        issued_on, due_on, subtotal_idr, tax_idr, total_idr, currency, status, notes, created_by
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'IDR', 'draft', ?, ?)
                    """, id, orgId, farmId, req.invoiceNo().trim(), req.direction(), req.counterpartyId(),
                    req.orderId(), Date.valueOf(req.issuedOn()), req.dueOn() == null ? null : Date.valueOf(req.dueOn()),
                    subtotal.setScale(2, RoundingMode.HALF_UP), tax.setScale(2, RoundingMode.HALF_UP),
                    total, blankToNull(req.notes()), actor);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("invoice number already exists");
        }
        return getInvoice(farmId, id);
    }

    @Transactional
    public InvoiceDto updateInvoiceStatus(UUID farmId, UUID invoiceId, String status) {
        if (!Set.of("issued", "voided").contains(status)) {
            throw new IllegalArgumentException("status must be 'issued' or 'voided'");
        }
        String prev = jdbc.query("select status from com_invoices where farm_id = ? and id = ?",
                rs -> rs.next() ? rs.getString(1) : null, farmId, invoiceId);
        if (prev == null) throw new IllegalArgumentException("invoice not found");
        boolean allowed = ("draft".equals(prev) && ("issued".equals(status) || "voided".equals(status)))
                || ("issued".equals(prev) && "voided".equals(status))
                || ("exported".equals(prev) && "voided".equals(status));
        if (!allowed) {
            throw new ConflictException("invalid invoice status transition: " + prev + " -> " + status);
        }
        jdbc.update("update com_invoices set status = ? where farm_id = ? and id = ?", status, farmId, invoiceId);
        return getInvoice(farmId, invoiceId);
    }

    public List<ExportBatchDto> listExportBatches(UUID farmId) {
        List<ExportBatchDto> batches = jdbc.query("""
                select id, farm_id, batch_code, target_system, from_date, to_date,
                       invoice_count, total_amount_idr, exported_at
                  from com_export_batches
                 where farm_id = ?
                 order by exported_at desc
                 limit 500
                """, (rs, i) -> new ExportBatchDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getString("batch_code"),
                rs.getString("target_system"),
                toLocalDate(rs.getDate("from_date")),
                toLocalDate(rs.getDate("to_date")),
                rs.getInt("invoice_count"),
                rs.getBigDecimal("total_amount_idr"),
                toInstant(rs.getTimestamp("exported_at")),
                List.of()), farmId);
        if (batches.isEmpty()) return batches;
        Map<UUID, List<ExportBatchItemDto>> items = new HashMap<>();
        jdbc.query("""
                select id, batch_id, invoice_id, invoice_no, direction, counterparty_code, counterparty_name,
                       issued_on, due_on, subtotal_idr, tax_idr, total_idr, currency
                  from com_export_batch_items
                 where farm_id = ?
                 order by issued_on, invoice_no
                """, rs -> {
            ExportBatchItemDto item = mapExportItem(rs);
            items.computeIfAbsent(item.batchId(), k -> new ArrayList<>()).add(item);
        }, farmId);
        return batches.stream().map(b -> new ExportBatchDto(
                b.id(), b.farmId(), b.batchCode(), b.targetSystem(), b.fromDate(), b.toDate(),
                b.invoiceCount(), b.totalAmountIdr(), b.exportedAt(),
                items.getOrDefault(b.id(), List.of()))).toList();
    }

    public List<ExportBatchItemDto> listExportBatchRows(UUID farmId, UUID batchId) {
        requireExists(farmId, "com_export_batches", batchId, "export batch not found");
        return jdbc.query("""
                select id, batch_id, invoice_id, invoice_no, direction, counterparty_code, counterparty_name,
                       issued_on, due_on, subtotal_idr, tax_idr, total_idr, currency
                  from com_export_batch_items
                 where farm_id = ? and batch_id = ?
                 order by issued_on, invoice_no
                """, (rs, i) -> mapExportItem(rs), farmId, batchId);
    }

    @Transactional
    public ExportBatchDto createExportBatch(UUID farmId, UUID orgId, ExportBatchCreateRequest req,
                                            String idempotencyKey, UUID actor) {
        String idem = blankToNull(idempotencyKey);
        if (idem != null) {
            UUID existingId = jdbc.query(
                    "select id from com_export_batches where farm_id = ? and idempotency_key = ?",
                    rs -> rs.next() ? rs.getObject(1, UUID.class) : null, farmId, idem);
            if (existingId != null) {
                return getExportBatch(farmId, existingId);
            }
        }
        if (req.fromDate() != null && req.toDate() != null && req.toDate().isBefore(req.fromDate())) {
            throw new IllegalArgumentException("toDate must be >= fromDate");
        }

        List<UUID> candidateIds;
        if (req.invoiceIds() != null && !req.invoiceIds().isEmpty()) {
            candidateIds = req.invoiceIds().stream().filter(Objects::nonNull).distinct().toList();
        } else {
            StringBuilder sql = new StringBuilder("""
                    select i.id from com_invoices i
                     where i.farm_id = ? and i.status = 'issued'
                       and not exists (select 1 from com_export_batch_items b where b.farm_id = i.farm_id and b.invoice_id = i.id)
                    """);
            List<Object> params = new ArrayList<>();
            params.add(farmId);
            if (req.fromDate() != null) {
                sql.append(" and i.issued_on >= ?");
                params.add(Date.valueOf(req.fromDate()));
            }
            if (req.toDate() != null) {
                sql.append(" and i.issued_on <= ?");
                params.add(Date.valueOf(req.toDate()));
            }
            sql.append(" order by i.issued_on, i.invoice_no");
            candidateIds = jdbc.query(sql.toString(), (rs, i) -> rs.getObject(1, UUID.class), params.toArray());
        }

        Set<UUID> alreadyExported = new HashSet<>(jdbc.query(
                "select invoice_id from com_export_batch_items where farm_id = ?",
                (rs, i) -> rs.getObject(1, UUID.class), farmId));
        List<UUID> selectedIds = selectExportableInvoiceIds(candidateIds, alreadyExported);

        record InvoiceSnapshot(UUID id, String invoiceNo, String direction, String cpCode, String cpName,
                               LocalDate issuedOn, LocalDate dueOn, BigDecimal subtotal, BigDecimal tax,
                               BigDecimal total, String currency, String status) {}
        List<InvoiceSnapshot> rows = new ArrayList<>();
        for (UUID invId : selectedIds) {
            InvoiceSnapshot snap = jdbc.query("""
                    select i.id, i.invoice_no, i.direction, cp.code as cp_code, cp.name as cp_name,
                           i.issued_on, i.due_on, i.subtotal_idr, i.tax_idr, i.total_idr, i.currency, i.status
                      from com_invoices i
                      join com_counterparties cp on cp.id = i.counterparty_id and cp.farm_id = i.farm_id
                     where i.farm_id = ? and i.id = ?
                     for update
                    """, rs -> rs.next() ? new InvoiceSnapshot(
                    rs.getObject("id", UUID.class), rs.getString("invoice_no"), rs.getString("direction"),
                    rs.getString("cp_code"), rs.getString("cp_name"), rs.getDate("issued_on").toLocalDate(),
                    toLocalDate(rs.getDate("due_on")), rs.getBigDecimal("subtotal_idr"),
                    rs.getBigDecimal("tax_idr"), rs.getBigDecimal("total_idr"),
                    rs.getString("currency"), rs.getString("status")) : null, farmId, invId);
            if (snap == null) throw new IllegalArgumentException("invoice not found: " + invId);
            if (!"issued".equals(snap.status())) {
                throw new ConflictException("only issued invoices can be exported (got " + snap.status() + ")");
            }
            rows.add(snap);
        }

        BigDecimal totalAmount = rows.stream().map(InvoiceSnapshot::total)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        UUID batchId = UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into com_export_batches (
                        id, organization_id, farm_id, batch_code, target_system, from_date, to_date,
                        invoice_count, total_amount_idr, idempotency_key, exported_by
                    ) values (?, ?, ?, ?, 'plain_csv', ?, ?, ?, ?, ?, ?)
                    """, batchId, orgId, farmId, req.batchCode().trim(),
                    req.fromDate() == null ? null : Date.valueOf(req.fromDate()),
                    req.toDate() == null ? null : Date.valueOf(req.toDate()),
                    rows.size(), totalAmount, idem, actor);
            for (InvoiceSnapshot s : rows) {
                jdbc.update("""
                        insert into com_export_batch_items (
                            id, organization_id, farm_id, batch_id, invoice_id, invoice_no, direction,
                            counterparty_code, counterparty_name, issued_on, due_on,
                            subtotal_idr, tax_idr, total_idr, currency
                        ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, UUID.randomUUID(), orgId, farmId, batchId, s.id(), s.invoiceNo(), s.direction(),
                        s.cpCode(), s.cpName(), Date.valueOf(s.issuedOn()),
                        s.dueOn() == null ? null : Date.valueOf(s.dueOn()),
                        s.subtotal(), s.tax(), s.total(), s.currency());
                jdbc.update("update com_invoices set status = 'exported' where farm_id = ? and id = ?",
                        farmId, s.id());
            }
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("export batch code exists or invoice already exported");
        }

        events.publish(farmId, DomainEventPublisher.COMMERCE_EXPORT_BATCH_CREATED, "com_export_batches", batchId,
                Map.of("batchId", batchId.toString(), "invoiceCount", rows.size(),
                        "totalAmountIdr", totalAmount.toPlainString()));
        return getExportBatch(farmId, batchId);
    }

    // --------------------------------------------------------- Internal lookups & mappers

    private int count(UUID farmId, String sql) {
        Integer c = jdbc.queryForObject(sql, Integer.class, farmId);
        return c == null ? 0 : c;
    }

    private void requireExists(UUID farmId, String table, UUID id, String msg) {
        Integer c = jdbc.queryForObject("select count(*) from " + table + " where farm_id = ? and id = ?",
                Integer.class, farmId, id);
        if (c == null || c == 0) throw new IllegalArgumentException(msg);
    }

    private void requireCounterparty(UUID farmId, UUID id) {
        requireExists(farmId, "com_counterparties", id, "counterparty not found");
    }

    private void requireContract(UUID farmId, UUID id) {
        requireExists(farmId, "com_contracts", id, "contract not found");
    }

    private void requireQuote(UUID farmId, UUID id) {
        requireExists(farmId, "com_quotes", id, "quote not found");
    }

    private void requireOrder(UUID farmId, UUID id) {
        requireExists(farmId, "com_orders", id, "order not found");
    }

    private CounterpartyDto getCounterparty(UUID farmId, UUID id) {
        return jdbc.query("""
                select id, farm_id, code, name, party_kind, tax_id, contact_name, phone, email,
                       address, payment_terms_days, active, notes, created_at
                  from com_counterparties
                 where farm_id = ? and id = ?
                """, this::mapCounterparty, farmId, id)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "counterparty not found"));
    }

    private ContractDto getContract(UUID farmId, UUID id) {
        return jdbc.queryForObject("""
                select c.id, c.farm_id, c.contract_code, c.direction, c.counterparty_id, cp.name as counterparty_name,
                       c.product_code, c.uom_code, c.unit_price_idr, c.min_qty, c.max_qty,
                       c.valid_from, c.valid_to, c.status, c.notes, c.created_at
                  from com_contracts c
                  join com_counterparties cp on cp.id = c.counterparty_id and cp.farm_id = c.farm_id
                 where c.farm_id = ? and c.id = ?
                """, this::mapContract, farmId, id);
    }

    private QuoteDto getQuote(UUID farmId, UUID id) {
        return jdbc.queryForObject("""
                select q.id, q.farm_id, q.quote_code, q.direction, q.counterparty_id, cp.name as counterparty_name,
                       q.contract_id, q.product_code, q.quantity, q.uom_code, q.unit_price_idr, q.total_amount_idr,
                       q.valid_until, q.status, q.notes, q.created_at
                  from com_quotes q
                  join com_counterparties cp on cp.id = q.counterparty_id and cp.farm_id = q.farm_id
                 where q.farm_id = ? and q.id = ?
                """, this::mapQuote, farmId, id);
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
                """, this::mapWeighbridgeTicket, farmId, id);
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
                """, this::mapDispatch, farmId, id);
    }

    private InvoiceDto getInvoice(UUID farmId, UUID id) {
        return jdbc.queryForObject("""
                select i.id, i.farm_id, i.invoice_no, i.direction, i.counterparty_id, cp.name as counterparty_name,
                       i.order_id, o.order_code, i.issued_on, i.due_on, i.subtotal_idr, i.tax_idr, i.total_idr,
                       i.currency, i.status, i.notes, i.created_at,
                       exists (select 1 from com_export_batch_items b where b.farm_id = i.farm_id and b.invoice_id = i.id) as exported
                  from com_invoices i
                  join com_counterparties cp on cp.id = i.counterparty_id and cp.farm_id = i.farm_id
                  left join com_orders o on o.id = i.order_id and o.farm_id = i.farm_id
                 where i.farm_id = ? and i.id = ?
                """, this::mapInvoice, farmId, id);
    }

    private ExportBatchDto getExportBatch(UUID farmId, UUID batchId) {
        List<ExportBatchItemDto> items = listExportBatchRows(farmId, batchId);
        return jdbc.queryForObject("""
                select id, farm_id, batch_code, target_system, from_date, to_date,
                       invoice_count, total_amount_idr, exported_at
                  from com_export_batches
                 where farm_id = ? and id = ?
                """, (rs, i) -> new ExportBatchDto(
                rs.getObject("id", UUID.class), rs.getObject("farm_id", UUID.class),
                rs.getString("batch_code"), rs.getString("target_system"),
                toLocalDate(rs.getDate("from_date")), toLocalDate(rs.getDate("to_date")),
                rs.getInt("invoice_count"), rs.getBigDecimal("total_amount_idr"),
                toInstant(rs.getTimestamp("exported_at")), items), farmId, batchId);
    }

    private CounterpartyDto mapCounterparty(ResultSet rs, int row) throws SQLException {
        return new CounterpartyDto(
                rs.getObject("id", UUID.class), rs.getObject("farm_id", UUID.class),
                rs.getString("code"), rs.getString("name"), rs.getString("party_kind"),
                rs.getString("tax_id"), rs.getString("contact_name"), rs.getString("phone"),
                rs.getString("email"), rs.getString("address"),
                (Integer) rs.getObject("payment_terms_days"), rs.getBoolean("active"),
                rs.getString("notes"), toInstant(rs.getTimestamp("created_at")));
    }

    private ContractDto mapContract(ResultSet rs, int row) throws SQLException {
        return new ContractDto(
                rs.getObject("id", UUID.class), rs.getObject("farm_id", UUID.class),
                rs.getString("contract_code"), rs.getString("direction"),
                rs.getObject("counterparty_id", UUID.class), rs.getString("counterparty_name"),
                rs.getString("product_code"), rs.getString("uom_code"),
                rs.getBigDecimal("unit_price_idr"), rs.getBigDecimal("min_qty"), rs.getBigDecimal("max_qty"),
                rs.getDate("valid_from").toLocalDate(), toLocalDate(rs.getDate("valid_to")),
                rs.getString("status"), rs.getString("notes"), toInstant(rs.getTimestamp("created_at")));
    }

    private QuoteDto mapQuote(ResultSet rs, int row) throws SQLException {
        return new QuoteDto(
                rs.getObject("id", UUID.class), rs.getObject("farm_id", UUID.class),
                rs.getString("quote_code"), rs.getString("direction"),
                rs.getObject("counterparty_id", UUID.class), rs.getString("counterparty_name"),
                rs.getObject("contract_id", UUID.class), rs.getString("product_code"),
                rs.getBigDecimal("quantity"), rs.getString("uom_code"),
                rs.getBigDecimal("unit_price_idr"), rs.getBigDecimal("total_amount_idr"),
                toLocalDate(rs.getDate("valid_until")), rs.getString("status"),
                rs.getString("notes"), toInstant(rs.getTimestamp("created_at")),
                null, null);
    }

    private WeighbridgeTicketDto mapWeighbridgeTicket(ResultSet rs, int row) throws SQLException {
        BigDecimal net = rs.getBigDecimal("net_kg");
        BigDecimal ded = rs.getBigDecimal("deduction_kg");
        BigDecimal payable = net.subtract(ded).setScale(3, RoundingMode.HALF_UP);
        return new WeighbridgeTicketDto(
                rs.getObject("id", UUID.class), rs.getObject("farm_id", UUID.class),
                rs.getString("ticket_no"), rs.getObject("order_id", UUID.class), rs.getString("order_code"),
                rs.getObject("truck_load_id", UUID.class), rs.getObject("mill_ticket_id", UUID.class),
                rs.getString("vehicle_plate"), rs.getString("driver_name"),
                rs.getBigDecimal("gross_kg"), rs.getBigDecimal("tare_kg"), net, ded, payable,
                toInstant(rs.getTimestamp("weighed_at")), rs.getObject("corrects_id", UUID.class),
                rs.getBoolean("voided"), rs.getString("notes"), toInstant(rs.getTimestamp("created_at")));
    }

    private LotDispatchDto mapDispatch(ResultSet rs, int row) throws SQLException {
        return new LotDispatchDto(
                rs.getObject("id", UUID.class), rs.getObject("farm_id", UUID.class),
                rs.getString("dispatch_code"), rs.getObject("order_id", UUID.class), rs.getString("order_code"),
                rs.getObject("trace_lot_id", UUID.class), rs.getString("lot_code"),
                rs.getObject("weighbridge_ticket_id", UUID.class), rs.getString("ticket_no"),
                rs.getBigDecimal("quantity"), rs.getString("uom_code"), rs.getBigDecimal("weight_kg"),
                rs.getDate("dispatched_on").toLocalDate(), rs.getString("notes"),
                toInstant(rs.getTimestamp("created_at")));
    }

    private InvoiceDto mapInvoice(ResultSet rs, int row) throws SQLException {
        return new InvoiceDto(
                rs.getObject("id", UUID.class), rs.getObject("farm_id", UUID.class),
                rs.getString("invoice_no"), rs.getString("direction"),
                rs.getObject("counterparty_id", UUID.class), rs.getString("counterparty_name"),
                rs.getObject("order_id", UUID.class), rs.getString("order_code"),
                rs.getDate("issued_on").toLocalDate(), toLocalDate(rs.getDate("due_on")),
                rs.getBigDecimal("subtotal_idr"), rs.getBigDecimal("tax_idr"), rs.getBigDecimal("total_idr"),
                rs.getString("currency"), rs.getString("status"), rs.getBoolean("exported"),
                rs.getString("notes"), toInstant(rs.getTimestamp("created_at")));
    }

    private ExportBatchItemDto mapExportItem(ResultSet rs) throws SQLException {
        return new ExportBatchItemDto(
                rs.getObject("id", UUID.class), rs.getObject("batch_id", UUID.class),
                rs.getObject("invoice_id", UUID.class), rs.getString("invoice_no"),
                rs.getString("direction"), rs.getString("counterparty_code"),
                rs.getString("counterparty_name"), rs.getDate("issued_on").toLocalDate(),
                toLocalDate(rs.getDate("due_on")), rs.getBigDecimal("subtotal_idr"),
                rs.getBigDecimal("tax_idr"), rs.getBigDecimal("total_idr"), rs.getString("currency"));
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    private static LocalDate toLocalDate(Date d) {
        return d == null ? null : d.toLocalDate();
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
