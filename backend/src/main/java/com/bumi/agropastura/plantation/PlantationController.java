package com.bumi.agropastura.plantation;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.plantation.PlantationDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Farm-scoped plantation stands, palm counts, nursery batches, and replanting plans. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/plantation")
@RequiredArgsConstructor
public class PlantationController {

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final PlantationService plantation;
    private final HarvestRoundPlannerService harvestPlanner;
    private final IdempotencyService idempotency;

    private record Caller(UUID user, Role role) {}

    private Caller requireCrop(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        Role role = guard.requireScope(user, farmId, min, "crop");
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), "crop_plantation");
        return new Caller(user, role);
    }

    @GetMapping("/stands")
    public List<PlantationStandDto> stands(Authentication auth, @PathVariable UUID farmId) {
        requireCrop(auth, farmId, Role.FIELD_OPERATOR);
        return plantation.listStands(farmId);
    }

    @PostMapping("/stands")
    @ResponseStatus(HttpStatus.CREATED)
    public PlantationStandDto createStand(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody StandCreateRequest req) {
        Caller c = requireCrop(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /plantation/stands", key, req, 201,
                () -> plantation.createStand(farmId, req, c.user()), PlantationStandDto.class);
    }

    @PostMapping("/stands/{standId}/counts")
    @ResponseStatus(HttpStatus.CREATED)
    public PlantationStandDto recordPalmCount(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID standId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody PalmCountRequest req) {
        Caller c = requireCrop(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /plantation/stands/" + standId + "/counts",
                key, req, 201, () -> plantation.recordPalmCount(farmId, standId, req, c.user()), PlantationStandDto.class);
    }

    @GetMapping("/nursery/batches")
    public List<NurseryBatchDto> nurseryBatches(Authentication auth, @PathVariable UUID farmId) {
        Caller c = requireCrop(auth, farmId, Role.FIELD_OPERATOR);
        return plantation.listNurseryBatches(farmId, c.role().atLeast(Role.SUPERVISOR));
    }

    @PostMapping("/nursery/batches")
    @ResponseStatus(HttpStatus.CREATED)
    public NurseryBatchDto createNurseryBatch(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody NurseryBatchCreateRequest req) {
        Caller c = requireCrop(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /plantation/nursery/batches", key, req, 201,
                () -> plantation.createNurseryBatch(farmId, req, c.user()), NurseryBatchDto.class);
    }

    @PostMapping("/nursery/batches/{batchId}/movements")
    @ResponseStatus(HttpStatus.CREATED)
    public NurseryBatchDto recordNurseryMovement(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID batchId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody NurseryMovementRequest req) {
        Caller c = requireCrop(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /plantation/nursery/batches/" + batchId + "/movements",
                key, req, 201, () -> plantation.recordNurseryMovement(farmId, batchId, req, c.user()), NurseryBatchDto.class);
    }

    @GetMapping("/replanting-plans")
    public List<ReplantingPlanDto> replantingPlans(Authentication auth, @PathVariable UUID farmId) {
        Caller c = requireCrop(auth, farmId, Role.FIELD_OPERATOR);
        return plantation.listReplantingPlans(farmId, c.role().atLeast(Role.SUPERVISOR));
    }

    @PostMapping("/replanting-plans")
    @ResponseStatus(HttpStatus.CREATED)
    public ReplantingPlanDto createReplantingPlan(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody ReplantingPlanCreateRequest req) {
        Caller c = requireCrop(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, c.user(), "POST /plantation/replanting-plans", key, req, 201,
                () -> plantation.createReplantingPlan(farmId, req, c.user()), ReplantingPlanDto.class);
    }

    @PatchMapping("/replanting-plans/{planId}")
    public ReplantingPlanDto updateReplantingPlan(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID planId,
            @Valid @RequestBody ReplantingPlanUpdateRequest req) {
        requireCrop(auth, farmId, Role.MANAGER);
        return plantation.updateReplantingPlan(farmId, planId, req);
    }

    @GetMapping("/summary")
    public PlantationSummaryDto summary(Authentication auth, @PathVariable UUID farmId) {
        Caller c = requireCrop(auth, farmId, Role.FIELD_OPERATOR);
        return plantation.summary(farmId, c.role().atLeast(Role.SUPERVISOR));
    }

    @GetMapping("/harvest-plan")
    public HarvestPlanDto harvestPlan(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        requireCrop(auth, farmId, Role.FIELD_OPERATOR);
        return harvestPlanner.plan(farmId, asOf);
    }
}
