package com.bumi.agropastura.harvest;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.harvest.HarvestDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.UUID;

/** Fresh fruit bunch delivery pricing & expected pay. Supervisor+ with crop AND commerce scopes. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class DeliveryController {

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final DeliveryService service;

    private UUID requireCommerceCrop(Authentication auth, UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.SUPERVISOR, "crop");
        guard.requireScope(user, farmId, Role.SUPERVISOR, "commerce");
        UUID org = guard.accessibleFarms(user).stream()
                .filter(f -> f.getId().equals(farmId)).findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"))
                .getOrganizationId();
        if (!modules.isEnabled(org, "crop_plantation")) {
            throw new AccessDeniedException("module not enabled: crop_plantation");
        }
        return user;
    }

    @GetMapping("/farms/{farmId}/fruit-deliveries")
    public DeliveriesDto deliveries(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        requireCommerceCrop(auth, farmId);
        return service.deliveries(farmId, from, to);
    }

    @PostMapping("/farms/{farmId}/ticket-prices")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto addPrice(
            Authentication auth,
            @PathVariable UUID farmId,
            @Valid @RequestBody TicketPriceRequest r) {
        UUID user = requireCommerceCrop(auth, farmId);
        return new IdDto(service.addPrice(farmId, r, user));
    }
}
