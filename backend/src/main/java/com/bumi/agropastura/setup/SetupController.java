package com.bumi.agropastura.setup;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.TenantContext;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** REST endpoints for first-time customer onboarding (Start Without SQL slice A). */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class SetupController {

    private final CompanyService companies;
    private final FarmSetupService farmSetup;
    private final WaterNetworkService waterNetwork;
    private final AssetLifecycleService assetLifecycle;
    private final BatchActivationService batchActivation;
    private final DemoFarmService demoFarm;
    private final FarmAccessGuard guard;
    private final IdempotencyService idempotency;

    @PostMapping("/setup-codes/redeem")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto redeem(Authentication auth, @Valid @RequestBody SetupDtos.RedeemRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        return new IdDto(TenantContext.asServer(() -> companies.redeem(req.code(), req.companyName(), user)));
    }

    @PostMapping("/organizations/{organizationId}/farms")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createFarm(Authentication auth, @PathVariable UUID organizationId,
                            @Valid @RequestBody SetupDtos.FarmCreateRequest req) {
        return new IdDto(companies.createFarm(organizationId, req, FarmAccessGuard.userId(auth)));
    }

    @GetMapping("/farms/{farmId}/setup-progress")
    public SetupDtos.SetupProgressDto progress(Authentication auth, @PathVariable UUID farmId) {
        guard.requireAnyScope(FarmAccessGuard.userId(auth), farmId, Role.SUPERVISOR,
                "crop", "water", "sensors", "map");
        return farmSetup.progress(farmId);
    }

    @GetMapping("/farms/{farmId}/setup-options")
    public SetupDtos.SetupOptionsDto options(Authentication auth, @PathVariable UUID farmId) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, Role.MANAGER, "crop");
        return farmSetup.options(farmId);
    }

    @PostMapping("/farms/{farmId}/blocks")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createBlock(Authentication auth, @PathVariable UUID farmId,
                             @RequestHeader(value = "Idempotency-Key", required = false) String key,
                             @Valid @RequestBody SetupDtos.BlockCreateRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.MANAGER, "crop");
        return idempotency.executeAtomic(farmId, user, "POST /blocks", key, req, 201,
                () -> new IdDto(farmSetup.createBlock(farmId, req)), IdDto.class);
    }

    @PostMapping("/farms/{farmId}/zones")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createZone(Authentication auth, @PathVariable UUID farmId,
                            @RequestHeader(value = "Idempotency-Key", required = false) String key,
                            @Valid @RequestBody SetupDtos.ZoneCreateRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.MANAGER, "crop");
        return idempotency.executeAtomic(farmId, user, "POST /zones", key, req, 201,
                () -> new IdDto(farmSetup.createZone(farmId, req, user)), IdDto.class);
    }

    @PostMapping("/farms/{farmId}/crop-batches")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createCropBatch(Authentication auth, @PathVariable UUID farmId,
                                 @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                 @Valid @RequestBody SetupDtos.CropBatchRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.MANAGER, "crop");
        return idempotency.executeAtomic(farmId, user, "POST /crop-batches", key, req, 201,
                () -> new IdDto(farmSetup.createCropBatch(farmId, req, user)), IdDto.class);
    }

    @PostMapping("/farms/{farmId}/water-lines")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createWaterLine(Authentication auth, @PathVariable UUID farmId,
                                 @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                 @Valid @RequestBody SetupDtos.WaterLineRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.MANAGER, "water");
        return idempotency.executeAtomic(farmId, user, "POST /water-lines", key, req, 201,
                () -> new IdDto(waterNetwork.createWaterLine(farmId, req)), IdDto.class);
    }

    @GetMapping("/farms/{farmId}/lifecycle/blocks")
    public List<SetupDtos.AssetLifecycleDto> listBlocks(Authentication auth, @PathVariable UUID farmId) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, Role.SUPERVISOR, "crop");
        return assetLifecycle.listBlocks(farmId);
    }

    @PatchMapping("/farms/{farmId}/blocks/{blockId}")
    public SetupDtos.AssetLifecycleDto updateBlock(Authentication auth, @PathVariable UUID farmId,
                                                   @PathVariable UUID blockId,
                                                   @Valid @RequestBody SetupDtos.AssetUpdateRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.MANAGER, "crop");
        return assetLifecycle.updateBlock(farmId, blockId, user, req);
    }

    @GetMapping("/farms/{farmId}/lifecycle/zones")
    public List<SetupDtos.AssetLifecycleDto> listLifecycleZones(Authentication auth, @PathVariable UUID farmId) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, Role.SUPERVISOR, "crop");
        return assetLifecycle.listZones(farmId);
    }

    @PatchMapping("/farms/{farmId}/zones/{zoneId}")
    public SetupDtos.AssetLifecycleDto updateZone(Authentication auth, @PathVariable UUID farmId,
                                                  @PathVariable UUID zoneId,
                                                  @Valid @RequestBody SetupDtos.AssetUpdateRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.MANAGER, "crop");
        return assetLifecycle.updateZone(farmId, zoneId, user, req);
    }

    @GetMapping("/farms/{farmId}/lifecycle/water-lines")
    public List<SetupDtos.AssetLifecycleDto> listLifecycleWaterLines(Authentication auth, @PathVariable UUID farmId) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, Role.SUPERVISOR, "water");
        return assetLifecycle.listWaterLines(farmId);
    }

    @PatchMapping("/farms/{farmId}/water-lines/{lineId}")
    public SetupDtos.AssetLifecycleDto updateWaterLine(Authentication auth, @PathVariable UUID farmId,
                                                       @PathVariable UUID lineId,
                                                       @Valid @RequestBody SetupDtos.AssetUpdateRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.MANAGER, "water");
        return assetLifecycle.updateWaterLine(farmId, lineId, user, req);
    }

    @PostMapping("/farms/{farmId}/batches/activate-due")
    public SetupDtos.BatchActivationResultDto activateDueBatches(Authentication auth, @PathVariable UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.MANAGER, "crop");
        return batchActivation.activateDueForFarm(farmId, user);
    }

    @PostMapping("/organizations/{organizationId}/demo-farm")
    @ResponseStatus(HttpStatus.CREATED)
    public SetupDtos.DemoFarmResultDto provisionDemoFarm(Authentication auth, @PathVariable UUID organizationId) {
        return demoFarm.provision(organizationId, FarmAccessGuard.userId(auth));
    }
}
