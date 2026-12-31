package com.bumi.agropastura.horticulture;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.horticulture.HorticultureDtos.*;
import com.bumi.agropastura.mapper.FarmMapper;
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

/** Farm-scoped garden and hydroponics API: growing media, short cycles, and nutrient readings. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/horticulture")
@RequiredArgsConstructor
public class HorticultureController {

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final HorticultureService horticulture;
    private final HydroSolutionService hydroSolution;
    private final IdempotencyService idempotency;

    private record Caller(UUID user, UUID organizationId) {}

    private Caller requireHort(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireRoleOrSpecialist(user, farmId, min, java.util.Set.of(Role.AGRONOMIST), "crop");
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), "horticulture_hydroponics");
        return new Caller(user, farm.getOrganizationId());
    }

    @GetMapping("/media")
    public List<GrowingMediumDto> listMedia(Authentication auth, @PathVariable UUID farmId) {
        Caller c = requireHort(auth, farmId, Role.FIELD_OPERATOR);
        return horticulture.listMedia(c.organizationId());
    }

    @PostMapping("/media")
    @ResponseStatus(HttpStatus.CREATED)
    public GrowingMediumDto createMedium(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody MediumCreateRequest req) {
        Caller c = requireHort(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, c.user(), "POST /horticulture/media", key, req, 201,
                () -> horticulture.createMedium(c.organizationId(), req), GrowingMediumDto.class);
    }

    @GetMapping("/cycles")
    public List<HortCycleDto> listCycles(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) UUID zoneId,
            @RequestParam(required = false) String status) {
        requireHort(auth, farmId, Role.FIELD_OPERATOR);
        return horticulture.listCycles(farmId, zoneId, status);
    }

    @PostMapping("/cycles")
    @ResponseStatus(HttpStatus.CREATED)
    public HortCycleDto createCycle(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody CycleCreateRequest req) {
        Caller c = requireHort(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /horticulture/cycles", key, req, 201,
                () -> horticulture.createCycle(farmId, c.organizationId(), req, c.user()), HortCycleDto.class);
    }

    @PatchMapping("/cycles/{cycleId}")
    public HortCycleDto updateCycle(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID cycleId,
            @Valid @RequestBody CycleUpdateRequest req) {
        requireHort(auth, farmId, Role.SUPERVISOR);
        return horticulture.updateCycle(farmId, cycleId, req);
    }

    @GetMapping("/readings")
    public List<NutrientReadingDto> listReadings(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) UUID zoneId,
            @RequestParam(required = false) UUID cycleId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        requireHort(auth, farmId, Role.FIELD_OPERATOR);
        return horticulture.listReadings(farmId, zoneId, cycleId, from, to);
    }

    @PostMapping("/readings")
    @ResponseStatus(HttpStatus.CREATED)
    public NutrientReadingDto recordReading(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody NutrientReadingRequest req) {
        Caller c = requireHort(auth, farmId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /horticulture/readings", key, req, 201,
                () -> horticulture.recordReading(farmId, req, c.user()), NutrientReadingDto.class);
    }

    @GetMapping("/summary")
    public HortSummaryDto summary(Authentication auth, @PathVariable UUID farmId) {
        requireHort(auth, farmId, Role.FIELD_OPERATOR);
        return horticulture.summary(farmId);
    }

    @GetMapping("/cycles/{cycleId}/solution-advice")
    public HydroSolutionAdviceDto solutionAdvice(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID cycleId) {
        requireHort(auth, farmId, Role.FIELD_OPERATOR);
        return hydroSolution.advice(farmId, cycleId);
    }

    @PostMapping("/cycles/{cycleId}/solution-advice/run")
    @ResponseStatus(HttpStatus.CREATED)
    public com.bumi.agropastura.service.ModuleRunRecorder.Outcome runSolutionAdvice(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID cycleId) {
        Caller c = requireHort(auth, farmId, Role.SUPERVISOR);
        return hydroSolution.runToday(farmId, cycleId, c.user());
    }
}
