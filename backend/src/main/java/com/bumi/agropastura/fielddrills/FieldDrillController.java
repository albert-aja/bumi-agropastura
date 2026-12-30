package com.bumi.agropastura.fielddrills;

import com.bumi.agropastura.fielddrills.FieldDrillDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Farm-scoped opt-in Field Drill badge sharing endpoints (field_ops scope). */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/field-drills")
@RequiredArgsConstructor
public class FieldDrillController {

    private static final String SCOPE = "field_ops";

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final FieldDrillService drills;
    private final IdempotencyService idempotency;

    private UUID require(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, min, SCOPE);
        UUID orgId = guard.accessibleFarms(user).stream()
                .filter(f -> f.getId().equals(farmId)).findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"))
                .getOrganizationId();
        modules.requireEnabled(orgId, SCOPE);
        return user;
    }

    @PostMapping("/sharing")
    public MyDrillsDto setSharing(Authentication auth, @PathVariable UUID farmId,
                                  @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                  @Valid @RequestBody SharingRequest req) {
        UUID user = require(auth, farmId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, user, "POST /field-drills/sharing", key, req, 200,
                () -> drills.setSharing(farmId, user, req.enabled()), MyDrillsDto.class);
    }

    @PostMapping("/badges")
    public MyDrillsDto uploadBadges(Authentication auth, @PathVariable UUID farmId,
                                    @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                    @Valid @RequestBody BadgesRequest req) {
        UUID user = require(auth, farmId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, user, "POST /field-drills/badges", key, req, 200,
                () -> drills.upsertBadges(farmId, user, req.badges()), MyDrillsDto.class);
    }

    @GetMapping("/mine")
    public MyDrillsDto mine(Authentication auth, @PathVariable UUID farmId) {
        UUID user = require(auth, farmId, Role.FIELD_OPERATOR);
        return drills.mine(farmId, user);
    }

    @GetMapping("/readiness")
    public List<MemberReadinessDto> readiness(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId, Role.SUPERVISOR);
        return drills.readiness(farmId);
    }
}
