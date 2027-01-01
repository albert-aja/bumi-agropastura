package com.bumi.agropastura.backuppower;

import com.bumi.agropastura.backuppower.BackupPowerDtos.*;
import com.bumi.agropastura.dto.ApiDtos.IdDto;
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

/**
 * Backup-power readiness, critical-asset links, and load-transfer drills.
 * Record-only and advisory-only: zero switching, relay, breaker, or start/stop routes.
 */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/backup-power")
@RequiredArgsConstructor
public class BackupPowerController {

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final BackupPowerService service;
    private final IdempotencyService idempotency;

    private record Caller(UUID user, UUID orgId, Role role) {
    }

    private Caller require(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        Role role = guard.requireScope(user, farmId, min, "equipment");
        UUID orgId = guard.accessibleFarms(user).stream()
                .filter(f -> f.getId().equals(farmId)).findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"))
                .getOrganizationId();
        modules.requireEnabled(orgId, "field_ops");
        return new Caller(user, orgId, role);
    }

    @GetMapping("/overview")
    public BackupPowerOverviewDto overview(Authentication auth, @PathVariable UUID farmId) {
        Caller c = require(auth, farmId, Role.FIELD_OPERATOR);
        return service.overview(farmId, c.orgId());
    }

    @GetMapping("/generators/{equipmentId}/spec-versions")
    public List<GeneratorSpecDto> specVersions(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID equipmentId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return service.specVersions(farmId, equipmentId);
    }

    @PostMapping("/generators/{equipmentId}/spec-versions")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto addSpecVersion(
            Authentication auth,
            @PathVariable UUID farmId,
            @PathVariable UUID equipmentId,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody GeneratorSpecRequest req) {
        Caller c = require(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(
                farmId, c.user(), "POST /backup-power/generators/" + equipmentId + "/spec-versions",
                key, req, 201,
                () -> new IdDto(service.addSpecVersion(farmId, c.orgId(), equipmentId, req, c.user())),
                IdDto.class);
    }

    @PostMapping("/links")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto linkAsset(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody GeneratorAssetLinkRequest req) {
        Caller c = require(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(
                farmId, c.user(), "POST /backup-power/links",
                key, req, 201,
                () -> new IdDto(service.linkAsset(farmId, req, c.user())),
                IdDto.class);
    }

    @PostMapping("/links/{linkId}/unlink")
    public void unlinkAsset(
            Authentication auth,
            @PathVariable UUID farmId,
            @PathVariable UUID linkId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        Caller c = require(auth, farmId, Role.SUPERVISOR);
        if (key != null && !key.isBlank()) {
            idempotency.executeAtomic(
                    farmId, c.user(), "POST /backup-power/links/" + linkId + "/unlink",
                    key, linkId, 200,
                    () -> {
                        service.unlinkAsset(farmId, linkId, c.user());
                        return new IdDto(linkId);
                    },
                    IdDto.class);
        } else {
            service.unlinkAsset(farmId, linkId, c.user());
        }
    }

    @GetMapping("/drills")
    public List<TransferDrillDto> listDrills(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestParam(required = false) UUID generatorId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return service.listDrills(farmId, generatorId);
    }

    @PostMapping("/drills")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto logDrill(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody TransferDrillRequest req) {
        Caller c = require(auth, farmId, Role.FIELD_OPERATOR);
        if (key != null && !key.isBlank()) {
            return idempotency.executeAtomic(
                    farmId, c.user(), "POST /backup-power/drills",
                    key, req, 201,
                    () -> new IdDto(service.logDrill(farmId, req, c.user())),
                    IdDto.class);
        }
        return new IdDto(service.logDrill(farmId, req, c.user()));
    }
}
