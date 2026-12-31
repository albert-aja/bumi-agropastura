package com.bumi.agropastura.phone;

import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.phone.PhoneCacheDtos.PhoneCacheDto;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class PhoneCacheController {

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final PhoneCacheService service;

    @GetMapping("/farms/{farmId}/phone-cache")
    public PhoneCacheDto phoneCache(Authentication auth, @PathVariable UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.FIELD_OPERATOR);
        Set<String> scopes = guard.effectiveScopes(user, farmId);
        boolean water = scopes.contains("all") || scopes.contains("water");
        boolean livestock = (scopes.contains("all") || scopes.contains("livestock"))
                && modules.isEnabled(farms.selectById(farmId).getOrganizationId(), "livestock");
        return service.build(farmId, water, livestock);
    }
}
