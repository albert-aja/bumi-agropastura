package com.bumi.agropastura.palm;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.palm.PalmHarvestDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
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

/** Oil palm harvest (panen) API. Scoped to farms with {@code crop_plantation} enabled. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class PalmHarvestController {

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final PalmHarvestService service;

    private UUID requireCrop(Authentication auth, UUID farmId, Role min, boolean write) {
        UUID user = FarmAccessGuard.userId(auth);
        if (write) {
            guard.requireScope(user, farmId, min, "crop");
        } else {
            guard.require(user, farmId, min);
        }
        Farm farm = farms.selectById(farmId);
        if (farm == null) {
            throw new AccessDeniedException("access denied");
        }
        modules.requireEnabled(farm.getOrganizationId(), "crop_plantation");
        return user;
    }

    @GetMapping("/farms/{farmId}/palm-harvest/blocks")
    public List<PalmBlockDto> blocks(Authentication auth, @PathVariable UUID farmId) {
        requireCrop(auth, farmId, Role.FIELD_OPERATOR, false);
        return service.blocks(farmId);
    }

    @PostMapping("/farms/{farmId}/palm-harvest/blocks/{blockId}/profile")
    public PalmBlockDto updateBlockProfile(
            Authentication auth,
            @PathVariable UUID farmId,
            @PathVariable UUID blockId,
            @Valid @RequestBody PalmBlockProfileRequest request) {
        requireCrop(auth, farmId, Role.SUPERVISOR, true);
        return service.updateBlockProfile(farmId, blockId, request);
    }

    @GetMapping("/farms/{farmId}/palm-harvest/entries")
    public List<PalmHarvestEntryDto> entries(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestParam(required = false) UUID blockId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "200") int limit) {
        requireCrop(auth, farmId, Role.FIELD_OPERATOR, false);
        return service.entries(farmId, blockId, from, to, limit);
    }

    @PostMapping("/farms/{farmId}/palm-harvest/entries")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto record(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody PalmHarvestRequest request) {
        UUID user = requireCrop(auth, farmId, Role.FIELD_OPERATOR, true);
        return service.record(farmId, request, user, idempotencyKey);
    }

    @GetMapping("/farms/{farmId}/palm-harvest/summary")
    public PalmHarvestSummaryDto summary(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        requireCrop(auth, farmId, Role.FIELD_OPERATOR, false);
        return service.summary(farmId, from, to);
    }
}
