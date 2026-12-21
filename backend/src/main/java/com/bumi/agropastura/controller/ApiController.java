package com.bumi.agropastura.controller;

import com.bumi.agropastura.dto.ApiDtos.*;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.entity.WaterBalanceSnapshot;
import com.bumi.agropastura.platform.ZoneAttributeService;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/**
 * Thin REST layer, farm-scoped: /api/v1/farms/{farmId}/...
 * Every handler checks the caller's role on {farmId} FIRST, then verifies that any zone/alert/snapshot id
 * really belongs to that farm (resolved from the database, never from the request body).
 * There are deliberately no pump/valve/actuator endpoints: the system is advisory only.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ApiController {

    private final FarmAccessGuard guard;
    private final QueryService queries;
    private final InputService inputs;
    private final RunService runs;
    private final AlertService alertService;
    private final ZoneAttributeService zoneAttributes;

    // ---------------------------------------------------------------- reads

    @GetMapping("/farms")
    public List<FarmDto> farms(Authentication auth) {
        UUID user = FarmAccessGuard.userId(auth);
        return guard.accessibleFarms(user).stream()
                .map(f -> new FarmDto(f.getId(), f.getOrganizationId(), f.getCode(), f.getName(), f.getTimezone(),
                        guard.effectiveRole(user, f.getId()).map(Role::db).orElse("field_operator"),
                        f.getLatitude(), f.getLongitude(), f.getElevationM(), f.getUtmSrid()))
                .toList();
    }

    @GetMapping("/farms/{farmId}/zones")
    public List<ZoneSummaryDto> zones(Authentication auth, @PathVariable UUID farmId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        Farm farm = guard.accessibleFarms(FarmAccessGuard.userId(auth)).stream()
                .filter(f -> f.getId().equals(farmId)).findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        return queries.zoneSummaries(List.of(farm));
    }

    @GetMapping("/farms/{farmId}/zones/{zoneId}/snapshots")
    public List<SnapshotDto> zoneSnapshots(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID zoneId,
                                           @RequestParam(defaultValue = "30") int limit) {
        guard.requireZoneInFarm(FarmAccessGuard.userId(auth), farmId, zoneId, Role.FIELD_OPERATOR);
        return queries.zoneSnapshots(zoneId, limit);
    }

    @GetMapping("/farms/{farmId}/snapshots/{id}")
    public SnapshotDto snapshot(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        WaterBalanceSnapshot s = queries.snapshot(id);
        if (!farmId.equals(s.getFarmId())) throw new AccessDeniedException("access denied");
        return RunService.toDto(s);
    }

    @GetMapping("/farms/{farmId}/alerts")
    public List<AnomalyAlertDto> alerts(Authentication auth, @PathVariable UUID farmId,
                                        @RequestParam(required = false) UUID zoneId,
                                        @RequestParam(defaultValue = "false") boolean includeResolved) {
        UUID user = FarmAccessGuard.userId(auth);
        if (zoneId != null) guard.requireZoneInFarm(user, farmId, zoneId, Role.FIELD_OPERATOR);
        else guard.require(user, farmId, Role.FIELD_OPERATOR);
        return alertService.list(List.of(farmId), zoneId, includeResolved);
    }

    // ---------------------------------------------------------------- actual state (inputs)

    @PostMapping("/farms/{farmId}/readings")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto saveReading(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody ReadingRequest r) {
        UUID user = FarmAccessGuard.userId(auth);
        return new IdDto(inputs.saveReading(guard.requireZoneInFarm(user, farmId, r.zoneId(), Role.FIELD_OPERATOR), r, user));
    }

    @PostMapping("/farms/{farmId}/irrigation-events")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto saveEvent(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody IrrigationEventRequest r) {
        UUID user = FarmAccessGuard.userId(auth);
        return new IdDto(inputs.saveEvent(guard.requireZoneInFarm(user, farmId, r.zoneId(), Role.FIELD_OPERATOR), r, user));
    }

    @PostMapping("/farms/{farmId}/irrigation-plans")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto savePlan(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody IrrigationPlanRequest r) {
        UUID user = FarmAccessGuard.userId(auth);
        return new IdDto(inputs.savePlan(guard.requireZoneInFarm(user, farmId, r.zoneId(), Role.SUPERVISOR), r, user));
    }

    @PostMapping("/farms/{farmId}/storage-baselines")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto saveBaseline(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody StorageBaselineRequest r) {
        UUID user = FarmAccessGuard.userId(auth);
        return new IdDto(inputs.saveBaseline(guard.requireZoneInFarm(user, farmId, r.zoneId(), Role.SUPERVISOR), r, user));
    }

    // ---------------------------------------------------------------- calculated state

    /** Idempotency-Key is mandatory: a retry with the same key replays the original outcome. */
    @PostMapping("/farms/{farmId}/runs")
    public RunResultDto run(Authentication auth, @PathVariable UUID farmId,
                            @RequestHeader("Idempotency-Key") String idempotencyKey,
                            @Valid @RequestBody RunRequest r) {
        if (idempotencyKey.isBlank() || idempotencyKey.length() > 128)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key must be 1..128 chars");
        UUID user = FarmAccessGuard.userId(auth);
        return runs.run(guard.requireZoneInFarm(user, farmId, r.zoneId(), Role.SUPERVISOR), r.date(), idempotencyKey, user);
    }

    @PostMapping("/farms/{farmId}/alerts/{id}/acknowledge")
    public AnomalyAlertDto acknowledge(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                       @RequestBody(required = false) AlertActionRequest body) {
        return act(auth, farmId, id, "ACKNOWLEDGED", body);
    }

    @PostMapping("/farms/{farmId}/alerts/{id}/resolve")
    public AnomalyAlertDto resolve(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                   @RequestBody(required = false) AlertActionRequest body) {
        return act(auth, farmId, id, "RESOLVED", body);
    }

    private AnomalyAlertDto act(Authentication auth, UUID farmId, UUID id, String target, AlertActionRequest body) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.SUPERVISOR);
        AnomalyAlert a = alertService.get(id);
        if (!farmId.equals(a.getFarmId())) throw new AccessDeniedException("access denied");
        return alertService.transition(id, target, user, body == null ? null : body.reason());
    }

    @PostMapping("/farms/{farmId}/zone-attributes")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto addZoneAttribute(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody ZoneAttributeRequest r) {
        UUID user = FarmAccessGuard.userId(auth);
        return new IdDto(zoneAttributes.add(guard.requireZoneInFarm(user, farmId, r.zoneId(), Role.MANAGER), r, user));
    }

    @GetMapping("/farms/{farmId}/zones/{zoneId}/attributes")
    public List<ZoneAttributeDto> zoneAttributeVersions(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID zoneId) {
        guard.requireZoneInFarm(FarmAccessGuard.userId(auth), farmId, zoneId, Role.FIELD_OPERATOR);
        return zoneAttributes.list(zoneId);
    }

    @PostMapping("/farms/{farmId}/location")
    public void setFarmLocation(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody FarmLocationRequest r) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.MANAGER);
        zoneAttributes.updateLocation(farmId, r);
    }
}
