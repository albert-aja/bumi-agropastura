package com.bumi.agropastura.aquaculture;

import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaCohortDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaCohortRequest;
import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaHealthVisitDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaHealthVisitRequest;
import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaProfileDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaSettleResultDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaUnsettledFeedingsResponse;
import com.bumi.agropastura.aquaculture.AquacultureDtos.CohortEventDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaGrowthDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.CohortEventRequest;
import com.bumi.agropastura.aquaculture.AquacultureDtos.CohortPerformanceDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.CohortStatusRequest;
import com.bumi.agropastura.aquaculture.AquacultureDtos.MoveProfileRequest;
import com.bumi.agropastura.aquaculture.AquacultureDtos.PondPrepLogDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.PondPrepLogRequest;
import com.bumi.agropastura.aquaculture.AquacultureDtos.ProfileVersionRequest;
import com.bumi.agropastura.aquaculture.AquacultureDtos.WaterReadingDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.WaterReadingRequest;
import com.bumi.agropastura.aquaculture.AquacultureDtos.WaterUnitDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.WaterUnitRequest;
import com.bumi.agropastura.livestock.LivestockDtos.SettleRequest;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import com.bumi.agropastura.aquaculture.AquacultureDtos.PlannedHarvestRequest;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Aquaculture API. Needs the organization module, the farm scope and a role. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/aquaculture")
@RequiredArgsConstructor
public class AquacultureController {

    private static final String KEY = "aquaculture";

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final FarmMapper farms;
    private final AquacultureService service;
    private final AquaProfileService profileService;
    private final AquaFeedingService feedingService;
    private final CohortPerformanceService performanceService;
    private final AquaGrowthService growthService;
    private final AquaWaterQualityService waterQualityService;
    private final IdempotencyService idempotency;

    private UUID require(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, min, KEY);
        modules.requireEnabled(farms.selectById(farmId).getOrganizationId(), KEY);
        return user;
    }

    private static String requireKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Idempotency-Key header is required");
        }
        return key;
    }

    @GetMapping("/aqua-profiles")
    public List<AquaProfileDto> profiles(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return profileService.profiles(farmId);
    }

    @GetMapping("/aqua-profiles/{profileId}/versions")
    public List<AquaProfileDto> profileVersions(Authentication auth, @PathVariable UUID farmId,
                                                @PathVariable UUID profileId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return profileService.versions(farmId, profileId);
    }

    @PostMapping("/aqua-profiles/{profileId}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    public AquaProfileDto copyProfile(Authentication auth, @PathVariable UUID farmId,
                                      @PathVariable UUID profileId) {
        require(auth, farmId, Role.OWNER);
        return profileService.copy(farmId, profileId);
    }

    @PostMapping("/aqua-profiles/{profileId}/versions")
    @ResponseStatus(HttpStatus.CREATED)
    public AquaProfileDto addProfileVersion(Authentication auth, @PathVariable UUID farmId,
                                            @PathVariable UUID profileId,
                                            @Valid @RequestBody ProfileVersionRequest req) {
        require(auth, farmId, Role.OWNER);
        return profileService.addVersion(farmId, profileId, req);
    }

    @PatchMapping("/cohorts/{cohortId}/profile-version")
    public AquaCohortDto moveCohortProfile(Authentication auth, @PathVariable UUID farmId,
                                           @PathVariable UUID cohortId,
                                           @Valid @RequestBody MoveProfileRequest req) {
        UUID user = require(auth, farmId, Role.SUPERVISOR);
        return profileService.moveCohort(farmId, cohortId, req, user);
    }

    @GetMapping("/water-units")
    public List<WaterUnitDto> waterUnits(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return service.waterUnits(farmId);
    }

    @PostMapping("/water-units")
    @ResponseStatus(HttpStatus.CREATED)
    public WaterUnitDto createWaterUnit(Authentication auth, @PathVariable UUID farmId,
                                        @Valid @RequestBody WaterUnitRequest req) {
        require(auth, farmId, Role.SUPERVISOR);
        return service.createWaterUnit(farmId, req);
    }

    @GetMapping("/cohorts")
    public List<AquaCohortDto> cohorts(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return service.cohorts(farmId);
    }

    @PostMapping("/cohorts")
    @ResponseStatus(HttpStatus.CREATED)
    public AquaCohortDto createCohort(Authentication auth, @PathVariable UUID farmId,
                                      @Valid @RequestBody AquaCohortRequest req) {
        UUID user = require(auth, farmId, Role.SUPERVISOR);
        return service.createCohort(farmId, req, user);
    }

    @PatchMapping("/cohorts/{cohortId}/status")
    public AquaCohortDto changeStatus(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID cohortId,
                                      @Valid @RequestBody CohortStatusRequest req) {
        require(auth, farmId, Role.SUPERVISOR);
        return service.changeStatus(farmId, cohortId, req);
    }

    @PatchMapping("/cohorts/{cohortId}/planned-harvest")
    public AquaCohortDto setPlannedHarvest(Authentication auth, @PathVariable UUID farmId,
                                           @PathVariable UUID cohortId,
                                           @Valid @RequestBody PlannedHarvestRequest req) {
        require(auth, farmId, Role.SUPERVISOR);
        return service.setPlannedHarvest(farmId, cohortId, req);
    }

    @GetMapping("/water-units/{unitId}/water-quality")
    public List<WaterReadingDto> readings(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID unitId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return service.readings(farmId, unitId);
    }

    @PostMapping("/water-units/{unitId}/water-quality")
    @ResponseStatus(HttpStatus.CREATED)
    public WaterReadingDto addReading(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID unitId,
                                      @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                      @Valid @RequestBody WaterReadingRequest req) {
        UUID user = require(auth, farmId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, user, "POST /aquaculture/water-units/" + unitId + "/water-quality",
                requireKey(key), req, 201, () -> service.addReading(farmId, unitId, req, user), WaterReadingDto.class);
    }

    @GetMapping("/water-units/{unitId}/prep-logs")
    public List<PondPrepLogDto> pondPrepLogs(Authentication auth, @PathVariable UUID farmId,
                                             @PathVariable UUID unitId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return service.pondPrepLogs(farmId, unitId);
    }

    @PostMapping("/water-units/{unitId}/prep-logs")
    @ResponseStatus(HttpStatus.CREATED)
    public PondPrepLogDto addPondPrepLog(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID unitId,
                                         @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                         @Valid @RequestBody PondPrepLogRequest req) {
        UUID user = require(auth, farmId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, user, "POST /aquaculture/water-units/" + unitId + "/prep-logs",
                requireKey(key), req, 201, () -> service.addPondPrepLog(farmId, unitId, req, user),
                PondPrepLogDto.class);
    }

    @GetMapping("/water-units/{unitId}/health-visits")
    public List<AquaHealthVisitDto> healthVisits(Authentication auth, @PathVariable UUID farmId,
                                                 @PathVariable UUID unitId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return service.healthVisits(farmId, unitId);
    }

    @PostMapping("/water-units/{unitId}/health-visits")
    @ResponseStatus(HttpStatus.CREATED)
    public AquaHealthVisitDto addHealthVisit(Authentication auth, @PathVariable UUID farmId,
                                             @PathVariable UUID unitId,
                                             @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                             @Valid @RequestBody AquaHealthVisitRequest req) {
        UUID user = require(auth, farmId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, user, "POST /aquaculture/water-units/" + unitId + "/health-visits",
                requireKey(key), req, 201, () -> service.addHealthVisit(farmId, unitId, req, user),
                AquaHealthVisitDto.class);
    }

    @GetMapping("/water-units/{unitId}/water-quality/analysis")
    public com.bumi.agropastura.aquaculture.AquacultureDtos.WaterQualityAnalysisDto waterQualityAnalysis(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID unitId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return waterQualityService.analysis(farmId, unitId);
    }

    @PostMapping("/water-units/{unitId}/water-quality/run")
    @ResponseStatus(HttpStatus.CREATED)
    public com.bumi.agropastura.service.ModuleRunRecorder.Outcome runWaterQuality(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID unitId) {
        UUID user = require(auth, farmId, Role.SUPERVISOR);
        return waterQualityService.runToday(farmId, unitId, user);
    }

    @GetMapping("/cohorts/{cohortId}/events")
    public List<CohortEventDto> events(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID cohortId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return service.events(farmId, cohortId);
    }

    @GetMapping("/cohorts/{cohortId}/performance")
    public CohortPerformanceDto performance(Authentication auth, @PathVariable UUID farmId,
                                            @PathVariable UUID cohortId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return performanceService.performance(farmId, cohortId);
    }

    @GetMapping("/cohorts/{cohortId}/growth")
    public AquaGrowthDto growth(Authentication auth, @PathVariable UUID farmId,
                                @PathVariable UUID cohortId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return growthService.growth(farmId, cohortId);
    }

    @PostMapping("/cohorts/{cohortId}/events")
    @ResponseStatus(HttpStatus.CREATED)
    public CohortEventDto record(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID cohortId,
                                 @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                 @Valid @RequestBody CohortEventRequest req) {
        UUID user = require(auth, farmId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, user, "POST /aquaculture/cohorts/" + cohortId + "/events",
                requireKey(key), req, 201, () -> service.record(farmId, cohortId, req, user), CohortEventDto.class);
    }

    @GetMapping("/feedings/unsettled")
    public AquaUnsettledFeedingsResponse unsettledFeedings(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId, Role.SUPERVISOR);
        return feedingService.unsettled(farmId);
    }

    @PostMapping("/feedings/{eventId}/settle")
    public AquaSettleResultDto settleFeeding(Authentication auth, @PathVariable UUID farmId,
                                             @PathVariable UUID eventId,
                                             @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                             @Valid @RequestBody SettleRequest req) {
        UUID user = require(auth, farmId, Role.SUPERVISOR);
        UUID orgId = farms.selectById(farmId).getOrganizationId();
        return idempotency.executeAtomic(farmId, user, "POST /aquaculture/feedings/" + eventId + "/settle",
                requireKey(key), req, 200, () -> feedingService.settle(farmId, orgId, user, eventId, req),
                AquaSettleResultDto.class);
    }
}
