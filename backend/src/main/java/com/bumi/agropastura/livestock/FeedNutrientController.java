package com.bumi.agropastura.livestock;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.livestock.FeedDtos.FeedNutrientSpecDto;
import com.bumi.agropastura.livestock.FeedDtos.FeedNutrientSpecRequest;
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

/** Feed ingredient nutrient table: supervisor and above, inventory or livestock scope. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/inventory/feed-nutrients")
@RequiredArgsConstructor
public class FeedNutrientController {

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final FeedNutrientService nutrients;
    private final IdempotencyService idempotency;

    private record Caller(UUID user, UUID organizationId) {}

    private Caller require(Authentication auth, UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireAnyScope(user, farmId, Role.SUPERVISOR, "inventory", "livestock");
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), "inventory");
        return new Caller(user, farm.getOrganizationId());
    }

    @GetMapping
    public List<FeedNutrientSpecDto> list(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId);
        return nutrients.latest(farmId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public FeedNutrientSpecDto add(Authentication auth, @PathVariable UUID farmId,
                                   @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                   @Valid @RequestBody FeedNutrientSpecRequest req) {
        Caller c = require(auth, farmId);
        return idempotency.executeAtomic(farmId, c.user(), "POST /inventory/feed-nutrients", key, req, 201,
                () -> nutrients.add(farmId, c.organizationId(), c.user(), req), FeedNutrientSpecDto.class);
    }
}
