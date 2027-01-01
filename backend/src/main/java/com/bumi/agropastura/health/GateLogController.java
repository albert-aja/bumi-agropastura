package com.bumi.agropastura.health;

import com.bumi.agropastura.dto.PageResponse;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.health.GateLogDtos.*;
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
import java.util.Set;
import java.util.UUID;

/** Farm gate and visitor log (record keeping only; no barrier control). */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/health")
@RequiredArgsConstructor
public class GateLogController {

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final GateLogService gateLogs;
    private final IdempotencyService idempotency;

    /** Anyone who works the farm may keep the gate, with the health module switched on. */
    private void requireGate(UUID user, UUID farmId) {
        guard.requireRoleOrSpecialist(user, farmId, Role.FIELD_OPERATOR, Set.of(),
                "crop", "livestock", "aquaculture", "field_ops");
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), "health_biosecurity");
    }

    @GetMapping("/gate-logs")
    public PageResponse<GateLogDto> listGateLogs(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String vehiclePlate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Boolean onSite,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) Integer offset) {
        requireGate(FarmAccessGuard.userId(auth), farmId);
        return gateLogs.list(farmId, category, vehiclePlate, from, to, onSite, limit, offset);
    }

    @PostMapping("/gate-logs")
    @ResponseStatus(HttpStatus.CREATED)
    public GateLogDto checkInAtGate(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody GateLogRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        requireGate(user, farmId);
        return idempotency.executeAtomic(farmId, user, "POST /health/gate-logs", key, req, 201,
                () -> gateLogs.checkIn(farmId, req, user), GateLogDto.class);
    }

    @PostMapping("/gate-logs/{logId}/check-out")
    @ResponseStatus(HttpStatus.CREATED)
    public GateLogDto checkOutAtGate(
            Authentication auth, @PathVariable UUID farmId,
            @PathVariable UUID logId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody GateCheckOutRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        requireGate(user, farmId);
        return idempotency.executeAtomic(farmId, user, "POST /health/gate-logs/" + logId + "/check-out", key, req, 201,
                () -> gateLogs.checkOut(farmId, logId, req, user), GateLogDto.class);
    }
}
