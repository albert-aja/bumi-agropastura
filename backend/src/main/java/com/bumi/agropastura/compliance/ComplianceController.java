package com.bumi.agropastura.compliance;

import com.bumi.agropastura.compliance.ComplianceDtos.ComplianceConflictsResponseDto;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/** Farm-scoped read-only unified compliance conflict and hold register. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/compliance")
@RequiredArgsConstructor
public class ComplianceController {

    private final FarmAccessGuard guard;
    private final ComplianceService compliance;

    @GetMapping("/conflicts")
    public ComplianceConflictsResponseDto listConflicts(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset
    ) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.FIELD_OPERATOR);
        return compliance.listConflicts(farmId, guard.effectiveScopes(user, farmId), type, status, from, to, limit, offset);
    }
}
