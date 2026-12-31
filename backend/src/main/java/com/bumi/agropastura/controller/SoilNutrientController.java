package com.bumi.agropastura.controller;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.dto.ApiDtos.SoilTestDto;
import com.bumi.agropastura.dto.ApiDtos.SoilTestRequest;
import com.bumi.agropastura.dto.NutrientDtos.NutrientBalanceDto;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import com.bumi.agropastura.service.NutrientService;
import com.bumi.agropastura.service.SoilTestService;
import jakarta.validation.Valid;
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

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Soil tests and the flora.npk@1 soil nutrient balance. Records and advice only, no control. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class SoilNutrientController {

    private static final String SCOPE = "crop";
    private static final String MODULE = "crop_plantation";

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final SoilTestService soilTests;
    private final NutrientService nutrients;
    private final com.bumi.agropastura.service.FloraAgronomyService agronomy;
    private final IdempotencyService idempotency;

    @PostMapping("/farms/{farmId}/soil-tests")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto addSoilTest(Authentication auth, @PathVariable UUID farmId,
                             @RequestHeader(value = "Idempotency-Key", required = false) String key,
                             @Valid @RequestBody SoilTestRequest r) {
        UUID user = FarmAccessGuard.userId(auth);
        Zone z = zone(user, farmId, r.zoneId(), Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, user, "POST /soil-tests", key, r, 201,
                () -> new IdDto(soilTests.add(z, r, user)), IdDto.class);
    }

    @GetMapping("/farms/{farmId}/zones/{zoneId}/soil-tests")
    public List<SoilTestDto> soilTests(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID zoneId) {
        zone(FarmAccessGuard.userId(auth), farmId, zoneId, Role.FIELD_OPERATOR);
        return soilTests.list(zoneId);
    }

    @GetMapping("/farms/{farmId}/zones/{zoneId}/nutrient-balance")
    public NutrientBalanceDto balance(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID zoneId) {
        return nutrients.balance(zone(FarmAccessGuard.userId(auth), farmId, zoneId, Role.FIELD_OPERATOR));
    }

    @GetMapping("/farms/{farmId}/zones/{zoneId}/agronomy")
    public com.bumi.agropastura.dto.FloraAgronomyDtos.ZoneAgronomyDto agronomy(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID zoneId) {
        return agronomy.summary(zone(FarmAccessGuard.userId(auth), farmId, zoneId, Role.FIELD_OPERATOR));
    }

    /** Role (or agronomist specialist) and crop scope on the farm, the zone on that farm, and the organization's crop module. */
    private Zone zone(UUID user, UUID farmId, UUID zoneId, Role min) {
        Zone zone = guard.requireRoleOrSpecialistZone(user, farmId, zoneId, min, Set.of(Role.AGRONOMIST), SCOPE);
        modules.requireEnabled(farms.selectById(farmId).getOrganizationId(), MODULE);
        return zone;
    }
}

