package com.bumi.agropastura.strata;

import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import com.bumi.agropastura.strata.StrataDtos.LayerDto;
import com.bumi.agropastura.strata.StrataDtos.LayerRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/farms/{farmId}/zones/{zoneId}/layers")
@RequiredArgsConstructor
public class StrataController {

    private static final String MODULE = "field_ops";
    private static final String SCOPE = "crop";

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final FarmMapper farms;
    private final StrataService service;
    private final IdempotencyService idempotency;

    @GetMapping
    public List<LayerDto> list(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID zoneId) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, SCOPE);
        requireModule(farmId);
        return service.list(farmId, zoneId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public LayerDto plantLayer(
            Authentication auth,
            @PathVariable UUID farmId,
            @PathVariable UUID zoneId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody LayerRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.MANAGER, SCOPE);
        requireModule(farmId);
        if (key == null || key.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key header is required");
        }
        return idempotency.executeAtomic(
                farmId, user, "POST /zones/layers", key,
                Map.of("zoneId", zoneId, "request", req), 201,
                () -> service.plantLayer(farmId, zoneId, req, user),
                LayerDto.class);
    }

    private void requireModule(UUID farmId) {
        modules.requireEnabled(farms.selectById(farmId).getOrganizationId(), MODULE);
    }
}
