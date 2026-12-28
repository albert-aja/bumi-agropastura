package com.bumi.agropastura.coldchain;

import com.bumi.agropastura.coldchain.ColdChainDtos.*;
import com.bumi.agropastura.coldchain.ColdStorageDtos.*;
import com.bumi.agropastura.engine.modules.cold.ColdHeatLoadModule;
import com.bumi.agropastura.engine.modules.cold.ColdStorageModule;
import com.bumi.agropastura.engine.modules.cold.ColdUnitCostModule;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import com.bumi.agropastura.service.ModuleRunRecorder;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * Simple cold-chain & carcass lots API (Slice 4A) and cold-room physics/MKT/unit-cost API (Slice 4B).
 * Intentionally open WITHOUT post_production or water_iot:
 * - carcass endpoints gated by livestock module + livestock scope;
 * - lot/movement/cold-room endpoints gated by inventory or sensors scope (or livestock);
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
    private final ColdStorageService storageService;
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

    // =====================================================================
    // Slice 4B: Cold rooms, specs, rates, energy logs, physics, MKT, cost
    // =====================================================================

    @GetMapping("/rooms")
    public List<ColdRoomSummaryDto> listRooms(Authentication auth, @PathVariable UUID farmId) {
        requireLotAccess(auth, farmId, Role.FIELD_OPERATOR);
        return storageService.listRooms(farmId);
    }

    @GetMapping("/rooms/{roomId}/specs")
    public List<ColdRoomSpecDto> listSpecs(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID roomId) {
        requireLotAccess(auth, farmId, Role.FIELD_OPERATOR);
        return storageService.listSpecs(farmId, roomId);
    }

    @PostMapping("/rooms/{roomId}/specs")
    @ResponseStatus(HttpStatus.CREATED)
    public ColdRoomSpecDto createSpec(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID roomId,
            @Valid @RequestBody ColdRoomSpecCreateRequest req) {
        Caller c = requireLotAccess(auth, farmId, Role.SUPERVISOR);
        return storageService.createSpec(farmId, roomId, req, c.user());
    }

    @GetMapping("/rooms/{roomId}/rates")
    public List<ColdRoomRateDto> listRates(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID roomId) {
        requireLotAccess(auth, farmId, Role.MANAGER);
        return storageService.listRates(farmId, roomId);
    }

    @PostMapping("/rooms/{roomId}/rates")
    @ResponseStatus(HttpStatus.CREATED)
    public ColdRoomRateDto createRate(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID roomId,
            @Valid @RequestBody ColdRoomRateCreateRequest req) {
        Caller c = requireLotAccess(auth, farmId, Role.MANAGER);
        return storageService.createRate(farmId, roomId, req, c.user());
    }

    @GetMapping("/rooms/{roomId}/energy-logs")
    public List<ColdRoomEnergyLogDto> listEnergyLogs(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID roomId) {
        requireLotAccess(auth, farmId, Role.FIELD_OPERATOR);
        return storageService.listEnergyLogs(farmId, roomId);
    }

    @PostMapping("/rooms/{roomId}/energy-logs")
    @ResponseStatus(HttpStatus.CREATED)
    public ColdRoomEnergyLogDto createEnergyLog(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID roomId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody ColdRoomEnergyLogCreateRequest req) {
        Caller c = requireLotAccess(auth, farmId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /cold-chain/rooms/" + roomId + "/energy-logs",
                key, req, 201,
                () -> storageService.createEnergyLog(farmId, roomId, req, c.user()),
                ColdRoomEnergyLogDto.class);
    }

    @GetMapping("/rooms/{roomId}/heat-load")
    public HeatLoadAnalysisDto heatLoadAnalysis(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID roomId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        requireLotAccess(auth, farmId, Role.FIELD_OPERATOR);
        return storageService.heatLoadAnalysis(farmId, roomId, date);
    }

    @PostMapping("/rooms/{roomId}/heat-load/run")
    @ResponseStatus(HttpStatus.CREATED)
    public ModuleRunRecorder.Outcome runHeatLoad(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID roomId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        Caller c = requireLotAccess(auth, farmId, Role.SUPERVISOR);
        return storageService.runToday(ColdHeatLoadModule.KEY, farmId, roomId, date, c.user());
    }

    @GetMapping("/rooms/{roomId}/storage")
    public ColdStorageAnalysisDto storageAnalysis(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID roomId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        requireLotAccess(auth, farmId, Role.FIELD_OPERATOR);
        return storageService.storageAnalysis(farmId, roomId, date);
    }

    @PostMapping("/rooms/{roomId}/storage/run")
    @ResponseStatus(HttpStatus.CREATED)
    public ModuleRunRecorder.Outcome runStorage(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID roomId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        Caller c = requireLotAccess(auth, farmId, Role.SUPERVISOR);
        return storageService.runToday(ColdStorageModule.KEY, farmId, roomId, date, c.user());
    }

    @GetMapping("/rooms/{roomId}/unit-cost")
    public ColdUnitCostAnalysisDto unitCostAnalysis(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID roomId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        Caller c = requireLotAccess(auth, farmId, Role.FIELD_OPERATOR);
        return storageService.unitCostAnalysis(farmId, roomId, date, c.role().atLeast(Role.MANAGER));
    }

    @PostMapping("/rooms/{roomId}/unit-cost/run")
    @ResponseStatus(HttpStatus.CREATED)
    public ModuleRunRecorder.Outcome runUnitCost(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID roomId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        Caller c = requireLotAccess(auth, farmId, Role.MANAGER);
        return storageService.runToday(ColdUnitCostModule.KEY, farmId, roomId, date, c.user());
    }
}
