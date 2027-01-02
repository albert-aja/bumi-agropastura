package com.bumi.agropastura.commerce;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** The one gate for commerce routes: minimum role, scope {@code commerce} and module {@code commerce_b2b}. */
@Component
@RequiredArgsConstructor
public class CommerceAccess {

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;

    public record Caller(UUID user, UUID organizationId, Role role) {}

    public Caller require(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        Role role = guard.requireScope(user, farmId, min, "commerce");
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), "commerce_b2b");
        return new Caller(user, farm.getOrganizationId(), role);
    }

    /** {@link #requireAlso} as a question, for fields that are left out instead of refused. */
    public boolean allows(Caller caller, UUID farmId, Role min, String scopeAndModule) {
        try {
            requireAlso(caller, farmId, min, scopeAndModule);
            return true;
        } catch (AccessDeniedException e) {
            return false;
        }
    }

    /** A second scope and module, named alike, on top of the commerce gate. */
    public void requireAlso(Caller caller, UUID farmId, Role min, String scopeAndModule) {
        guard.requireScope(caller.user(), farmId, min, scopeAndModule);
        modules.requireEnabled(caller.organizationId(), scopeAndModule);
    }
}
