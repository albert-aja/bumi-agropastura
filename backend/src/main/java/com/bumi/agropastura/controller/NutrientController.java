package com.bumi.agropastura.controller;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.dto.ApiDtos.SoilTestDto;
import com.bumi.agropastura.dto.ApiDtos.SoilTestRequest;
import com.bumi.agropastura.dto.NutrientDtos.NutrientApplicationDto;
import com.bumi.agropastura.dto.NutrientDtos.NutrientApplicationRequest;
import com.bumi.agropastura.dto.NutrientDtos.NutrientBalanceDto;
import com.bumi.agropastura.dto.NutrientDtos.VoidRequest;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Soil tests, mineral applications and the soil nutrient balance. Records and advice only, no control. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class NutrientController {

    private static final String SCOPE = "crop";
    private static final String MODULE = "crop_plantation";

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final SoilTestService soilTests;
    private final NutrientService nutrients;
    private final IdempotencyService idempotency;

    @PostMapping("/farms/{farmId}/soil-tests")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto addSoilTest(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody SoilTestRequest r) {
        UUID user = FarmAccessGuard.userId(auth);
        return new IdDto(soilTests.add(zone(user, farmId, r.zoneId(), Role.SUPERVISOR), r, user));
    }

    @GetMapping("/farms/{farmId}/zones/{zoneId}/soil-tests")
    public List<SoilTestDto> soilTests(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID zoneId) {
        zone(FarmAccessGuard.userId(auth), farmId, zoneId, Role.FIELD_OPERATOR);
        return soilTests.list(zoneId);
    }

    @PostMapping("/farms/{farmId}/zones/{zoneId}/nutrient-applications")
    @ResponseStatus(HttpStatus.CREATED)
    public NutrientApplicationDto apply(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID zoneId,
                                        @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                        @Valid @RequestBody NutrientApplicationRequest r) {
        UUID user = FarmAccessGuard.userId(auth);
        Zone zone = zone(user, farmId, zoneId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, user, "POST /zones/" + zoneId + "/nutrient-applications", key, r, 201,
                () -> nutrients.apply(zone, r, user), NutrientApplicationDto.class);
    }

    @PostMapping("/farms/{farmId}/zones/{zoneId}/nutrient-applications/{id}/void")
    public NutrientApplicationDto voidApplication(Authentication auth, @PathVariable UUID farmId,
                                                  @PathVariable UUID zoneId, @PathVariable UUID id,
                                                  @Valid @RequestBody VoidRequest r) {
        UUID user = FarmAccessGuard.userId(auth);
        return nutrients.voidApplication(zone(user, farmId, zoneId, Role.SUPERVISOR), id, r.reason(), user);
    }

    @GetMapping("/farms/{farmId}/zones/{zoneId}/nutrient-applications")
    public List<NutrientApplicationDto> applications(Authentication auth, @PathVariable UUID farmId,
                                                     @PathVariable UUID zoneId,
                                                     @RequestParam(defaultValue = "false") boolean includeVoided) {
        zone(FarmAccessGuard.userId(auth), farmId, zoneId, Role.FIELD_OPERATOR);
        return nutrients.list(zoneId, includeVoided);
    }

    @GetMapping("/farms/{farmId}/zones/{zoneId}/nutrient-balance")
    public NutrientBalanceDto balance(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID zoneId) {
        return nutrients.balance(zone(FarmAccessGuard.userId(auth), farmId, zoneId, Role.FIELD_OPERATOR));
    }

    /** Role and crop scope on the farm, the zone on that farm, and the organization's crop module. */
    private Zone zone(UUID user, UUID farmId, UUID zoneId, Role min) {
        guard.requireScope(user, farmId, min, SCOPE);
        Zone zone = guard.requireZoneInFarm(user, farmId, zoneId, min);
        modules.requireEnabled(farms.selectById(farmId).getOrganizationId(), MODULE);
        return zone;
    }
}
