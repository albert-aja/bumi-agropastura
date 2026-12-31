package com.bumi.agropastura.fertilizer;

import java.time.LocalDate;
import java.time.ZoneId;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Who may call a fertilizer endpoint. Every call needs the inventory module; customer work also needs commerce. */
@Component
@RequiredArgsConstructor
class FertilizerAccess {

    static final String INVENTORY = "inventory";
    static final String COMMERCE = "commerce";

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;

    record Caller(UUID user, UUID organizationId) {
    }

    Caller reader(Authentication auth, UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.FIELD_OPERATOR, INVENTORY);
        return caller(user, farmId);
    }

    Caller writer(Authentication auth, UUID farmId, Role min, String scope) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, min, scope);
        Caller c = caller(user, farmId);
        if (scope.equals(COMMERCE)) modules.requireEnabled(c.organizationId(), "commerce_b2b");
        return c;
    }

    boolean organizationManager(UUID user, UUID farmId) {
        return guard.isOrganizationManager(user, farmId);
    }

    boolean canSeeCost(Caller c, UUID farmId) {
        return guard.effectiveRole(c.user(), farmId).map(r -> r.atLeast(Role.MANAGER)).orElse(false)
                && modules.isEnabled(c.organizationId(), "ag_business");
    }

    /** The calendar date on the farm, which is not always the server's. */
    LocalDate today(UUID farmId) {
        return today(farmId, java.time.Clock.systemUTC());
    }

    LocalDate today(UUID farmId, java.time.Clock clock) {
        Farm farm = farms.selectById(farmId);
        String tz = (farm != null && farm.getTimezone() != null && !farm.getTimezone().isBlank())
                ? farm.getTimezone().trim()
                : "Asia/Jakarta";
        return LocalDate.now(clock.withZone(ZoneId.of(tz)));
    }

    private Caller caller(UUID user, UUID farmId) {
        Farm farm = farms.selectById(farmId);
        modules.requireEnabled(farm.getOrganizationId(), INVENTORY);
        return new Caller(user, farm.getOrganizationId());
    }
}
