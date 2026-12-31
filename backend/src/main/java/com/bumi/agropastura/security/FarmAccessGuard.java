package com.bumi.agropastura.security;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.entity.FarmMembership;
import com.bumi.agropastura.entity.OrganizationMembership;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.mapper.FarmMembershipMapper;
import com.bumi.agropastura.mapper.OrganizationMembershipMapper;
import com.bumi.agropastura.mapper.ZoneMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Tenant / farm authorization enforced in Java, because the backend's DB role bypasses RLS.
 * Same semantics as auth_farm_role_rank() in SQL:
 *   - org owner/manager: that role on every farm of the org;
 *   - org supervisor/field_operator: only through a farm_memberships row;
 *   - farm membership counts only while the user is also an org member;
 *   - effective role = highest of the two.
 * Unknown farm/zone and "no access" both raise AccessDenied, so tenants cannot probe each other's ids.
 */
@Component
@RequiredArgsConstructor
public class FarmAccessGuard {

    private final FarmMapper farms;
    private final OrganizationMembershipMapper orgMemberships;
    private final FarmMembershipMapper farmMemberships;
    private final ZoneMapper zones;

    // Each lookup is memoized for the current HTTP request only (see RequestLookupCache); absent rows are never cached.
    private Farm farm(UUID farmId) {
        return RequestLookupCache.get(List.of("farm", farmId), () -> farms.selectById(farmId));
    }

    private OrganizationMembership orgMembership(UUID organizationId, UUID userId) {
        return RequestLookupCache.get(List.of("org", organizationId, userId), () -> orgMemberships.selectOne(
                new LambdaQueryWrapper<OrganizationMembership>()
                        .eq(OrganizationMembership::getOrganizationId, organizationId)
                        .eq(OrganizationMembership::getUserId, userId)
                        .isNull(OrganizationMembership::getRevokedAt)));
    }

    private static boolean isActive(FarmMembership fm) {
        return fm != null
                && fm.getRevokedAt() == null
                && (fm.getExpiresAt() == null || fm.getExpiresAt().isAfter(OffsetDateTime.now()));
    }

    private FarmMembership farmMembership(UUID farmId, UUID userId) {
        FarmMembership fm = RequestLookupCache.get(List.of("farmMember", farmId, userId), () -> farmMemberships.selectOne(
                new LambdaQueryWrapper<FarmMembership>()
                        .eq(FarmMembership::getFarmId, farmId)
                        .eq(FarmMembership::getUserId, userId)
                        .isNull(FarmMembership::getRevokedAt)));
        return isActive(fm) ? fm : null;
    }

    public static UUID userId(Authentication auth) {
        if (auth == null || !(auth.getPrincipal() instanceof Jwt jwt) || jwt.getSubject() == null) {
            throw new AccessDeniedException("not authenticated");
        }
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException e) {
            throw new AccessDeniedException("invalid subject");
        }
    }

    public Optional<Role> effectiveRole(UUID userId, UUID farmId) {
        Farm farm = farm(farmId);
        if (farm == null) return Optional.empty();

        OrganizationMembership org = orgMembership(farm.getOrganizationId(), userId);
        if (org == null) return Optional.empty();

        Role orgRole = Role.fromDb(org.getRole());
        Role viaOrg = orgRole.atLeast(Role.MANAGER) ? orgRole : null;

        FarmMembership fm = farmMembership(farmId, userId);
        Role viaFarm = fm == null ? null : Role.fromDb(fm.getRole());

        return Optional.ofNullable(Role.max(viaOrg, viaFarm));
    }

    /** Role on the organization that owns the farm is manager or higher; a farm membership does not count. */
    public boolean isOrganizationManager(UUID userId, UUID farmId) {
        Farm farm = farm(farmId);
        if (farm == null) return false;
        OrganizationMembership org = orgMembership(farm.getOrganizationId(), userId);
        return org != null && Role.fromDb(org.getRole()).atLeast(Role.MANAGER);
    }

    /** Role on the organization that owns the farm is owner. Same rule as the farmm_write policy. */
    public boolean isOrganizationOwner(UUID userId, UUID farmId) {
        Farm farm = farm(farmId);
        if (farm == null) return false;
        OrganizationMembership org = orgMembership(farm.getOrganizationId(), userId);
        return org != null && Role.fromDb(org.getRole()) == Role.OWNER;
    }

    /** Farms the user can see at all (any role). Used to scope list endpoints. */
    public java.util.List<Farm> accessibleFarms(UUID userId) {
        java.util.Map<UUID, Role> orgRoles = new java.util.HashMap<>();
        orgMemberships.selectList(new LambdaQueryWrapper<OrganizationMembership>()
                .eq(OrganizationMembership::getUserId, userId)
                .isNull(OrganizationMembership::getRevokedAt))
                .forEach(m -> orgRoles.put(m.getOrganizationId(), Role.fromDb(m.getRole())));
        if (orgRoles.isEmpty()) return java.util.List.of();
        java.util.Set<UUID> viaFarm = new java.util.HashSet<>();
        farmMemberships.selectList(new LambdaQueryWrapper<FarmMembership>()
                .eq(FarmMembership::getUserId, userId)
                .isNull(FarmMembership::getRevokedAt))
                .stream()
                .filter(FarmAccessGuard::isActive)
                .forEach(m -> viaFarm.add(m.getFarmId()));
        return farms.selectList(new LambdaQueryWrapper<Farm>().in(Farm::getOrganizationId, orgRoles.keySet())).stream()
                .filter(f -> orgRoles.get(f.getOrganizationId()).atLeast(Role.MANAGER) || viaFarm.contains(f.getId()))
                .toList();
    }

    /**
     * Farms the user can access in the same organization as {@code farmId} (that farm included).
     * Never returns another organization's farms. Empty when the user cannot access {@code farmId}.
     */
    public java.util.List<Farm> accessibleFarmsInSameOrganization(UUID userId, UUID farmId) {
        java.util.List<Farm> accessible = accessibleFarms(userId);
        UUID orgId = accessible.stream().filter(f -> farmId.equals(f.getId()))
                .map(Farm::getOrganizationId).findFirst().orElse(null);
        if (orgId == null) return java.util.List.of();
        return accessible.stream().filter(f -> orgId.equals(f.getOrganizationId())).toList();
    }

    public Role require(UUID userId, UUID farmId, Role min) {
        return effectiveRole(userId, farmId)
                .filter(r -> r.atLeast(min))
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    /** Effective domain scopes on a farm. Org owner/manager always hold {"all"}. */
    public Set<String> effectiveScopes(UUID userId, UUID farmId) {
        Farm farm = farm(farmId);
        if (farm == null) return Set.of();

        OrganizationMembership org = orgMembership(farm.getOrganizationId(), userId);
        if (org == null) return Set.of();

        Role orgRole = Role.fromDb(org.getRole());
        if (orgRole.atLeast(Role.MANAGER)) {
            return Set.of("all");
        }

        FarmMembership fm = farmMembership(farmId, userId);
        if (fm == null) return Set.of();

        String[] raw = fm.getScopes();
        if (raw == null || raw.length == 0) {
            return Set.of("all");
        }
        return new LinkedHashSet<>(Arrays.asList(raw));
    }

    /** Requires both minimum farm role and matching domain scope (or "all"). */
    public Role requireScope(UUID userId, UUID farmId, Role min, String requiredScope) {
        Role role = require(userId, farmId, min);
        Set<String> scopes = effectiveScopes(userId, farmId);
        if (!scopes.contains("all") && !scopes.contains(requiredScope)) {
            throw new AccessDeniedException("access denied");
        }
        return role;
    }

    /** Requires the role and at least one matching domain scope (or "all"). */
    public Role requireAnyScope(UUID userId, UUID farmId, Role min, String... requiredScopes) {
        Role role = require(userId, farmId, min);
        Set<String> scopes = effectiveScopes(userId, farmId);
        if (!scopes.contains("all") && Arrays.stream(requiredScopes).noneMatch(scopes::contains)) {
            throw new AccessDeniedException("access denied");
        }
        return role;
    }

    /**
     * Allows either a ladder role meeting {@code minLadderRole} OR an explicitly listed parallel
     * specialist role (e.g. VET, AGRONOMIST), provided the caller holds at least one required scope (or "all").
     * Expired or revoked farm memberships are rejected by {@link #effectiveRole}.
     */
    public Role requireRoleOrSpecialist(UUID userId, UUID farmId, Role minLadderRole,
                                        Set<Role> allowedSpecialists, String... requiredScopes) {
        Role role = effectiveRole(userId, farmId)
                .filter(r -> r.atLeast(minLadderRole) || (allowedSpecialists != null && allowedSpecialists.contains(r)))
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        if (requiredScopes != null && requiredScopes.length > 0) {
            Set<String> scopes = effectiveScopes(userId, farmId);
            if (!scopes.contains("all") && Arrays.stream(requiredScopes).noneMatch(scopes::contains)) {
                throw new AccessDeniedException("access denied");
            }
        }
        return role;
    }

    /** Zone-checked variant of {@link #requireRoleOrSpecialist}. */
    public Zone requireRoleOrSpecialistZone(UUID userId, UUID farmId, UUID zoneId, Role minLadderRole,
                                            Set<Role> allowedSpecialists, String... requiredScopes) {
        requireRoleOrSpecialist(userId, farmId, minLadderRole, allowedSpecialists, requiredScopes);
        Zone zone = zones.selectById(zoneId);
        if (zone == null || !farmId.equals(zone.getFarmId())) throw new AccessDeniedException("access denied");
        return zone;
    }

    /** Farm comes from the URL: check role on it, then make sure the zone really belongs to that farm. */
    public Zone requireZoneInFarm(UUID userId, UUID farmId, UUID zoneId, Role min) {
        require(userId, farmId, min);
        Zone zone = zones.selectById(zoneId);
        if (zone == null || !farmId.equals(zone.getFarmId())) throw new AccessDeniedException("access denied");
        return zone;
    }

    /** Loads the zone and checks the caller's role on its farm. Always use this instead of trusting a farmId from the request. */
    public Zone requireZone(UUID userId, UUID zoneId, Role min) {
        Zone zone = zones.selectById(zoneId);
        if (zone == null) throw new AccessDeniedException("access denied");
        require(userId, zone.getFarmId(), min);
        return zone;
    }
}
