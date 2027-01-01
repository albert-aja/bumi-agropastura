package com.bumi.agropastura.lineage;

import com.bumi.agropastura.lineage.LineageDtos.*;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/** Each link is gated by the module and farm scope of the cohorts it joins. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class CohortLineageController {

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final FarmMapper farms;
    private final CohortLineageService service;
    private final IdempotencyService idempotency;

    @GetMapping("/farms/{farmId}/lineage/{type}/{id}")
    public CohortLineageDto lineage(Authentication auth, @PathVariable UUID farmId, @PathVariable CohortType type,
                                    @PathVariable UUID id) {
        require(auth, farmId, type, Role.FIELD_OPERATOR);
        return service.lineage(farmId, type, id);
    }

    @PostMapping("/farms/{farmId}/lineage")
    @ResponseStatus(HttpStatus.CREATED)
    public LineageLinkDto link(Authentication auth, @PathVariable UUID farmId,
                               @RequestHeader(value = "Idempotency-Key", required = false) String key,
                               @Valid @RequestBody LineageLinkRequest req) {
        return write(auth, farmId, key, req, true, "POST /lineage");
    }

    @PostMapping("/farms/{farmId}/lineage/unlink")
    @ResponseStatus(HttpStatus.CREATED)
    public LineageLinkDto unlink(Authentication auth, @PathVariable UUID farmId,
                                 @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                 @Valid @RequestBody LineageLinkRequest req) {
        return write(auth, farmId, key, req, false, "POST /lineage/unlink");
    }

    private LineageLinkDto write(Authentication auth, UUID farmId, String key, LineageLinkRequest req,
                                 boolean link, String route) {
        UUID user = require(auth, farmId, req.childType(), Role.SUPERVISOR);
        require(auth, farmId, req.parentType(), Role.SUPERVISOR);
        if (key == null || key.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key header is required");
        }
        return idempotency.executeAtomic(farmId, user, route, key, req, 201,
                () -> service.record(farmId, user, req, link), LineageLinkDto.class);
    }

    private UUID require(Authentication auth, UUID farmId, CohortType type, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, min, type.scope);
        modules.requireEnabled(farms.selectById(farmId).getOrganizationId(), type.module);
        return user;
    }
}
