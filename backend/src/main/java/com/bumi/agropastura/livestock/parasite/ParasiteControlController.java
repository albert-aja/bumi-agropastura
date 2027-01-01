package com.bumi.agropastura.livestock.parasite;

import com.bumi.agropastura.livestock.parasite.ParasiteControlDtos.*;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Livestock Parasite Control V1 (advisory only).
 * Supports interval schedules, due cues (with follow-up due + MoA rotation hints),
 * and append-only acknowledge/defer audit events.
 */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/livestock/parasite-control")
@RequiredArgsConstructor
public class ParasiteControlController {

    private static final String LIVESTOCK = "livestock";
    private static final Set<Role> VET_ONLY = Set.of(Role.VET);

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final ParasiteControlService service;
    private final IdempotencyService idempotency;

    private UUID authorize(Authentication auth, UUID farmId, Role minLadder) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireRoleOrSpecialist(user, farmId, minLadder, VET_ONLY, LIVESTOCK);
        modules.requireEnabled(farms.selectById(farmId).getOrganizationId(), LIVESTOCK);
        return user;
    }

    @GetMapping("/cues")
    public CueListDto listCues(Authentication auth, @PathVariable UUID farmId) {
        authorize(auth, farmId, Role.FIELD_OPERATOR);
        return service.evaluate(farmId);
    }

    @GetMapping("/schedules")
    public List<ScheduleDto> listSchedules(Authentication auth, @PathVariable UUID farmId) {
        authorize(auth, farmId, Role.FIELD_OPERATOR);
        return service.listSchedules(farmId);
    }

    @PostMapping("/schedules")
    @ResponseStatus(HttpStatus.CREATED)
    public ScheduleDto saveSchedule(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody ScheduleRequest req) {
        UUID user = authorize(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, user, "POST /livestock/parasite-control/schedules",
                key, req, 201, () -> service.saveSchedule(farmId, user, req), ScheduleDto.class);
    }

    @GetMapping("/events")
    public List<CueEventDto> listEvents(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestParam(required = false) UUID groupId) {
        authorize(auth, farmId, Role.FIELD_OPERATOR);
        return service.listCueEvents(farmId, groupId);
    }

    @PostMapping("/cues/acknowledge")
    @ResponseStatus(HttpStatus.CREATED)
    public CueEventDto acknowledge(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody CueEventRequest req) {
        UUID user = authorize(auth, farmId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, user, "POST /livestock/parasite-control/cues/acknowledge",
                key, req, 201, () -> service.recordAction(farmId, user, "acknowledge", req), CueEventDto.class);
    }

    @PostMapping("/cues/defer")
    @ResponseStatus(HttpStatus.CREATED)
    public CueEventDto defer(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody CueEventRequest req) {
        UUID user = authorize(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, user, "POST /livestock/parasite-control/cues/defer",
                key, req, 201, () -> service.recordAction(farmId, user, "defer", req), CueEventDto.class);
    }
}
