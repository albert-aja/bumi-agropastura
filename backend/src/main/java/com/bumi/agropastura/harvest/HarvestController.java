package com.bumi.agropastura.harvest;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.harvest.HarvestDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Harvest reconciliation. Each handler checks role, the crop scope and the tenant module first. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class HarvestController {

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final HarvestSetupService setup;
    private final HarvestRecordService records;
    private final HarvestQueryService queries;
    private final HarvestReviewService reviews;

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

    @GetMapping("/farms/{farmId}/mills")
    public List<MillDto> mills(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return setup.mills(farmId);
    }

    @PostMapping("/farms/{farmId}/mills")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto addMill(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody MillRequest r) {
        UUID user = require(auth, farmId, Role.SUPERVISOR);
        return new IdDto(setup.addMill(farmId, r, user));
    }

    @GetMapping("/farms/{farmId}/bunch-weights")
    public List<BunchWeightDto> bunchWeights(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId, Role.SUPERVISOR);
        return setup.bunchWeights(farmId);
    }

    @PostMapping("/farms/{farmId}/bunch-weights")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto addBunchWeight(Authentication auth, @PathVariable UUID farmId,
                                @Valid @RequestBody BunchWeightRequest r) {
        UUID user = require(auth, farmId, Role.SUPERVISOR);
        guard.requireZoneInFarm(user, farmId, r.zoneId(), Role.SUPERVISOR);
        return new IdDto(setup.addBunchWeight(farmId, r, user));
    }

    @GetMapping("/farms/{farmId}/truck-loads")
    public org.springframework.http.ResponseEntity<?> truckLoads(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(defaultValue = "false") boolean open,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) Integer offset,
            @RequestParam(defaultValue = "false") boolean paged) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        var page = records.loadsPage(farmId, open,
                limit == null ? com.bumi.agropastura.dto.PageResponse.MAX_LIMIT : limit,
                offset == null ? 0 : offset);
        return com.bumi.agropastura.dto.PageResponse.respond(page, paged);
    }

    @PostMapping("/farms/{farmId}/truck-loads")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto addTruckLoad(Authentication auth, @PathVariable UUID farmId,
                              @Valid @RequestBody TruckLoadRequest r) {
        Role min = writer(r.correctsId());
        UUID user = require(auth, farmId, min);
        r.lines().forEach(line -> guard.requireZoneInFarm(user, farmId, line.zoneId(), min));
        return new IdDto(records.addLoad(farmId, r, user));
    }

    @PostMapping("/farms/{farmId}/mill-tickets")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto addMillTicket(Authentication auth, @PathVariable UUID farmId,
                               @Valid @RequestBody MillTicketRequest r) {
        UUID user = require(auth, farmId, writer(r.correctsId()));
        return new IdDto(records.addTicket(farmId, r, user));
    }

    /** Anyone in the field records; only a supervisor corrects or voids. */
    private static Role writer(UUID correctsId) {
        return correctsId == null ? Role.FIELD_OPERATOR : Role.SUPERVISOR;
    }

    @GetMapping("/farms/{farmId}/harvest-settings")
    public SettingsDto settings(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId, Role.SUPERVISOR);
        return setup.settings(farmId);
    }

    @PutMapping("/farms/{farmId}/harvest-settings")
    public SettingsDto setStartDate(Authentication auth, @PathVariable UUID farmId,
                                    @Valid @RequestBody SettingsRequest r) {
        UUID user = require(auth, farmId, Role.SUPERVISOR);
        return setup.setStartDate(farmId, r, user);
    }

    @GetMapping("/farms/{farmId}/harvest-reconciliation")
    public ReconciliationDto reconciliation(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate from,
            @RequestParam @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate to) {
        require(auth, farmId, Role.SUPERVISOR);
        return queries.reconciliation(farmId, from, to);
    }

    @GetMapping("/farms/{farmId}/harvest/write-offs")
    public List<HarvestWriteOffDto> writeOffs(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return reviews.writeOffs(farmId);
    }

    @GetMapping("/farms/{farmId}/truck-loads/{rootId}/history")
    public TripHistoryDto history(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID rootId) {
        require(auth, farmId, Role.SUPERVISOR);
        return queries.history(farmId, rootId);
    }
}
