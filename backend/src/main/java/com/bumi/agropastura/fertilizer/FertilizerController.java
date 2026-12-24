package com.bumi.agropastura.fertilizer;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.fertilizer.FertilizerDtos.*;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Dual-track fertilizer. The internal loop needs the inventory module and scope;
 * anything that touches a customer also needs the optional commerce_b2b module and commerce scope.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class FertilizerController {

    private static final String INVENTORY = "inventory";
    private static final String COMMERCE = "commerce";

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final FertilizerBatchService batches;
    private final FertilizerStockService stock;

    private record Caller(UUID user, UUID organizationId) {
    }

    private Caller reader(Authentication auth, UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.FIELD_OPERATOR);
        return caller(user, farmId);
    }

    private Caller writer(Authentication auth, UUID farmId, Role min, String scope) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, min, scope);
        Caller c = caller(user, farmId);
        if (scope.equals(COMMERCE)) modules.requireEnabled(c.organizationId(), "commerce_b2b");
        return c;
    }

    private Caller caller(UUID user, UUID farmId) {
        Farm farm = farms.selectById(farmId);
        modules.requireEnabled(farm.getOrganizationId(), INVENTORY);
        return new Caller(user, farm.getOrganizationId());
    }

    @PostMapping("/farms/{farmId}/fertilizer/batches")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createBatch(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody BatchRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR, INVENTORY);
        return new IdDto(batches.create(farmId, c.organizationId(), r, c.user()));
    }

    @GetMapping("/farms/{farmId}/fertilizer/batches")
    public List<BatchDto> batches(Authentication auth, @PathVariable UUID farmId) {
        reader(auth, farmId);
        return batches.list(farmId);
    }

    @GetMapping("/farms/{farmId}/fertilizer/batches/{id}")
    public BatchDto batch(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        reader(auth, farmId);
        return batches.get(farmId, id);
    }

    @PostMapping("/farms/{farmId}/fertilizer/batches/{id}/qa-logs")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto qaLog(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                       @Valid @RequestBody QaLogRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR, INVENTORY);
        return new IdDto(batches.addQaLog(farmId, id, r, c.user()));
    }

    /** QA release and hold. */
    @PostMapping("/farms/{farmId}/fertilizer/batches/{id}/disposition")
    public BatchDto disposition(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                @Valid @RequestBody DispositionRequest r) {
        Caller c = writer(auth, farmId, Role.MANAGER, INVENTORY);
        return batches.changeDisposition(farmId, id, r, c.user());
    }

    @PostMapping("/farms/{farmId}/fertilizer/internal-transfers")
    @ResponseStatus(HttpStatus.CREATED)
    public TransferDto transfer(Authentication auth, @PathVariable UUID farmId,
                                @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                @Valid @RequestBody TransferRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR, INVENTORY);
        return stock.transfer(farmId, c.organizationId(), r, key, c.user());
    }

    @GetMapping("/farms/{farmId}/fertilizer/nutrient-credits")
    public List<NutrientCreditDto> nutrientCredits(Authentication auth, @PathVariable UUID farmId,
                                                   @RequestParam(required = false) UUID blockId) {
        reader(auth, farmId);
        return stock.nutrientCredits(farmId, blockId);
    }

    @PostMapping("/farms/{farmId}/fertilizer/skus")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createSku(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody SkuRequest r) {
        Caller c = writer(auth, farmId, Role.MANAGER, INVENTORY);
        return new IdDto(stock.createSku(c.organizationId(), r, c.user()));
    }

    @PostMapping("/farms/{farmId}/fertilizer/packing-runs")
    @ResponseStatus(HttpStatus.CREATED)
    public PackingDto pack(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody PackingRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR, INVENTORY);
        return stock.pack(farmId, c.organizationId(), r, c.user());
    }

    @PostMapping("/farms/{farmId}/fertilizer/reservations")
    @ResponseStatus(HttpStatus.CREATED)
    public ReservationDto reserve(Authentication auth, @PathVariable UUID farmId,
                                  @Valid @RequestBody ReservationRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR, r.type().equals("internal_block") ? INVENTORY : COMMERCE);
        return stock.reserve(farmId, c.organizationId(), r, c.user());
    }

    @PostMapping("/farms/{farmId}/fertilizer/reservations/{id}/release")
    public ReservationDto release(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.SUPERVISOR);
        boolean internal = stock.reservation(farmId, id).getType().equals("internal_block");
        writer(auth, farmId, Role.SUPERVISOR, internal ? INVENTORY : COMMERCE);
        return stock.release(farmId, id);
    }

    @PostMapping("/farms/{farmId}/fertilizer/reservations/{id}/dispatch")
    @ResponseStatus(HttpStatus.CREATED)
    public DispatchDto dispatch(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                @Valid @RequestBody DispatchRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR, COMMERCE);
        return stock.dispatch(farmId, id, r, key, c.user());
    }

    @GetMapping("/farms/{farmId}/fertilizer/dispatches")
    public List<DispatchDto> dispatches(Authentication auth, @PathVariable UUID farmId) {
        writer(auth, farmId, Role.FIELD_OPERATOR, COMMERCE);
        return stock.dispatches(farmId);
    }

    @GetMapping("/farms/{farmId}/fertilizer/commercial/availability")
    public List<AvailabilityDto> availability(Authentication auth, @PathVariable UUID farmId) {
        Caller c = writer(auth, farmId, Role.FIELD_OPERATOR, COMMERCE);
        return stock.availability(farmId, c.organizationId());
    }
}
