package com.bumi.agropastura.company;

import com.bumi.agropastura.company.CompanyAnalyticsDtos.*;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Farm- & org-scoped H6 Whole Company analytics API (Slices 17-20).
 * No actuator words in route paths. Advisory & cost-management only.
 */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/company")
@RequiredArgsConstructor
public class CompanyAnalyticsController {

    private static final String[] MANAGER_SCOPES = {"crop", "livestock", "inventory", "equipment", "field_ops", "commerce"};
    private static final String[] MACHINE_SCOPES = {"equipment", "field_ops", "crop", "livestock"};

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final CompanyAnalyticsService service;

    @GetMapping("/season-comparison")
    public SeasonComparisonDto seasonComparison(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate aFrom,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate aTo,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate bFrom,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate bTo) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireAnyScope(user, farmId, Role.MANAGER, MANAGER_SCOPES);
        Farm farm = requireFarm(farmId);
        modules.requireEnabled(farm.getOrganizationId(), "ag_business");
        List<Farm> scope = guard.isOrganizationManager(user, farmId)
                ? guard.accessibleFarmsInSameOrganization(user, farmId)
                : List.of(farm);
        return service.seasonComparison(farm.getOrganizationId(), scope, aFrom, aTo, bFrom, bTo);
    }

    @PostMapping("/what-if")
    public WhatIfResultDto whatIf(
            Authentication auth,
            @PathVariable UUID farmId,
            @Valid @RequestBody WhatIfRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireAnyScope(user, farmId, Role.MANAGER, MANAGER_SCOPES);
        Farm farm = requireFarm(farmId);
        modules.requireEnabled(farm.getOrganizationId(), "ag_business");
        List<Farm> scope = (req.includeOrgFarms() && guard.isOrganizationManager(user, farmId))
                ? guard.accessibleFarmsInSameOrganization(user, farmId)
                : List.of(farm);
        return service.whatIf(farm.getOrganizationId(), scope, req);
    }

    @GetMapping("/machine-risk")
    public MachineRiskReportDto machineRisk(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf,
            @RequestParam(defaultValue = "365") int lookbackDays) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireAnyScope(user, farmId, Role.SUPERVISOR, MACHINE_SCOPES);
        Farm farm = requireFarm(farmId);
        String tz = (farm.getTimezone() != null && !farm.getTimezone().isBlank()) ? farm.getTimezone().trim() : "Asia/Jakarta";
        LocalDate day = asOf != null ? asOf : LocalDate.now(java.time.ZoneId.of(tz));
        return service.machineRisk(farmId, day, lookbackDays);
    }

    @GetMapping("/sustainability")
    public SustainabilityReportDto sustainability(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireAnyScope(user, farmId, Role.MANAGER, MANAGER_SCOPES);
        Farm farm = requireFarm(farmId);
        List<Farm> scope = guard.isOrganizationManager(user, farmId)
                ? guard.accessibleFarmsInSameOrganization(user, farmId)
                : List.of(farm);
        return service.sustainability(farm.getOrganizationId(), scope, from, to);
    }

    private Farm requireFarm(UUID farmId) {
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        return farm;
    }
}
