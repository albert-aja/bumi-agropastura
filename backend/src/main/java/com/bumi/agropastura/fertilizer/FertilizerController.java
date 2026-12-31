package com.bumi.agropastura.fertilizer;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.fertilizer.FertilizerAccess.Caller;
import com.bumi.agropastura.fertilizer.FertilizerDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.bumi.agropastura.fertilizer.FertilizerAccess.COMMERCE;
import static com.bumi.agropastura.fertilizer.FertilizerAccess.INVENTORY;

/**
 * Dual-track fertilizer. The internal loop needs the inventory module and scope;
 * anything that touches a customer also needs the optional commerce_b2b module and commerce scope.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class FertilizerController {

    private final FarmAccessGuard guard;
    private final FertilizerAccess access;
    private final FertilizerBatchService batches;
    private final FertilizerStockService stock;
    private final CircularCompostService compost;
    private final IdempotencyService idempotency;

    @PostMapping("/farms/{farmId}/fertilizer/batches")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createBatch(Authentication auth, @PathVariable UUID farmId,
                             @RequestHeader(value = "Idempotency-Key", required = false) String key,
                             @Valid @RequestBody BatchRequest r) {
        Caller c = access.writer(auth, farmId, Role.SUPERVISOR, INVENTORY);
        return idempotency.execute(farmId, c.user(), "POST /fertilizer/batches", key, r, 201,
                () -> new IdDto(batches.create(farmId, c.organizationId(), r, c.user())), IdDto.class);
    }

    @GetMapping("/farms/{farmId}/fertilizer/batches")
    public List<BatchDto> batches(Authentication auth, @PathVariable UUID farmId) {
        Caller c = access.reader(auth, farmId);
        boolean showCost = access.canSeeCost(c, farmId);
        return batches.list(farmId).stream().map(b -> maskBatch(b, showCost)).toList();
    }

    @GetMapping("/farms/{farmId}/fertilizer/batches/{id}")
    public BatchDto batch(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        Caller c = access.reader(auth, farmId);
        return maskBatch(batches.get(farmId, id), access.canSeeCost(c, farmId));
    }

    @GetMapping("/farms/{farmId}/fertilizer/batches/{id}/compost-analysis")
    public CircularCompostDtos.CircularCompostAnalysisDto compostAnalysis(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        access.reader(auth, farmId);
        return compost.analysis(farmId, id);
    }

    @PostMapping("/farms/{farmId}/fertilizer/batches/{id}/compost-analysis/run")
    @ResponseStatus(HttpStatus.CREATED)
    public com.bumi.agropastura.service.ModuleRunRecorder.Outcome runCompostAnalysis(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        Caller c = access.writer(auth, farmId, Role.SUPERVISOR, INVENTORY);
        return compost.runToday(farmId, id, c.user());
    }

    @PostMapping("/farms/{farmId}/fertilizer/batches/{id}/qa-logs")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto qaLog(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                       @RequestHeader(value = "Idempotency-Key", required = false) String key,
                       @Valid @RequestBody QaLogRequest r) {
        Caller c = access.writer(auth, farmId, Role.SUPERVISOR, INVENTORY);
        return idempotency.execute(farmId, c.user(), "POST /fertilizer/batches/qa-logs", key,
                Map.of("batchId", id, "request", r), 201,
                () -> new IdDto(batches.addQaLog(farmId, id, r, c.user())), IdDto.class);
    }

    /** QA release and hold. */
    @PostMapping("/farms/{farmId}/fertilizer/batches/{id}/disposition")
    public BatchDto disposition(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                @Valid @RequestBody DispositionRequest r) {
        Caller c = access.writer(auth, farmId, Role.MANAGER, INVENTORY);
        BatchDto res = idempotency.execute(farmId, c.user(), "POST /fertilizer/batches/disposition", key,
                Map.of("batchId", id, "request", r), 200,
                () -> batches.changeDisposition(farmId, id, r, c.user()), BatchDto.class);
        return maskBatch(res, access.canSeeCost(c, farmId));
    }

    @PostMapping("/farms/{farmId}/fertilizer/internal-transfers")
    @ResponseStatus(HttpStatus.CREATED)
    public TransferDto transfer(Authentication auth, @PathVariable UUID farmId,
                                @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                @Valid @RequestBody TransferRequest r) {
        Caller c = access.writer(auth, farmId, Role.SUPERVISOR, INVENTORY);
        TransferDto res = stock.transfer(farmId, c.organizationId(), r, key, c.user());
        return access.canSeeCost(c, farmId) ? res
                : new TransferDto(res.id(), null, null, res.estimatedNKg(), res.estimatedPKg(), res.estimatedKKg(), res.basis());
    }

    @GetMapping("/farms/{farmId}/fertilizer/nutrient-credits")
    public List<NutrientCreditDto> nutrientCredits(Authentication auth, @PathVariable UUID farmId,
                                                   @RequestParam(required = false) UUID blockId) {
        access.reader(auth, farmId);
        return stock.nutrientCredits(farmId, blockId);
    }

    @PostMapping("/farms/{farmId}/fertilizer/skus")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createSku(Authentication auth, @PathVariable UUID farmId,
                           @RequestHeader(value = "Idempotency-Key", required = false) String key,
                           @Valid @RequestBody SkuRequest r) {
        Caller c = access.writer(auth, farmId, Role.MANAGER, INVENTORY);
        return idempotency.execute(farmId, c.user(), "POST /fertilizer/skus", key, r, 201,
                () -> new IdDto(stock.createSku(c.organizationId(), r, c.user())), IdDto.class);
    }

    @PostMapping("/farms/{farmId}/fertilizer/packing-runs")
    @ResponseStatus(HttpStatus.CREATED)
    public PackingDto pack(Authentication auth, @PathVariable UUID farmId,
                           @RequestHeader(value = "Idempotency-Key", required = false) String key,
                           @Valid @RequestBody PackingRequest r) {
        Caller c = access.writer(auth, farmId, Role.SUPERVISOR, INVENTORY);
        PackingDto res = idempotency.execute(farmId, c.user(), "POST /fertilizer/packing-runs", key, r, 201,
                () -> stock.pack(farmId, c.organizationId(), r, c.user()), PackingDto.class);
        return access.canSeeCost(c, farmId) ? res
                : new PackingDto(res.id(), res.bulkConsumed(), res.lossQuantity(), null);
    }

    @PostMapping("/farms/{farmId}/fertilizer/reservations")
    @ResponseStatus(HttpStatus.CREATED)
    public ReservationDto reserve(Authentication auth, @PathVariable UUID farmId,
                                  @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                  @Valid @RequestBody ReservationRequest r) {
        Caller c = access.writer(auth, farmId, Role.SUPERVISOR, r.type().equals("internal_block") ? INVENTORY : COMMERCE);
        ReservationDto res = idempotency.execute(farmId, c.user(), "POST /fertilizer/reservations", key, r, 201,
                () -> stock.reserve(farmId, c.organizationId(), r, c.user()), ReservationDto.class);
        return access.canSeeCost(c, farmId) ? res : new ReservationDto(res.id(), res.status(), null);
    }

    @PostMapping("/farms/{farmId}/fertilizer/reservations/{id}/release")
    public ReservationDto release(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireAnyScope(user, farmId, Role.SUPERVISOR, INVENTORY, COMMERCE);
        boolean internal = stock.reservation(farmId, id).getType().equals("internal_block");
        Caller c = access.writer(auth, farmId, Role.SUPERVISOR, internal ? INVENTORY : COMMERCE);
        ReservationDto res = stock.release(farmId, id);
        return access.canSeeCost(c, farmId) ? res : new ReservationDto(res.id(), res.status(), null);
    }

    @PostMapping("/farms/{farmId}/fertilizer/reservations/{id}/dispatch")
    @ResponseStatus(HttpStatus.CREATED)
    public DispatchDto dispatch(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                @Valid @RequestBody DispatchRequest r) {
        Caller c = access.writer(auth, farmId, Role.SUPERVISOR, COMMERCE);
        return maskDispatch(stock.dispatch(farmId, id, r, key, c.user()), access.canSeeCost(c, farmId));
    }

    @GetMapping("/farms/{farmId}/fertilizer/dispatches")
    public List<DispatchDto> dispatches(Authentication auth, @PathVariable UUID farmId) {
        Caller c = access.writer(auth, farmId, Role.FIELD_OPERATOR, COMMERCE);
        boolean showCost = access.canSeeCost(c, farmId);
        return stock.dispatches(farmId).stream().map(d -> maskDispatch(d, showCost)).toList();
    }

    @GetMapping("/farms/{farmId}/fertilizer/commercial/availability")
    public List<AvailabilityDto> availability(Authentication auth, @PathVariable UUID farmId) {
        Caller c = access.writer(auth, farmId, Role.FIELD_OPERATOR, COMMERCE);
        boolean showCost = access.canSeeCost(c, farmId);
        return stock.availability(farmId, c.organizationId()).stream().map(a -> maskAvailability(a, showCost)).toList();
    }

    private static BatchDto maskBatch(BatchDto b, boolean showCost) {
        if (showCost || b == null) return b;
        return new BatchDto(b.id(), b.batchCode(), b.form(), b.uomCode(), b.disposition(),
                b.onHandBulk(), b.reservedInternal(), b.reservedCommercial(), b.availableBulk(),
                null, b.yieldPct(), b.estimatedNPct(), b.estimatedPPct(), b.estimatedKPct(),
                b.expiresOn(), b.pkUnit());
    }

    private static DispatchDto maskDispatch(DispatchDto d, boolean showCost) {
        if (showCost || d == null) return d;
        return new DispatchDto(d.id(), d.reservationId(), d.batchId(), d.skuId(), d.packs(),
                d.quantity(), null, null, null, null,
                d.currency(), d.dispatchDate(), d.documentRef());
    }

    private static AvailabilityDto maskAvailability(AvailabilityDto a, boolean showCost) {
        if (showCost || a == null) return a;
        return new AvailabilityDto(a.batchId(), a.batchCode(), a.skuId(), a.skuCode(),
                a.availableBulk(), a.availablePacks(), a.uomCode(), null,
                a.expiresOn(), a.labCertificateRef(), a.labNPct(), a.labPPct(), a.labKPct());
    }
}
