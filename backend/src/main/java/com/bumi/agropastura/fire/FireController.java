package com.bumi.agropastura.fire;

import com.bumi.agropastura.fire.FireDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/farms/{farmId}/fire")
@RequiredArgsConstructor
public class FireController {

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final PatrolService patrols;
    private final FireQueryService query;
    private final FireSettingsService settings;

    private record Caller(UUID user, Role role) {
    }

    private Caller caller(Authentication auth, UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.FIELD_OPERATOR, "field_ops");
        UUID org = guard.accessibleFarms(user).stream()
                .filter(f -> f.getId().equals(farmId)).findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"))
                .getOrganizationId();
        modules.requireEnabled(org, "field_ops");
        return new Caller(user, guard.effectiveRole(user, farmId).orElse(Role.FIELD_OPERATOR));
    }

    @GetMapping("/summary")
    public FireSummaryDto summary(Authentication auth, @PathVariable UUID farmId) {
        caller(auth, farmId);
        return query.summary(farmId);
    }

    @GetMapping("/settings")
    public FireSettingsDto settings(Authentication auth, @PathVariable UUID farmId) {
        return settings.get(farmId, caller(auth, farmId).user());
    }

    /** Applies to every farm of the organization, so only an organization owner or manager may change it. */
    @PutMapping("/settings")
    public FireSettingsDto saveSettings(Authentication auth, @PathVariable UUID farmId,
                                        @RequestBody UpdateFireSettingsRequest r) {
        return settings.save(farmId, caller(auth, farmId).user(), r);
    }

    @GetMapping("/patrols")
    public List<PatrolDto> patrols(Authentication auth, @PathVariable UUID farmId,
                                   @RequestParam(defaultValue = "50") int limit) {
        caller(auth, farmId);
        return query.patrols(farmId, limit);
    }

    @GetMapping("/patrols/{id}")
    public PatrolDetailDto patrol(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        caller(auth, farmId);
        return query.patrol(farmId, id);
    }

    @PostMapping("/patrols")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void start(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody StartPatrolRequest r) {
        patrols.start(farmId, r, caller(auth, farmId).user());
    }

    @PostMapping("/patrols/{id}/stops")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void stop(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                     @Valid @RequestBody StopRequest r) {
        Caller c = caller(auth, farmId);
        patrols.addStop(farmId, id, r, c.user(), c.role());
    }

    @PostMapping("/patrols/{id}/finish")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void finish(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                       @Valid @RequestBody FinishRequest r) {
        Caller c = caller(auth, farmId);
        patrols.finish(farmId, id, r, c.user(), c.role());
    }
}
