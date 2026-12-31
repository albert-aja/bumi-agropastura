package com.bumi.agropastura.procurement;

import com.bumi.agropastura.commerce.CommerceDtos.CounterpartyCreateRequest;
import com.bumi.agropastura.commerce.CommerceDtos.CounterpartyDto;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.procurement.ProcurementDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Purchasing. Needs the inventory module and scope; the selling module is not required. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/procurement")
@RequiredArgsConstructor
public class ProcurementController {

    private static final String INVENTORY = "inventory";

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final IdempotencyService idempotency;
    private final StockOrderService orders;
    private final GoodsReceiptService receipts;
    private final PurchaseSuggestionService suggestions;
    private final PurchaseRequestService requests;
    private final SupplierScorecardService scorecards;

    private record Caller(UUID user, UUID organizationId, Role role) {
        boolean prices() {
            return role.atLeast(Role.MANAGER);
        }
    }

    private Caller caller(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        Role role = guard.requireScope(user, farmId, min, INVENTORY);
        UUID org = farms.selectById(farmId).getOrganizationId();
        modules.requireEnabled(org, INVENTORY);
        return new Caller(user, org, role);
    }

    // ------------------------------------------------------------------ suppliers

    @GetMapping("/suppliers")
    public List<CounterpartyDto> suppliers(Authentication auth, @PathVariable UUID farmId) {
        Caller c = caller(auth, farmId, Role.FIELD_OPERATOR);
        return orders.suppliers(farmId, c.role().atLeast(Role.SUPERVISOR));
    }

    @GetMapping("/suppliers/scorecards")
    public List<ScorecardDto> scorecards(Authentication auth, @PathVariable UUID farmId,
                                         @RequestParam(defaultValue = "12") int months) {
        caller(auth, farmId, Role.SUPERVISOR);
        return scorecards.scorecards(farmId, months);
    }

    @PostMapping("/suppliers")
    @ResponseStatus(HttpStatus.CREATED)
    public CounterpartyDto createSupplier(Authentication auth, @PathVariable UUID farmId,
                                          @Valid @RequestBody CounterpartyCreateRequest r) {
        Caller c = caller(auth, farmId, Role.MANAGER);
        return orders.createSupplier(farmId, c.organizationId(), r, c.user());
    }

    // ------------------------------------------------------------------ orders

    @GetMapping("/orders")
    public List<StockOrderDto> orders(Authentication auth, @PathVariable UUID farmId,
                                      @RequestParam(required = false) List<String> status) {
        Caller c = caller(auth, farmId, Role.FIELD_OPERATOR);
        return orders.orders(farmId, status, c.prices());
    }

    @PostMapping("/orders")
    @ResponseStatus(HttpStatus.CREATED)
    public StockOrderDto createOrder(Authentication auth, @PathVariable UUID farmId,
                                     @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                     @Valid @RequestBody StockOrderRequest r) {
        Caller c = caller(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, c.user(), "POST /procurement/orders", key, r, 201,
                () -> orders.create(farmId, c.organizationId(), r, c.user()), StockOrderDto.class);
    }

    @PostMapping("/orders/{orderId}/confirm")
    public StockOrderDto confirmOrder(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID orderId) {
        caller(auth, farmId, Role.MANAGER);
        return orders.confirm(farmId, orderId);
    }

    @PostMapping("/orders/{orderId}/cancel")
    public StockOrderDto cancelOrder(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID orderId) {
        caller(auth, farmId, Role.MANAGER);
        return orders.cancel(farmId, orderId);
    }

    @PostMapping("/orders/{orderId}/settle-short")
    public StockOrderDto closeShort(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID orderId,
                                    @Valid @RequestBody CloseShortRequest r) {
        caller(auth, farmId, Role.MANAGER);
        return orders.closeShort(farmId, orderId, r.reason());
    }

    // ------------------------------------------------------------------ deliveries

    @GetMapping("/receipts")
    public List<GoodsReceiptDto> receipts(Authentication auth, @PathVariable UUID farmId,
                                          @RequestParam(required = false) String status) {
        caller(auth, farmId, Role.FIELD_OPERATOR);
        return receipts.list(farmId, status);
    }

    @PostMapping("/receipts")
    @ResponseStatus(HttpStatus.CREATED)
    public GoodsReceiptDto submitReceipt(Authentication auth, @PathVariable UUID farmId,
                                         @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                         @Valid @RequestBody GoodsReceiptRequest r) {
        Caller c = caller(auth, farmId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /procurement/receipts", key, r, 201,
                () -> receipts.submit(farmId, c.organizationId(), c.user(), r), GoodsReceiptDto.class);
    }

    @PostMapping("/receipts/{receiptId}/confirm")
    public GoodsReceiptDto confirmReceipt(Authentication auth, @PathVariable UUID farmId,
                                          @PathVariable UUID receiptId,
                                          @Valid @RequestBody ConfirmReceiptRequest r) {
        Caller c = caller(auth, farmId, Role.SUPERVISOR);
        return receipts.confirm(farmId, c.organizationId(), c.user(), c.role(), receiptId, r);
    }

    @PostMapping("/receipts/{receiptId}/reject")
    public GoodsReceiptDto rejectReceipt(Authentication auth, @PathVariable UUID farmId,
                                         @PathVariable UUID receiptId,
                                         @Valid @RequestBody RejectReceiptRequest r) {
        Caller c = caller(auth, farmId, Role.SUPERVISOR);
        return receipts.reject(farmId, c.user(), receiptId, r.note());
    }

    // ------------------------------------------------------------------ requests

    @GetMapping("/suggestions")
    public SuggestionsDto suggestions(Authentication auth, @PathVariable UUID farmId) {
        Caller c = caller(auth, farmId, Role.SUPERVISOR);
        return suggestions.suggestions(farmId, c.organizationId());
    }

    @GetMapping("/requests")
    public List<PurchaseRequestDto> requests(Authentication auth, @PathVariable UUID farmId) {
        caller(auth, farmId, Role.SUPERVISOR);
        return requests.list(farmId);
    }

    @PostMapping("/requests")
    @ResponseStatus(HttpStatus.CREATED)
    public PurchaseRequestDto createRequest(Authentication auth, @PathVariable UUID farmId,
                                            @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                            @Valid @RequestBody PurchaseRequestInput r) {
        Caller c = caller(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /procurement/requests", key, r, 201,
                () -> requests.create(farmId, c.organizationId(), c.user(), r), PurchaseRequestDto.class);
    }

    @PutMapping("/requests/{requestId}")
    public PurchaseRequestDto updateRequest(Authentication auth, @PathVariable UUID farmId,
                                            @PathVariable UUID requestId,
                                            @Valid @RequestBody PurchaseRequestInput r) {
        Caller c = caller(auth, farmId, Role.SUPERVISOR);
        return requests.update(farmId, c.organizationId(), requestId, r);
    }

    @PostMapping("/requests/{requestId}/submit")
    public PurchaseRequestDto submitRequest(Authentication auth, @PathVariable UUID farmId,
                                            @PathVariable UUID requestId) {
        caller(auth, farmId, Role.SUPERVISOR);
        return requests.submit(farmId, requestId);
    }

    @PostMapping("/requests/{requestId}/approve")
    public PurchaseRequestDto approveRequest(Authentication auth, @PathVariable UUID farmId,
                                             @PathVariable UUID requestId, @Valid @RequestBody DecisionRequest r) {
        Caller c = caller(auth, farmId, Role.MANAGER);
        return requests.decide(farmId, requestId, c.user(), true, r.note());
    }

    @PostMapping("/requests/{requestId}/reject")
    public PurchaseRequestDto rejectRequest(Authentication auth, @PathVariable UUID farmId,
                                            @PathVariable UUID requestId, @Valid @RequestBody DecisionRequest r) {
        Caller c = caller(auth, farmId, Role.MANAGER);
        return requests.decide(farmId, requestId, c.user(), false, r.note());
    }

    @PostMapping("/requests/{requestId}/cancel")
    public PurchaseRequestDto cancelRequest(Authentication auth, @PathVariable UUID farmId,
                                            @PathVariable UUID requestId) {
        Caller c = caller(auth, farmId, Role.SUPERVISOR);
        return requests.cancel(farmId, requestId, c.role());
    }
}
