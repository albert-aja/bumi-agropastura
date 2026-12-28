package com.bumi.agropastura.audit;

import com.bumi.agropastura.audit.AuditLogDtos.AuditLogPageDto;
import com.bumi.agropastura.audit.AuditLogDtos.ZoneDiagnosticsDto;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.UUID;

/** Read-only audit log (manager+) and zone diagnostic results (water scope). */
@RestController
@RequestMapping("/api/v1/farms/{farmId}")
@RequiredArgsConstructor
public class AuditLogController {

    private final FarmAccessGuard guard;
    private final AuditLogService audit;

    @GetMapping("/audit-log")
    public AuditLogPageDto auditLog(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID actorId,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) String action,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.MANAGER);
        return audit.list(farmId, from, to, actorId, entityType, action, limit, offset);
    }

    @GetMapping("/zones/{zoneId}/diagnostics")
    public ZoneDiagnosticsDto zoneDiagnostics(
            Authentication auth,
            @PathVariable UUID farmId,
            @PathVariable UUID zoneId) {
        UUID userId = FarmAccessGuard.userId(auth);
        guard.requireScope(userId, farmId, Role.FIELD_OPERATOR, "water");
        guard.requireZoneInFarm(userId, farmId, zoneId, Role.FIELD_OPERATOR);
        return audit.zoneDiagnostics(farmId, zoneId);
    }
}
