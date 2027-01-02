package com.bumi.agropastura.iot;

import com.bumi.agropastura.dto.IotDtos.*;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Device registry, farm-scoped. Advisory only: no command or control endpoint exists here. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class DeviceController {

    private static final String WATER_IOT = "water_iot";

    private final FarmAccessGuard guard;
    private final DeviceService devices;
    private final DeviceHealthService health;
    private final FarmMapper farms;
    private final ModuleConfigService modules;

    private UUID requireWaterIot(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, min, "sensors");
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), WATER_IOT);
        return user;
    }

    @GetMapping("/farms/{farmId}/devices")
    public List<DeviceDto> list(Authentication auth, @PathVariable UUID farmId,
                                @RequestParam(required = false) OffsetDateTime updatedSince) {
        requireWaterIot(auth, farmId, Role.FIELD_OPERATOR);
        return devices.list(farmId, updatedSince);
    }

    @GetMapping("/farms/{farmId}/devices/health")
    public List<DeviceHealthDto> health(Authentication auth, @PathVariable UUID farmId) {
        requireWaterIot(auth, farmId, Role.FIELD_OPERATOR);
        return health.list(farmId);
    }

    @PostMapping("/farms/{farmId}/devices")
    @ResponseStatus(HttpStatus.CREATED)
    public DeviceCreatedDto create(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody DeviceCreateRequest r) {
        requireWaterIot(auth, farmId, Role.MANAGER);
        return devices.create(farmId, r);
    }

    @PostMapping("/farms/{farmId}/devices/{id}/rotate-key")
    public ApiKeyDto rotateKey(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        requireWaterIot(auth, farmId, Role.MANAGER);
        return devices.rotateKey(farmId, id);
    }

    @GetMapping("/farms/{farmId}/devices/{id}/attachments")
    public List<AttachmentHistoryDto> attachmentHistory(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        requireWaterIot(auth, farmId, Role.FIELD_OPERATOR);
        return devices.attachmentHistory(farmId, id);
    }

    @PostMapping("/farms/{farmId}/devices/{id}/attachments")
    @ResponseStatus(HttpStatus.CREATED)
    public AttachmentDto attach(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                @Valid @RequestBody AttachRequest r) {
        UUID user = requireWaterIot(auth, farmId, Role.MANAGER);
        if ("water_unit".equals(r.targetType())) {
            guard.requireScope(user, farmId, Role.MANAGER, "aquaculture");
            modules.requireEnabled(farms.selectById(farmId).getOrganizationId(), "aquaculture");
        }
        if ("biogas_digester".equals(r.targetType())) {
            guard.requireScope(user, farmId, Role.MANAGER, "livestock");
            modules.requireEnabled(farms.selectById(farmId).getOrganizationId(), "livestock");
        }
        return devices.attach(farmId, id, r);
    }

    @PatchMapping("/farms/{farmId}/devices/{id}/pin")
    public AttachmentDto updatePin(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                   @Valid @RequestBody PinUpdateRequest r) {
        requireWaterIot(auth, farmId, Role.MANAGER);
        return devices.updatePin(farmId, id, r);
    }

    @PostMapping("/farms/{farmId}/devices/{id}/retire")
    public void retire(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        requireWaterIot(auth, farmId, Role.MANAGER);
        devices.retire(farmId, id);
    }
}
