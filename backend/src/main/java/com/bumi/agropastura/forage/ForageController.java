package com.bumi.agropastura.forage;

import com.bumi.agropastura.forage.ForageDtos.*;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/farms/{farmId}/forage")
@RequiredArgsConstructor
public class ForageController {

    private static final String LIVESTOCK = "livestock";

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final FarmMapper farms;
    private final ForageService service;
    private final IdempotencyService idempotency;

    @GetMapping("/budget")
    public List<ForageBudgetDto> budget(Authentication auth, @PathVariable UUID farmId,
                                        @RequestParam(required = false)
                                        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        guard.requireRoleOrSpecialist(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, Set.of(Role.VET), LIVESTOCK);
        modules.requireEnabled(farms.selectById(farmId).getOrganizationId(), LIVESTOCK);
        return service.budget(farmId, asOf);
    }

    @GetMapping("/measurements")
    public List<MeasurementDto> measurements(Authentication auth, @PathVariable UUID farmId,
                                             @RequestParam(required = false) UUID blockId) {
        guard.requireRoleOrSpecialist(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, Set.of(Role.VET), LIVESTOCK);
        modules.requireEnabled(farms.selectById(farmId).getOrganizationId(), LIVESTOCK);
        return service.measurements(farmId, blockId);
    }

    @PostMapping("/measurements")
    @ResponseStatus(HttpStatus.CREATED)
    public MeasurementDto measure(Authentication auth, @PathVariable UUID farmId,
                                  @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                  @Valid @RequestBody MeasurementRequest req) {
        UUID user = require(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, user, "POST /forage/measurements", required(key), req, 201,
                () -> service.measure(farmId, user, req), MeasurementDto.class);
    }

    @PostMapping("/needs")
    @ResponseStatus(HttpStatus.CREATED)
    public NeedDto setNeed(Authentication auth, @PathVariable UUID farmId,
                           @RequestHeader(value = "Idempotency-Key", required = false) String key,
                           @Valid @RequestBody NeedRequest req) {
        UUID user = require(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, user, "POST /forage/needs", required(key), req, 201,
                () -> service.setNeed(farmId, user, req), NeedDto.class);
    }

    @PutMapping("/paddocks/{blockId}/min-residual")
    public MinResidualDto setMinResidual(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID blockId,
                                         @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                         @Valid @RequestBody MinResidualRequest req) {
        UUID user = require(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, user, "PUT /forage/paddocks/" + blockId + "/min-residual",
                required(key), req, 200, () -> service.setMinResidual(farmId, blockId, req), MinResidualDto.class);
    }

    private static String required(String key) {
        if (key == null || key.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key header is required");
        }
        return key;
    }

    private UUID require(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, min, LIVESTOCK);
        modules.requireEnabled(farms.selectById(farmId).getOrganizationId(), LIVESTOCK);
        return user;
    }
}
