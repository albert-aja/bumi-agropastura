package com.bumi.agropastura.coldchain;

import com.bumi.agropastura.coldchain.ColdChainDtos.*;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import com.bumi.agropastura.service.ModuleRunRecorder;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * Simple cold-chain & carcass lots API (Slice 4A).
 * Intentionally open WITHOUT post_production or water_iot:
 * - carcass endpoints gated by livestock module + livestock scope;
 * - lot/movement endpoints gated by inventory or sensors scope (or livestock for carcass lots);
 * - cost fields masked to null below MANAGER.
 */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/cold-chain")
@RequiredArgsConstructor
public class ColdChainController {

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final ColdChainService service;
    private final IdempotencyService idempotency;

    private record Caller(UUID user, UUID orgId, Role role) {}

    private Caller requireLivestock(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        Role role = guard.requireScope(user, farmId, min, "livestock");
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), "livestock");
        return new Caller(user, farm.getOrganizationId(), role);
    }

    private Caller requireLotAccess(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        Role role;
        try {
            role = guard.requireScope(user, farmId, min, "inventory");
        } catch (AccessDeniedException ex) {
            try {
                role = guard.requireScope(user, farmId, min, "sensors");
            } catch (AccessDeniedException ex2) {
                role = guard.requireScope(user, farmId, min, "livestock");
            }
        }
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        return new Caller(user, farm.getOrganizationId(), role);
    }

    @GetMapping("/product-profiles")
    public List<ProductProfileDto> productProfiles(Authentication auth, @PathVariable UUID farmId) {
        Caller c = requireLotAccess(auth, farmId, Role.FIELD_OPERATOR);
        return service.productProfiles(c.orgId());
    }

    @GetMapping("/lots")
    public List<ColdChainLotDto> listLots(Authentication auth, @PathVariable UUID farmId) {
        requireLotAccess(auth, farmId, Role.FIELD_OPERATOR);
        return service.listLots(farmId);
    }

    @PostMapping("/lots")
    @ResponseStatus(HttpStatus.CREATED)
    public ColdChainLotDto createLot(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody ColdChainLotCreateRequest req) {
        Caller c = requireLotAccess(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /cold-chain/lots", key, req, 201,
                () -> service.createLot(farmId, c.orgId(), req, c.user()), ColdChainLotDto.class);
    }

    @GetMapping("/lots/{lotId}/movements")
    public List<ColdLotMovementDto> listMovements(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID lotId) {
        requireLotAccess(auth, farmId, Role.FIELD_OPERATOR);
        return service.listMovements(farmId, lotId);
    }

    @PostMapping("/lots/{lotId}/movements")
    @ResponseStatus(HttpStatus.CREATED)
    public ColdLotMovementDto addMovement(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID lotId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody ColdLotMovementCreateRequest req) {
        Caller c = requireLotAccess(auth, farmId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /cold-chain/lots/" + lotId + "/movements", key, req, 201,
                () -> service.addMovement(farmId, lotId, req, c.user()), ColdLotMovementDto.class);
    }

    @GetMapping("/lots/{lotId}/carcass")
    public CarcassAnalysisDto carcassAnalysis(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID lotId) {
        Caller c = requireLivestock(auth, farmId, Role.FIELD_OPERATOR);
        return service.carcassAnalysis(farmId, lotId, c.role().atLeast(Role.MANAGER));
    }

    @PostMapping("/lots/{lotId}/carcass/run")
    @ResponseStatus(HttpStatus.CREATED)
    public ModuleRunRecorder.Outcome runCarcass(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID lotId) {
        Caller c = requireLivestock(auth, farmId, Role.SUPERVISOR);
        return service.runCarcassToday(farmId, lotId, c.user());
    }
}
