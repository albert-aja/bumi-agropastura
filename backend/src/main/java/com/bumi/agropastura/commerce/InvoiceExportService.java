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
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import static com.bumi.agropastura.commerce.CommerceMath.*;
import static com.bumi.agropastura.commerce.CommerceRows.*;

/** Invoices and repeat-safe CSV export. */
@Service
@RequiredArgsConstructor
class InvoiceExportService {

    private final JdbcTemplate jdbc;
    private final DomainEventPublisher events;
    private final CommerceRows rows;
    private final LaborExportService labor;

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
                """, rows::mapInvoice, farmId);
    }

    @Transactional
    public InvoiceDto createInvoice(UUID farmId, UUID orgId, InvoiceCreateRequest req, UUID actor) {
        rows.requireCounterparty(farmId, req.counterpartyId());
        if (req.orderId() != null) rows.requireOrder(farmId, req.orderId());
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

    private static final String BATCH_COLUMNS =
            "select id, farm_id, batch_code, target_system, from_date, to_date, invoice_count, total_amount_idr,"
                    + " exported_at, labor_from, labor_to, labor_worker_count, labor_unpriced_count, labor_priced_idr,"
                    + " labor_total_idr, approved_by, approved_at from com_export_batches";

    private ExportBatchDto mapBatch(ResultSet rs, List<ExportBatchItemDto> items, List<LaborItemDto> laborItems)
            throws SQLException {
        return new ExportBatchDto(
                rs.getObject("id", UUID.class), rs.getObject("farm_id", UUID.class),
                rs.getString("batch_code"), rs.getString("target_system"),
                toLocalDate(rs.getDate("from_date")), toLocalDate(rs.getDate("to_date")),
                rs.getInt("invoice_count"), rs.getBigDecimal("total_amount_idr"),
                toInstant(rs.getTimestamp("exported_at")), items,
                toLocalDate(rs.getDate("labor_from")), toLocalDate(rs.getDate("labor_to")),
                rs.getInt("labor_worker_count"), rs.getInt("labor_unpriced_count"),
                rs.getBigDecimal("labor_priced_idr"), rs.getBigDecimal("labor_total_idr"),
                rs.getObject("approved_by", UUID.class), toInstant(rs.getTimestamp("approved_at")), laborItems);
    }

    public List<ExportBatchDto> listExportBatches(UUID farmId) {
        Map<UUID, List<LaborItemDto>> laborItems = labor.items(farmId, null);
        List<ExportBatchDto> batches = jdbc.query(BATCH_COLUMNS + " where farm_id = ? order by exported_at desc limit 500",
                (rs, i) -> mapBatch(rs, List.of(),
                        laborItems.getOrDefault(rs.getObject("id", UUID.class), List.of())), farmId);
        if (batches.isEmpty()) return batches;
        Map<UUID, List<ExportBatchItemDto>> items = new HashMap<>();
        jdbc.query("""
                select id, batch_id, invoice_id, invoice_no, direction, counterparty_code, counterparty_name,
                       issued_on, due_on, subtotal_idr, tax_idr, total_idr, currency
                  from com_export_batch_items
                 where farm_id = ?
                 order by issued_on, invoice_no
                """, rs -> {
            ExportBatchItemDto item = rows.mapExportItem(rs);
            items.computeIfAbsent(item.batchId(), k -> new ArrayList<>()).add(item);
        }, farmId);
        return batches.stream().map(b -> new ExportBatchDto(
                b.id(), b.farmId(), b.batchCode(), b.targetSystem(), b.fromDate(), b.toDate(),
                b.invoiceCount(), b.totalAmountIdr(), b.exportedAt(), items.getOrDefault(b.id(), List.of()),
                b.laborFrom(), b.laborTo(), b.laborWorkerCount(), b.laborUnpricedCount(), b.laborPricedIdr(),
                b.laborTotalIdr(), b.approvedBy(), b.approvedAt(), b.laborItems())).toList();
    }

    public List<ExportBatchItemDto> listExportBatchRows(UUID farmId, UUID batchId) {
        rows.requireExists(farmId, "com_export_batches", batchId, "export batch not found");
        return jdbc.query("""
                select id, batch_id, invoice_id, invoice_no, direction, counterparty_code, counterparty_name,
                       issued_on, due_on, subtotal_idr, tax_idr, total_idr, currency
                  from com_export_batch_items
                 where farm_id = ? and batch_id = ?
                 order by issued_on, invoice_no
                """, (rs, i) -> rows.mapExportItem(rs), farmId, batchId);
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

        boolean includeInvoices = !Boolean.FALSE.equals(req.includeInvoices());
        if (!includeInvoices && !req.wantsLabor()) {
            throw new IllegalArgumentException("choose invoices, labor or both");
        }
        if (req.wantsLabor()) requireLaborPeriod(farmId, req);

        List<UUID> candidateIds;
        if (!includeInvoices) {
            candidateIds = List.of();
        } else if (req.invoiceIds() != null && !req.invoiceIds().isEmpty()) {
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
        // A batch may hold crew pay only; an invoice-only request still needs at least one invoice.
        List<UUID> selectedIds = candidateIds.isEmpty() && req.wantsLabor()
                ? List.of() : selectExportableInvoiceIds(candidateIds, alreadyExported);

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

        BigDecimal totalAmount = rows.isEmpty() ? null : rows.stream().map(InvoiceSnapshot::total)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        LaborExportService.Plan plan = req.wantsLabor()
                ? labor.plan(farmId, req.laborFrom(), req.laborTo()) : null;
        // a correction of exported pay has no price, but the manager has to see it
        boolean correction = plan != null && plan.lines().stream()
                .anyMatch(l -> l.missingReasons().contains("CORRECTED_AFTER_EXPORT"));
        if (rows.isEmpty() && !correction && (plan == null || plan.pricedIdr() == null)) {
            throw new ConflictException("NOTHING_TO_EXPORT", "there is no new invoice and no priced work to export");
        }
        UUID batchId = UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into com_export_batches (
                        id, organization_id, farm_id, batch_code, target_system, from_date, to_date,
                        invoice_count, total_amount_idr, idempotency_key, exported_by,
                        labor_from, labor_to, labor_worker_count, labor_unpriced_count, labor_priced_idr,
                        labor_total_idr, approved_by, approved_at
                    ) values (?, ?, ?, ?, 'plain_csv', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                              case when ? then now() end)
                    """, batchId, orgId, farmId, req.batchCode().trim(),
                    req.fromDate() == null ? null : Date.valueOf(req.fromDate()),
                    req.toDate() == null ? null : Date.valueOf(req.toDate()),
                    rows.size(), totalAmount, idem, actor,
                    plan == null ? null : Date.valueOf(plan.from()), plan == null ? null : Date.valueOf(plan.to()),
                    plan == null ? 0 : plan.workerCount(), plan == null ? 0 : plan.unpricedCount(),
                    plan == null ? null : plan.pricedIdr(), plan == null ? null : plan.totalIdr(),
                    plan == null ? null : actor, plan != null);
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
        if (plan != null) labor.write(farmId, orgId, batchId, plan, actor);

        events.publish(farmId, DomainEventPublisher.COMMERCE_EXPORT_BATCH_CREATED, "com_export_batches", batchId,
                Map.of("batchId", batchId.toString(), "invoiceCount", rows.size(),
                        "totalAmountIdr", totalAmount == null ? "" : totalAmount.toPlainString()));
        return getExportBatch(farmId, batchId);
    }

    /** A manager signs off a closed period of at most a year. */
    private void requireLaborPeriod(UUID farmId, ExportBatchCreateRequest req) {
        if (req.laborFrom() == null || req.laborTo() == null) {
            throw new IllegalArgumentException("laborFrom and laborTo are both required");
        }
        if (!Boolean.TRUE.equals(req.laborApproved())) {
            throw new IllegalArgumentException("approve the labor before exporting it");
        }
        String zone = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        if (req.laborTo().isBefore(req.laborFrom()) || req.laborTo().isAfter(LocalDate.now(ZoneId.of(zone)))
                || req.laborFrom().plusDays(365).isBefore(req.laborTo())) {
            throw new IllegalArgumentException("the labor period must be at most 366 days and not in the future");
        }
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
                """, rows::mapInvoice, farmId, id);
    }

    private ExportBatchDto getExportBatch(UUID farmId, UUID batchId) {
        List<ExportBatchItemDto> items = listExportBatchRows(farmId, batchId);
        List<LaborItemDto> laborItems = labor.items(farmId, batchId).getOrDefault(batchId, List.of());
        return jdbc.queryForObject(BATCH_COLUMNS + " where farm_id = ? and id = ?",
                (rs, i) -> mapBatch(rs, items, laborItems), farmId, batchId);
    }
}
