package com.bumi.agropastura.commerce;

import com.bumi.agropastura.commerce.CommerceDtos.*;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Farm-scoped H5 selling API, strictly gated by module {@code commerce_b2b} (OFF by default) and scope {@code commerce}. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/commerce")
@RequiredArgsConstructor
public class CommerceController {

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final CommerceService service;
    private final IdempotencyService idempotency;

    private record Caller(UUID user, UUID organizationId, Role role) {}

    private Caller requireCommerce(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        Role role = guard.requireScope(user, farmId, min, "commerce");
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), "commerce_b2b");
        return new Caller(user, farm.getOrganizationId(), role);
    }

    @GetMapping("/summary")
    public CommerceSummaryDto summary(Authentication auth, @PathVariable UUID farmId) {
        Caller c = requireCommerce(auth, farmId, Role.FIELD_OPERATOR);
        return service.summary(farmId, c.role().atLeast(Role.MANAGER));
    }

    // --------------------------------------------------------- Slice 14: Counterparties, Contracts, Quotes

    @GetMapping("/counterparties")
    public List<CounterpartyDto> counterparties(Authentication auth, @PathVariable UUID farmId) {
        Caller c = requireCommerce(auth, farmId, Role.FIELD_OPERATOR);
        List<CounterpartyDto> list = service.listCounterparties(farmId);
        if (c.role().atLeast(Role.SUPERVISOR)) return list;
        return list.stream().map(cp -> new CounterpartyDto(
                cp.id(), cp.farmId(), cp.code(), cp.name(), cp.partyKind(),
                null, null, null, null, null,
                cp.paymentTermsDays(), cp.active(), cp.notes(), cp.createdAt())).toList();
    }

    @PostMapping("/counterparties")
    @ResponseStatus(HttpStatus.CREATED)
    public CounterpartyDto createCounterparty(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody CounterpartyCreateRequest req) {
        Caller c = requireCommerce(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, c.user(), "POST /commerce/counterparties", key, req, 201,
                () -> service.createCounterparty(farmId, c.organizationId(), req, c.user()), CounterpartyDto.class);
    }

    @PatchMapping("/counterparties/{counterpartyId}")
    public CounterpartyDto updateCounterparty(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID counterpartyId,
            @Valid @RequestBody CounterpartyUpdateRequest req) {
        requireCommerce(auth, farmId, Role.MANAGER);
        return service.updateCounterparty(farmId, counterpartyId, req);
    }

    @GetMapping("/contracts")
    public List<ContractDto> contracts(Authentication auth, @PathVariable UUID farmId) {
        requireCommerce(auth, farmId, Role.MANAGER);
        return service.listContracts(farmId);
    }

    @PostMapping("/contracts")
    @ResponseStatus(HttpStatus.CREATED)
    public ContractDto createContract(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody ContractCreateRequest req) {
        Caller c = requireCommerce(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, c.user(), "POST /commerce/contracts", key, req, 201,
                () -> service.createContract(farmId, c.organizationId(), req, c.user()), ContractDto.class);
    }

    @PatchMapping("/contracts/{contractId}/status")
    public ContractDto updateContractStatus(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID contractId,
            @Valid @RequestBody StatusUpdateRequest req) {
        requireCommerce(auth, farmId, Role.MANAGER);
        return service.updateContractStatus(farmId, contractId, req.status());
    }

    @GetMapping("/quotes")
    public List<QuoteDto> quotes(Authentication auth, @PathVariable UUID farmId) {
        requireCommerce(auth, farmId, Role.MANAGER);
        return service.listQuotes(farmId);
    }

    @PostMapping("/quotes")
    @ResponseStatus(HttpStatus.CREATED)
    public QuoteDto createQuote(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody QuoteCreateRequest req) {
        Caller c = requireCommerce(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, c.user(), "POST /commerce/quotes", key, req, 201,
                () -> service.createQuote(farmId, c.organizationId(), req, c.user()), QuoteDto.class);
    }

    @PatchMapping("/quotes/{quoteId}/status")
    public QuoteDto updateQuoteStatus(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID quoteId,
            @Valid @RequestBody StatusUpdateRequest req) {
        requireCommerce(auth, farmId, Role.MANAGER);
        return service.updateQuoteStatus(farmId, quoteId, req.status());
    }

    // --------------------------------------------------------- Slice 15: Orders, Weighbridge, Dispatch

    @GetMapping("/orders")
    public List<OrderDto> orders(Authentication auth, @PathVariable UUID farmId) {
        Caller c = requireCommerce(auth, farmId, Role.SUPERVISOR);
        return service.listOrders(farmId, c.role().atLeast(Role.MANAGER));
    }

    @PostMapping("/orders")
    @ResponseStatus(HttpStatus.CREATED)
    public OrderDto createOrder(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody OrderCreateRequest req) {
        Caller c = requireCommerce(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, c.user(), "POST /commerce/orders", key, req, 201,
                () -> service.createOrder(farmId, c.organizationId(), req, c.user()), OrderDto.class);
    }

    @PatchMapping("/orders/{orderId}/status")
    public OrderDto updateOrderStatus(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID orderId,
            @Valid @RequestBody StatusUpdateRequest req) {
        requireCommerce(auth, farmId, Role.MANAGER);
        return service.updateOrderStatus(farmId, orderId, req.status());
    }

    @GetMapping("/weighbridge-tickets")
    public List<WeighbridgeTicketDto> weighbridgeTickets(Authentication auth, @PathVariable UUID farmId) {
        requireCommerce(auth, farmId, Role.SUPERVISOR);
        return service.listWeighbridgeTickets(farmId);
    }

    @PostMapping("/weighbridge-tickets")
    @ResponseStatus(HttpStatus.CREATED)
    public WeighbridgeTicketDto createWeighbridgeTicket(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody WeighbridgeTicketCreateRequest req) {
        Caller c = requireCommerce(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /commerce/weighbridge-tickets", key, req, 201,
                () -> service.createWeighbridgeTicket(farmId, c.organizationId(), req, c.user()), WeighbridgeTicketDto.class);
    }

    @GetMapping("/dispatches")
    public List<LotDispatchDto> dispatches(Authentication auth, @PathVariable UUID farmId) {
        requireCommerce(auth, farmId, Role.SUPERVISOR);
        return service.listDispatches(farmId);
    }

    @PostMapping("/dispatches")
    @ResponseStatus(HttpStatus.CREATED)
    public LotDispatchDto createDispatch(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody LotDispatchCreateRequest req) {
        Caller c = requireCommerce(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /commerce/dispatches", key, req, 201,
                () -> service.createDispatch(farmId, c.organizationId(), req, c.user()), LotDispatchDto.class);
    }

    // --------------------------------------------------------- Slice 16: Invoices & Repeat-Safe CSV Export

    @GetMapping("/invoices")
    public List<InvoiceDto> invoices(Authentication auth, @PathVariable UUID farmId) {
        requireCommerce(auth, farmId, Role.MANAGER);
        return service.listInvoices(farmId);
    }

    @PostMapping("/invoices")
    @ResponseStatus(HttpStatus.CREATED)
    public InvoiceDto createInvoice(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody InvoiceCreateRequest req) {
        Caller c = requireCommerce(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, c.user(), "POST /commerce/invoices", key, req, 201,
                () -> service.createInvoice(farmId, c.organizationId(), req, c.user()), InvoiceDto.class);
    }

    @PatchMapping("/invoices/{invoiceId}/status")
    public InvoiceDto updateInvoiceStatus(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID invoiceId,
            @Valid @RequestBody StatusUpdateRequest req) {
        requireCommerce(auth, farmId, Role.MANAGER);
        return service.updateInvoiceStatus(farmId, invoiceId, req.status());
    }

    @GetMapping("/export-batches")
    public List<ExportBatchDto> exportBatches(Authentication auth, @PathVariable UUID farmId) {
        requireCommerce(auth, farmId, Role.MANAGER);
        return service.listExportBatches(farmId);
    }

    @GetMapping("/export-batches/{batchId}/rows")
    public List<ExportBatchItemDto> exportBatchRows(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID batchId) {
        requireCommerce(auth, farmId, Role.MANAGER);
        return service.listExportBatchRows(farmId, batchId);
    }

    @PostMapping("/export-batches")
    @ResponseStatus(HttpStatus.CREATED)
    public ExportBatchDto createExportBatch(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody ExportBatchCreateRequest req) {
        Caller c = requireCommerce(auth, farmId, Role.MANAGER);
        return service.createExportBatch(farmId, c.organizationId(), req, key, c.user());
    }
}
