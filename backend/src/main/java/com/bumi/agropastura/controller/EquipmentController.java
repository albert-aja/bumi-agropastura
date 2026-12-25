package com.bumi.agropastura.controller;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.dto.EquipmentDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.EquipmentService;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Mobile Phase 4: equipment and facility records. Advisory only: nothing here commands a machine. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class EquipmentController {

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final EquipmentService equipment;
    private final IdempotencyService idempotency;

    private UUID require(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, min, "equipment");
        modules.requireEnabled(guard.accessibleFarms(user).stream()
                .filter(f -> f.getId().equals(farmId)).findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"))
                .getOrganizationId(), "field_ops");
        return user;
    }

    @GetMapping("/farms/{farmId}/equipment")
    public List<EquipmentDto> list(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return equipment.list(farmId);
    }

    @PostMapping("/farms/{farmId}/equipment")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto create(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody EquipmentRequest r) {
        require(auth, farmId, Role.SUPERVISOR);
        return new IdDto(equipment.create(farmId, r));
    }

    @PostMapping("/farms/{farmId}/equipment/{id}/retire")
    public void retire(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        require(auth, farmId, Role.SUPERVISOR);
        equipment.retire(farmId, id);
    }

    @PostMapping("/farms/{farmId}/equipment/{id}/service-interval")
    public IdDto serviceInterval(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                 @RequestHeader("Idempotency-Key") String key,
                                 @Valid @RequestBody ServiceIntervalRequest r) {
        UUID user = require(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, user, "POST /equipment/" + id + "/service-interval", key, r,
                200, () -> new IdDto(equipment.setServiceInterval(farmId, id, r)), IdDto.class);
    }

    @GetMapping("/farms/{farmId}/equipment/{id}/logs")
    public List<LogDto> logs(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return equipment.logs(farmId, id);
    }

    @PostMapping("/farms/{farmId}/equipment/{id}/logs")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto log(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                     @Valid @RequestBody LogRequest r) {
        return new IdDto(equipment.log(farmId, id, r, require(auth, farmId, Role.FIELD_OPERATOR)));
    }
}
