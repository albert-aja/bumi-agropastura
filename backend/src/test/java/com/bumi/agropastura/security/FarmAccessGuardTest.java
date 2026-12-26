package com.bumi.agropastura.security;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.entity.FarmMembership;
import com.bumi.agropastura.entity.OrganizationMembership;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.mapper.FarmMembershipMapper;
import com.bumi.agropastura.mapper.OrganizationMembershipMapper;
import com.bumi.agropastura.mapper.ZoneMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Same cases as the RLS checks: org-wide owner/manager, farm-scoped others, tenant isolation. */
class FarmAccessGuardTest {

    private final FarmMapper farms = mock(FarmMapper.class);
    private final OrganizationMembershipMapper orgs = mock(OrganizationMembershipMapper.class);
    private final FarmMembershipMapper farmMs = mock(FarmMembershipMapper.class);
    private final ZoneMapper zones = mock(ZoneMapper.class);
    private final FarmAccessGuard guard = new FarmAccessGuard(farms, orgs, farmMs, zones);

    private final UUID user = UUID.randomUUID();
    private final UUID org = UUID.randomUUID();
    private final UUID farmId = UUID.randomUUID();

    @BeforeEach
    void farmExists() {
        Farm f = new Farm();
        f.setId(farmId);
        f.setOrganizationId(org);
        when(farms.selectById(farmId)).thenReturn(f);
    }

    private void orgRole(String role) {
        OrganizationMembership m = new OrganizationMembership();
        m.setRole(role);
        when(orgs.selectOne(any())).thenReturn(m);
    }

    private void farmRole(String role) {
        FarmMembership m = new FarmMembership();
        m.setRole(role);
        when(farmMs.selectOne(any())).thenReturn(m);
    }

    @Test
    void orgOwner_hasOwnerOnEveryFarm_withoutFarmRow() {
        orgRole("owner");
        assertEquals(Optional.of(Role.OWNER), guard.effectiveRole(user, farmId));
    }

    @Test
    void orgManager_isManagerOnFarm() {
        orgRole("manager");
        assertEquals(Role.MANAGER, guard.require(user, farmId, Role.MANAGER));
    }

    @Test
    void orgSupervisor_withoutFarmMembership_hasNoAccess() {
        orgRole("supervisor");
        assertEquals(Optional.empty(), guard.effectiveRole(user, farmId));
        assertThrows(AccessDeniedException.class, () -> guard.require(user, farmId, Role.FIELD_OPERATOR));
    }

    @Test
    void fieldOperator_withFarmMembership_canWriteReadings_notSupervisorActions() {
        orgRole("field_operator");
        farmRole("field_operator");
        assertEquals(Role.FIELD_OPERATOR, guard.require(user, farmId, Role.FIELD_OPERATOR));
        assertThrows(AccessDeniedException.class, () -> guard.require(user, farmId, Role.SUPERVISOR));
    }

    @Test
    void scopedOperator_allowedMatchingScope_rejectedForeignScope() {
        orgRole("field_operator");
        FarmMembership m = new FarmMembership();
        m.setRole("field_operator");
        m.setScopes(new String[]{"crop"});
        when(farmMs.selectOne(any())).thenReturn(m);

        assertEquals(Role.FIELD_OPERATOR, guard.requireScope(user, farmId, Role.FIELD_OPERATOR, "crop"));
        assertThrows(AccessDeniedException.class,
                () -> guard.requireScope(user, farmId, Role.FIELD_OPERATOR, "livestock"));
    }

    @Test
    void allScopeAndOrgManager_bypassDomainScopeRestriction() {
        orgRole("field_operator");
        FarmMembership m = new FarmMembership();
        m.setRole("field_operator");
        m.setScopes(new String[]{"all"});
        when(farmMs.selectOne(any())).thenReturn(m);
        assertEquals(Role.FIELD_OPERATOR, guard.requireScope(user, farmId, Role.FIELD_OPERATOR, "livestock"));

        orgRole("manager");
        assertEquals(Role.MANAGER, guard.requireScope(user, farmId, Role.MANAGER, "commerce"));
    }

    @Test
    void requireAnyScope_acceptsEitherConfiguredDomainAndRejectsUnrelatedScope() {
        orgRole("field_operator");
        FarmMembership m = new FarmMembership();
        m.setRole("field_operator");
        m.setScopes(new String[]{"commerce"});
        when(farmMs.selectOne(any())).thenReturn(m);

        assertEquals(Role.FIELD_OPERATOR,
                guard.requireAnyScope(user, farmId, Role.FIELD_OPERATOR, "inventory", "commerce"));
        assertThrows(AccessDeniedException.class,
                () -> guard.requireAnyScope(user, farmId, Role.FIELD_OPERATOR, "inventory", "livestock"));
    }

    @Test
    void farmMembership_withoutOrgMembership_isIgnored() {
        when(orgs.selectOne(any())).thenReturn(null);
        farmRole("manager");
        assertThrows(AccessDeniedException.class, () -> guard.require(user, farmId, Role.FIELD_OPERATOR));
    }

    @Test
    void otherTenant_isDenied() {
        when(orgs.selectOne(any())).thenReturn(null);
        assertThrows(AccessDeniedException.class, () -> guard.require(user, farmId, Role.FIELD_OPERATOR));
    }

    @Test
    void unknownFarm_looksLikeNoAccess() {
        UUID other = UUID.randomUUID();
        when(farms.selectById(other)).thenReturn(null);
        assertThrows(AccessDeniedException.class, () -> guard.require(user, other, Role.FIELD_OPERATOR));
    }

    @Test
    void zone_resolvesFarmFromDb_notFromCaller() {
        Zone z = new Zone();
        UUID zid = UUID.randomUUID();
        z.setId(zid);
        z.setFarmId(farmId);
        when(zones.selectById(zid)).thenReturn(z);
        orgRole("owner");
        assertSame(z, guard.requireZone(user, zid, Role.SUPERVISOR));

        when(orgs.selectOne(any())).thenReturn(null);
        assertThrows(AccessDeniedException.class, () -> guard.requireZone(user, zid, Role.FIELD_OPERATOR));
        assertThrows(AccessDeniedException.class, () -> guard.requireZone(user, UUID.randomUUID(), Role.FIELD_OPERATOR));
    }

    @Test
    void roleHierarchy() {
        assertTrue(Role.OWNER.atLeast(Role.MANAGER));
        assertTrue(Role.SUPERVISOR.atLeast(Role.FIELD_OPERATOR));
        assertFalse(Role.FIELD_OPERATOR.atLeast(Role.SUPERVISOR));
        assertEquals(Role.MANAGER, Role.max(Role.MANAGER, Role.SUPERVISOR));
        assertEquals(Role.SUPERVISOR, Role.max(null, Role.SUPERVISOR));
    }
}
