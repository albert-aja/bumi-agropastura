package com.bumi.agropastura.health;

import com.bumi.agropastura.health.HealthDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Farm-scoped pest scouting, vet visits, and audit evidence pack (advisory only, never diagnoses). */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/health")
@RequiredArgsConstructor
public class HealthController {

    private final FarmAccessGuard guard;
    private final HealthService health;
    private final IdempotencyService idempotency;

    @GetMapping("/scouting")
    public List<PestScoutingDto> listScouting(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID zoneId,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String severity) {
        guard.requireAnyScope(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, "crop", "compliance");
        return health.listScouting(farmId, from, to, zoneId, category, severity);
    }

    @PostMapping("/scouting")
    @ResponseStatus(HttpStatus.CREATED)
    public PestScoutingDto recordScouting(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody PestScoutingRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        Role min = req.correctsId() == null ? Role.FIELD_OPERATOR : Role.SUPERVISOR;
        Role role = guard.requireAnyScope(user, farmId, min, "crop", "compliance");
        return idempotency.executeAtomic(farmId, user, "POST /health/scouting", key, req, 201,
                () -> health.recordScouting(farmId, req, user, role.atLeast(Role.SUPERVISOR)),
                PestScoutingDto.class);
    }

    @GetMapping("/vet-visits")
    public List<VetVisitDto> listVetVisits(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID groupId) {
        Role role = guard.requireAnyScope(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR,
                "livestock", "compliance");
        return health.listVetVisits(farmId, from, to, groupId, role.atLeast(Role.SUPERVISOR));
    }

    @PostMapping("/vet-visits")
    @ResponseStatus(HttpStatus.CREATED)
    public VetVisitDto recordVetVisit(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody VetVisitRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireAnyScope(user, farmId, Role.SUPERVISOR, "livestock", "compliance");
        return idempotency.executeAtomic(farmId, user, "POST /health/vet-visits", key, req, 201,
                () -> health.recordVetVisit(farmId, req, user), VetVisitDto.class);
    }

    @GetMapping("/audit-pack")
    public AuditEvidencePackDto auditPack(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        guard.requireAnyScope(FarmAccessGuard.userId(auth), farmId, Role.MANAGER,
                "compliance", "crop", "livestock");
        return health.auditPack(farmId, from, to);
    }
}
