package com.bumi.agropastura.livestock;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.livestock.LivestockDtos.*;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** Supervisor endpoints for unsettled feedings & pairing herd stock issues. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/livestock/feedings")
@RequiredArgsConstructor
public class FeedingController {

    private static final String LIVESTOCK = "livestock";

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final FeedingService feeding;
    private final IdempotencyService idempotency;

    private record Caller(UUID user, UUID organizationId) {}

    private Caller requireLivestock(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, min, LIVESTOCK);
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), LIVESTOCK);
        return new Caller(user, farm.getOrganizationId());
    }

    @GetMapping("/unsettled")
    public UnsettledFeedingsResponse unsettled(Authentication auth, @PathVariable UUID farmId) {
        requireLivestock(auth, farmId, Role.SUPERVISOR);
        return feeding.unsettled(farmId);
    }

    @PostMapping("/{eventId}/settle")
    public FeedingDto settle(
            Authentication auth,
            @PathVariable UUID farmId,
            @PathVariable UUID eventId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody SettleRequest req) {
        Caller c = requireLivestock(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(),
                "POST /livestock/feedings/" + eventId + "/settle", key, req, 200,
                () -> feeding.settle(farmId, c.organizationId(), c.user(), eventId, req), FeedingDto.class);
    }
}
