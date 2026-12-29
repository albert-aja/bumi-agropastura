package com.bumi.agropastura.livestock;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.livestock.FeedDtos.FeedMillMixRequest;
import com.bumi.agropastura.livestock.FeedDtos.FeedMillRunDto;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.service.IdempotencyService;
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

/** Feed-mill mixing. Touches livestock, inventory and post-production, so all three modules must be on. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/livestock/feed-mill")
@RequiredArgsConstructor
public class FeedMillController {

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final FeedMillService mill;
    private final IdempotencyService idempotency;

    private record Caller(UUID user, UUID organizationId) {}

    private Caller require(Authentication auth, UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.SUPERVISOR, "livestock");
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        for (String module : List.of("livestock", "inventory", "post_production")) {
            modules.requireEnabled(farm.getOrganizationId(), module);
        }
        return new Caller(user, farm.getOrganizationId());
    }

    @GetMapping("/runs")
    public List<FeedMillRunDto> runs(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId);
        return mill.runs(farmId);
    }

    @PostMapping("/mix")
    @ResponseStatus(HttpStatus.CREATED)
    public FeedMillRunDto mix(Authentication auth, @PathVariable UUID farmId,
                              @RequestHeader(value = "Idempotency-Key", required = false) String key,
                              @Valid @RequestBody FeedMillMixRequest req) {
        Caller c = require(auth, farmId);
        return idempotency.executeAtomic(farmId, c.user(), "POST /livestock/feed-mill/mix", key, req, 201,
                () -> mill.mix(farmId, c.organizationId(), c.user(), req), FeedMillRunDto.class);
    }
}
