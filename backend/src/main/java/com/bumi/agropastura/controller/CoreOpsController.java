package com.bumi.agropastura.controller;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.dto.CoreOpsDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.CropOpsService;
import com.bumi.agropastura.service.HerdEventService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Mobile Phase 3. Each handler checks role, domain scope and tenant module first. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class CoreOpsController {

    private static final Set<Role> VET_ONLY = Set.of(Role.VET);
    private static final Set<Role> AGRONOMIST_ONLY = Set.of(Role.AGRONOMIST);

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final CropOpsService crops;
    private final com.bumi.agropastura.service.CropTreatmentService treatments;
    private final com.bumi.agropastura.cropprotection.ResistanceRotationService rotation;
    private final HerdEventService livestock;
    private final com.bumi.agropastura.service.FaunaAnalyticsService fauna;
    private final com.bumi.agropastura.service.FaunaRationService rations;

    private UUID require(Authentication auth, UUID farmId, Role min, Set<Role> specialists, String scope, String... anyModule) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireRoleOrSpecialist(user, farmId, min, specialists, scope);
        UUID org = guard.accessibleFarms(user).stream()
                .filter(f -> f.getId().equals(farmId)).findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"))
                .getOrganizationId();
        for (String module : anyModule) {
            if (modules.isEnabled(org, module)) return user;
        }
        throw new AccessDeniedException("module not enabled: " + anyModule[0]);
    }

    private UUID require(Authentication auth, UUID farmId, Role min, String scope, String... anyModule) {
        return require(auth, farmId, min, Set.of(), scope, anyModule);
    }

    private UUID crop(Authentication auth, UUID farmId) {
        return require(auth, farmId, Role.FIELD_OPERATOR, AGRONOMIST_ONLY, "crop", "crop_plantation", "horticulture_hydroponics");
    }

    private UUID stock(Authentication auth, UUID farmId, Role min) {
        return require(auth, farmId, min, "livestock", "livestock");
    }

    private UUID stockReadOrVet(Authentication auth, UUID farmId) {
        return require(auth, farmId, Role.FIELD_OPERATOR, VET_ONLY, "livestock", "livestock");
    }

    private UUID quarantineAccess(Authentication auth, UUID farmId, Role min) {
        UUID user = require(auth, farmId, min, VET_ONLY, "livestock", "livestock");
        UUID org = guard.accessibleFarms(user).stream()
                .filter(f -> f.getId().equals(farmId)).findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"))
                .getOrganizationId();
        modules.requireEnabled(org, "health_biosecurity");
        return user;
    }

    // ---------------------------------------------------------------- crops
    @PostMapping("/farms/{farmId}/crop-observations")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto observe(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody ObservationRequest r) {
        UUID user = crop(auth, farmId);
        guard.requireRoleOrSpecialistZone(user, farmId, r.zoneId(), Role.FIELD_OPERATOR, AGRONOMIST_ONLY, "crop");
        return new IdDto(crops.observe(farmId, r, user));
    }

    @PostMapping("/farms/{farmId}/harvest-reports")
    @ResponseStatus(HttpStatus.CREATED)
    public com.bumi.agropastura.lots.LotDtos.HarvestWriteDto harvest(
            Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody HarvestRequest r,
            @RequestHeader(value = "X-Client-Platform", required = false) String clientPlatform) {
        // anyone in the field records; only a supervisor corrects or voids
        Role min = r.correctsId() == null ? Role.FIELD_OPERATOR : Role.SUPERVISOR;
        UUID user = require(auth, farmId, min, "crop", "crop_plantation", "horticulture_hydroponics");
        guard.requireZoneInFarm(user, farmId, r.zoneId(), min);
        return crops.harvestWithLot(farmId, r, user, "mobile".equalsIgnoreCase(clientPlatform));
    }

    @PostMapping("/farms/{farmId}/zones/{zoneId}/treatments")
    @ResponseStatus(HttpStatus.CREATED)
    public TreatmentDto treat(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID zoneId,
                              @RequestHeader(value = "Idempotency-Key", required = false) String key,
                              @Valid @RequestBody TreatmentRequest r) {
        UUID user = crop(auth, farmId);
        guard.requireRoleOrSpecialistZone(user, farmId, zoneId, Role.FIELD_OPERATOR, AGRONOMIST_ONLY, "crop");
        return treatments.record(farmId, zoneId, r, user, key);
    }

    @GetMapping("/farms/{farmId}/zones/{zoneId}/treatments")
    public TreatmentListDto treatments(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID zoneId) {
        UUID user = crop(auth, farmId);
        guard.requireRoleOrSpecialistZone(user, farmId, zoneId, Role.FIELD_OPERATOR, AGRONOMIST_ONLY, "crop");
        return treatments.list(farmId, zoneId);
    }

    @GetMapping("/farms/{farmId}/zones/{zoneId}/treatments/rotation-check")
    public com.bumi.agropastura.cropprotection.CropProtectionDtos.RotationCheckDto zoneRotationCheck(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID zoneId,
            @RequestParam(required = false) String modeOfActionGroup) {
        UUID user = crop(auth, farmId);
        guard.requireRoleOrSpecialistZone(user, farmId, zoneId, Role.FIELD_OPERATOR, AGRONOMIST_ONLY, "crop");
        return rotation.previewForZone(farmId, zoneId, modeOfActionGroup);
    }

    @GetMapping("/farms/{farmId}/crop-observations")
    public List<CropObservationDto> observations(Authentication auth, @PathVariable UUID farmId) {
        crop(auth, farmId);
        return crops.observations(farmId);
    }

    @GetMapping("/farms/{farmId}/harvest-reports")
    public org.springframework.http.ResponseEntity<?> harvests(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) Integer offset,
            @RequestParam(defaultValue = "false") boolean paged) {
        crop(auth, farmId);
        var page = crops.harvestsPage(farmId,
                limit == null ? com.bumi.agropastura.dto.PageResponse.MAX_LIMIT : limit,
                offset == null ? 0 : offset);
        return com.bumi.agropastura.dto.PageResponse.respond(page, paged);
    }

    @GetMapping("/farms/{farmId}/crop-stage-timeline")
    public List<CropStageTimelineDto> cropStageTimeline(Authentication auth, @PathVariable UUID farmId) {
        crop(auth, farmId);
        return crops.stageTimelines(farmId);
    }

    @PutMapping("/farms/{farmId}/crop-stage-durations")
    public void updateCropStageDuration(Authentication auth, @PathVariable UUID farmId,
                                        @Valid @RequestBody CropStageDurationRequest r) {
        UUID user = require(auth, farmId, Role.MANAGER, "crop", "crop_plantation", "horticulture_hydroponics");
        crops.setStageDuration(farmId, r.cropProfileVersionId(), r.stage(), r.durationDays(), user);
    }

    @GetMapping("/farms/{farmId}/irrigation-lines")
    public List<IrrigationLineDto> irrigationLines(Authentication auth, @PathVariable UUID farmId) {
        crop(auth, farmId);
        return crops.irrigationLines(farmId);
    }

    // ---------------------------------------------------------------- livestock
    @GetMapping("/farms/{farmId}/pens")
    public List<PenDto> pens(Authentication auth, @PathVariable UUID farmId) {
        stockReadOrVet(auth, farmId);
        return livestock.pens(farmId);
    }

    @PostMapping("/farms/{farmId}/pens")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createPen(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody PenRequest r) {
        stock(auth, farmId, Role.SUPERVISOR);
        return new IdDto(livestock.createPen(farmId, r));
    }

    @PatchMapping("/farms/{farmId}/pens/{penId}")
    public void setPenArea(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID penId,
                           @Valid @RequestBody PenAreaRequest r) {
        stock(auth, farmId, Role.SUPERVISOR);
        livestock.setPenArea(farmId, penId, r.areaM2());
    }

    @GetMapping("/farms/{farmId}/pens/analytics")
    public List<PenAnalyticsDto> penAnalytics(Authentication auth, @PathVariable UUID farmId) {
        stock(auth, farmId, Role.FIELD_OPERATOR);
        return fauna.analytics(farmId);
    }

    @GetMapping("/farms/{farmId}/animal-groups")
    public List<GroupDto> groups(Authentication auth, @PathVariable UUID farmId) {
        stockReadOrVet(auth, farmId);
        return livestock.groups(farmId);
    }

    @GetMapping("/farms/{farmId}/animal-groups/analytics")
    public List<GroupAnalyticsDto> groupAnalytics(Authentication auth, @PathVariable UUID farmId) {
        stock(auth, farmId, Role.FIELD_OPERATOR);
        return rations.analytics(farmId);
    }

    @PostMapping("/farms/{farmId}/animal-groups")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createGroup(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody GroupRequest r) {
        stock(auth, farmId, Role.SUPERVISOR);
        return new IdDto(livestock.createGroup(farmId, r));
    }

    @PatchMapping("/farms/{farmId}/livestock/groups/{groupId}/placement")
    public GroupDto setPlacement(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID groupId,
                                 @Valid @RequestBody GroupPlacementRequest r) {
        stock(auth, farmId, Role.SUPERVISOR);
        return livestock.setPlacement(farmId, groupId, r);
    }

    @PatchMapping("/farms/{farmId}/animal-groups/{id}/dates")
    public void updateGroupDates(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                 @Valid @RequestBody GroupDatesRequest r) {
        stock(auth, farmId, Role.SUPERVISOR);
        livestock.updateGroupDates(farmId, id, r);
    }

    @GetMapping("/farms/{farmId}/animal-groups/{id}/events")
    public List<LivestockEventDto> events(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        stockReadOrVet(auth, farmId);
        return livestock.events(farmId, id);
    }

    @GetMapping("/farms/{farmId}/animal-groups/{id}/treatments/rotation-check")
    public com.bumi.agropastura.cropprotection.CropProtectionDtos.RotationCheckDto herdRotationCheck(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
            @RequestParam(required = false) String modeOfActionGroup) {
        stockReadOrVet(auth, farmId);
        return rotation.previewForHerd(farmId, id, modeOfActionGroup);
    }

    @GetMapping("/farms/{farmId}/animal-groups/{id}/quarantine")
    public List<QuarantineHoldDto> holds(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        quarantineAccess(auth, farmId, Role.FIELD_OPERATOR);
        return livestock.holds(farmId, id);
    }

    @PostMapping("/farms/{farmId}/animal-groups/{id}/events")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto event(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                       @Valid @RequestBody LivestockEventRequest r) {
        return new IdDto(livestock.record(farmId, id, r, stock(auth, farmId, Role.FIELD_OPERATOR)));
    }

    @PostMapping("/farms/{farmId}/animal-groups/{id}/quarantine")
    public void quarantine(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                           @Valid @RequestBody QuarantineRequest r) {
        livestock.quarantine(farmId, id, r, quarantineAccess(auth, farmId, Role.SUPERVISOR));
    }

    @PostMapping("/farms/{farmId}/animal-groups/{id}/quarantine/release")
    public void release(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                        @Valid @RequestBody ReleaseRequest r) {
        livestock.release(farmId, id, r, quarantineAccess(auth, farmId, Role.SUPERVISOR));
    }
}
