package com.bumi.agropastura.passport;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.passport.PassportDtos.AssetPassportDto;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Read-only Single-Page Asset Passport API (block, zone, animal, herd, water_unit). */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/passport")
@RequiredArgsConstructor
public class PassportController {

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final PassportService passport;

    @GetMapping("/{assetType}/{assetId}")
    public AssetPassportDto get(
            Authentication auth,
            @PathVariable UUID farmId,
            @PathVariable String assetType,
            @PathVariable UUID assetId) {
        String normalized = PassportService.normalizeType(assetType);
        UUID user = FarmAccessGuard.userId(auth);
        Role role = switch (normalized) {
            case "block", "zone" -> guard.requireRoleOrSpecialist(user, farmId, Role.FIELD_OPERATOR,
                    java.util.Set.of(Role.AGRONOMIST), "crop", "water");
            case "animal", "herd" -> guard.requireRoleOrSpecialist(user, farmId, Role.FIELD_OPERATOR,
                    java.util.Set.of(Role.VET), "livestock");
            case "water_unit" -> guard.requireScope(user, farmId, Role.FIELD_OPERATOR, "aquaculture");
            default -> throw new IllegalArgumentException("unsupported asset type: " + assetType);
        };
        Farm farm = farms.selectById(farmId);
        if (farm == null) {
            throw new AccessDeniedException("access denied");
        }
        switch (normalized) {
            case "block", "zone" -> modules.requireEnabled(farm.getOrganizationId(), "crop_plantation");
            case "animal", "herd" -> modules.requireEnabled(farm.getOrganizationId(), "livestock");
            case "water_unit" -> modules.requireEnabled(farm.getOrganizationId(), "aquaculture");
            default -> { }
        }
        return passport.getPassport(farmId, normalized, assetId, role);
    }
}

