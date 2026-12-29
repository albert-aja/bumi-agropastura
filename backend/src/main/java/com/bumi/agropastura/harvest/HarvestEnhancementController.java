package com.bumi.agropastura.harvest;

import com.bumi.agropastura.harvest.HarvestDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Oil palm harvest & mill delivery enhancement endpoints:
 * mill comparison, advisory bank settlement reconciliation (management record only),
 * filtered delivery CSV export, stale bunch-weight / overdue round advisories,
 * and per-block peat water-table logs.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class HarvestEnhancementController {

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final HarvestEnhancementService service;

    private UUID require(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, min, "crop");
        UUID org = guard.accessibleFarms(user).stream()
                .filter(f -> f.getId().equals(farmId)).findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"))
                .getOrganizationId();
        if (!modules.isEnabled(org, "crop_plantation")) {
            throw new AccessDeniedException("module not enabled: crop_plantation");
        }
        return user;
    }

    @GetMapping("/farms/{farmId}/harvest/mills/comparison")
    public List<MillComparisonDto> millComparison(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        require(auth, farmId, Role.SUPERVISOR);
        return service.millComparison(farmId, from, to);
    }

    @GetMapping("/farms/{farmId}/harvest/settlements")
    public List<SettlementMatchDto> settlements(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId, Role.MANAGER);
        return service.settlements(farmId);
    }

    @PostMapping("/farms/{farmId}/harvest/settlements")
    @ResponseStatus(HttpStatus.CREATED)
    public SettlementMatchDto recordSettlement(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody SettlementMatchRequest r) {
        UUID user = require(auth, farmId, Role.MANAGER);
        return service.recordSettlement(farmId, r, user, idempotencyKey);
    }

    @GetMapping("/farms/{farmId}/harvest/deliveries/export.csv")
    public ResponseEntity<String> exportDeliveriesCsv(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String millName,
            @RequestParam(required = false) UUID blockId) {
        require(auth, farmId, Role.SUPERVISOR);
        String csv = service.exportDeliveriesCsv(farmId, from, to, millName, blockId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"fruit-deliveries.csv\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv);
    }

    @GetMapping("/farms/{farmId}/harvest/advisories")
    public HarvestAdvisoriesDto advisories(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return service.advisories(farmId);
    }

    @GetMapping("/farms/{farmId}/blocks/{blockId}/peat-water-table")
    public List<PeatWaterTableDto> peatWaterTable(
            Authentication auth,
            @PathVariable UUID farmId,
            @PathVariable UUID blockId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return service.peatWaterTableLogs(farmId, blockId);
    }

    @PostMapping("/farms/{farmId}/blocks/{blockId}/peat-water-table")
    @ResponseStatus(HttpStatus.CREATED)
    public PeatWaterTableDto recordPeatWaterTable(
            Authentication auth,
            @PathVariable UUID farmId,
            @PathVariable UUID blockId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody PeatWaterTableRequest r) {
        UUID user = require(auth, farmId, Role.FIELD_OPERATOR);
        return service.recordPeatWaterTable(farmId, blockId, r, user, idempotencyKey);
    }
}
