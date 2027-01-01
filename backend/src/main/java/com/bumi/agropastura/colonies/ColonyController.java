package com.bumi.agropastura.colonies;

import com.bumi.agropastura.colonies.ColonyDtos.*;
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

import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

@RestController
@RequestMapping("/api/v1/farms/{farmId}/colonies")
@RequiredArgsConstructor
public class ColonyController {

    private static final String LIVESTOCK = "livestock";

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final FarmMapper farms;
    private final ColonyService service;
    private final IdempotencyService idempotency;

    /** Hives of every colony-tracked herd. The period limits the honey only; it defaults to the year up to today. */
    @GetMapping
    public ColonyListDto list(Authentication auth, @PathVariable UUID farmId,
                              @RequestParam(required = false) LocalDate from,
                              @RequestParam(required = false) LocalDate to) {
        guard.requireRoleOrSpecialist(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, Set.of(Role.VET),
                LIVESTOCK);
        requireModule(farmId);
        return service.list(farmId, from, to);
    }

    @PostMapping("/{colonyId}/split")
    @ResponseStatus(HttpStatus.CREATED)
    public ColonyDto split(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID colonyId,
                           @RequestHeader(value = "Idempotency-Key", required = false) String key,
                           @Valid @RequestBody SplitRequest req) {
        UUID user = writer(auth, farmId, Role.SUPERVISOR);
        return once(farmId, user, "POST /colonies/split", key, colonyId, req,
                () -> service.split(farmId, colonyId, req, user), ColonyDto.class);
    }

    @PostMapping("/{colonyId}/inspections")
    @ResponseStatus(HttpStatus.CREATED)
    public InspectionDto inspect(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID colonyId,
                                 @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                 @Valid @RequestBody InspectionRequest req) {
        UUID user = writer(auth, farmId, Role.FIELD_OPERATOR);
        return once(farmId, user, "POST /colonies/inspections", key, colonyId, req,
                () -> service.inspect(farmId, colonyId, req, user), InspectionDto.class);
    }

    private UUID writer(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, min, LIVESTOCK);
        requireModule(farmId);
        return user;
    }

    private void requireModule(UUID farmId) {
        modules.requireEnabled(farms.selectById(farmId).getOrganizationId(), LIVESTOCK);
    }

    /** The hive is part of the payload, so one key cannot answer for two hives. */
    private <T> T once(UUID farmId, UUID user, String route, String key, UUID colonyId, Object req,
                       Supplier<T> action, Class<T> type) {
        if (key == null || key.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key header is required");
        }
        return idempotency.executeAtomic(farmId, user, route, key, Map.of("colonyId", colonyId, "request", req), 201,
                action, type);
    }
}
