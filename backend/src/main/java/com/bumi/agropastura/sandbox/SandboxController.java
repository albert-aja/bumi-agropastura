package com.bumi.agropastura.sandbox;

import com.bumi.agropastura.sandbox.SandboxDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * Dev-only interactive IoT sandbox endpoints. Disabled by default (bumi.sandbox.enabled=false) so
 * production deployments return 404 and docs/api/openapi.json remains unchanged.
 */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/sandbox")
@ConditionalOnProperty(name = "bumi.sandbox.enabled", havingValue = "true")
@RequiredArgsConstructor
public class SandboxController {

    private final FarmAccessGuard guard;
    private final SandboxService sandbox;

    @GetMapping("/catalog")
    public CatalogResponse catalog(Authentication auth, @PathVariable UUID farmId) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, Role.MANAGER, "sensors");
        return sandbox.catalog(farmId);
    }

    @PostMapping("/inject-telemetry")
    public InjectResponse injectTelemetry(Authentication auth, @PathVariable UUID farmId,
                                          @RequestBody InjectTelemetryRequest req) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, Role.MANAGER, "sensors");
        return sandbox.injectTelemetry(farmId, req);
    }

    @PostMapping("/inject-position")
    public InjectResponse injectPosition(Authentication auth, @PathVariable UUID farmId,
                                         @RequestBody InjectPositionRequest req) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, Role.MANAGER, "sensors");
        return sandbox.injectPosition(farmId, req);
    }

    @PostMapping("/evaluate")
    public ImpactSummary evaluate(Authentication auth, @PathVariable UUID farmId) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, Role.MANAGER, "sensors");
        return sandbox.evaluate(farmId);
    }
}

