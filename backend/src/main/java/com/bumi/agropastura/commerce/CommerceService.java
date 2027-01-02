package com.bumi.agropastura.commerce;

import com.bumi.agropastura.commerce.CommerceDtos.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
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
    private final CounterpartyService counterpartyService;
    private final OrderDispatchService orderService;
    private final InvoiceExportService invoiceService;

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

    public List<CounterpartyDto> listCounterparties(UUID farmId) {
        return counterpartyService.listCounterparties(farmId);
    }

    public CounterpartyDto createCounterparty(UUID farmId, UUID orgId, CounterpartyCreateRequest req, UUID actor) {
        return counterpartyService.createCounterparty(farmId, orgId, req, actor);
    }

    public CounterpartyDto updateCounterparty(UUID farmId, UUID counterpartyId, CounterpartyUpdateRequest req) {
        return counterpartyService.updateCounterparty(farmId, counterpartyId, req);
    }

    public List<ContractDto> listContracts(UUID farmId) {
        return counterpartyService.listContracts(farmId);
    }

    public ContractDto createContract(UUID farmId, UUID orgId, ContractCreateRequest req, UUID actor) {
        return counterpartyService.createContract(farmId, orgId, req, actor);
    }

    public ContractDto updateContractStatus(UUID farmId, UUID contractId, String status) {
        return counterpartyService.updateContractStatus(farmId, contractId, status);
    }

    public List<QuoteDto> listQuotes(UUID farmId) {
        return counterpartyService.listQuotes(farmId);
    }

    public QuoteDto createQuote(UUID farmId, UUID orgId, QuoteCreateRequest req, UUID actor) {
        return counterpartyService.createQuote(farmId, orgId, req, actor);
    }

    public QuoteDto updateQuoteStatus(UUID farmId, UUID quoteId, String status) {
        return counterpartyService.updateQuoteStatus(farmId, quoteId, status);
    }

    public List<OrderDto> listOrders(UUID farmId, boolean includePrices, boolean saleOnly) {
        return orderService.listOrders(farmId, includePrices, saleOnly);
    }

    public OrderDto createOrder(UUID farmId, UUID orgId, OrderCreateRequest req, UUID actor) {
        return orderService.createOrder(farmId, orgId, req, actor);
    }

    public OrderDto updateOrderStatus(UUID farmId, UUID orderId, String status) {
        return orderService.updateOrderStatus(farmId, orderId, status);
    }

    public List<WeighbridgeTicketDto> listWeighbridgeTickets(UUID farmId) {
        return orderService.listWeighbridgeTickets(farmId);
    }

    public WeighbridgeTicketDto createWeighbridgeTicket(UUID farmId, UUID orgId, WeighbridgeTicketCreateRequest req, UUID actor) {
        return orderService.createWeighbridgeTicket(farmId, orgId, req, actor);
    }

    public List<LotDispatchDto> listDispatches(UUID farmId) {
        return orderService.listDispatches(farmId);
    }

    public LotDispatchDto createDispatch(UUID farmId, UUID orgId, LotDispatchCreateRequest req, UUID actor) {
        return orderService.createDispatch(farmId, orgId, req, actor);
    }

    public List<InvoiceDto> listInvoices(UUID farmId) {
        return invoiceService.listInvoices(farmId);
    }

    public InvoiceDto createInvoice(UUID farmId, UUID orgId, InvoiceCreateRequest req, UUID actor) {
        return invoiceService.createInvoice(farmId, orgId, req, actor);
    }

    public InvoiceDto updateInvoiceStatus(UUID farmId, UUID invoiceId, String status) {
        return invoiceService.updateInvoiceStatus(farmId, invoiceId, status);
    }

    public List<ExportBatchDto> listExportBatches(UUID farmId) {
        return invoiceService.listExportBatches(farmId);
    }

    public List<ExportBatchItemDto> listExportBatchRows(UUID farmId, UUID batchId) {
        return invoiceService.listExportBatchRows(farmId, batchId);
    }

    public ExportBatchDto createExportBatch(UUID farmId, UUID orgId, ExportBatchCreateRequest req,
                                            String idempotencyKey, UUID actor) {
        return invoiceService.createExportBatch(farmId, orgId, req, idempotencyKey, actor);
    }

    private int count(UUID farmId, String sql) {
        Integer c = jdbc.queryForObject(sql, Integer.class, farmId);
        return c == null ? 0 : c;
    }
}
