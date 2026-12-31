package com.bumi.agropastura.security;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.entity.FarmMembership;
import com.bumi.agropastura.entity.OrganizationMembership;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.mapper.FarmMembershipMapper;
import com.bumi.agropastura.mapper.OrganizationMembershipMapper;
import com.bumi.agropastura.mapper.ZoneMapper;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SpecialistRolesUnitTest {

    @Test
    void specialistRolesHaveNoHierarchyRank() {
        assertEquals(0, Role.VET.rank());
        assertEquals(0, Role.AGRONOMIST.rank());
        assertTrue(Role.VET.isSpecialist());
        assertTrue(Role.AGRONOMIST.isSpecialist());
        assertFalse(Role.SUPERVISOR.isSpecialist());

        // Never satisfy any ladder check
        assertFalse(Role.VET.atLeast(Role.FIELD_OPERATOR));
        assertFalse(Role.VET.atLeast(Role.SUPERVISOR));
        assertFalse(Role.AGRONOMIST.atLeast(Role.FIELD_OPERATOR));
        assertFalse(Role.AGRONOMIST.atLeast(Role.SUPERVISOR));
        assertFalse(Role.OWNER.atLeast(Role.VET));

        // Ladder role wins over specialist in max()
        assertEquals(Role.MANAGER, Role.max(Role.MANAGER, Role.VET));
        assertEquals(Role.SUPERVISOR, Role.max(Role.AGRONOMIST, Role.SUPERVISOR));
        assertEquals(Role.VET, Role.max(null, Role.VET));
    }

    @Test
    void guardAllowsActiveSpecialistOnlyOnExplicitEndpointsAndScope() {
        UUID orgId = UUID.randomUUID();
        UUID farmId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        Farm farm = new Farm();
        farm.setId(farmId);
        farm.setOrganizationId(orgId);

        OrganizationMembership om = new OrganizationMembership();
        om.setOrganizationId(orgId);
        om.setUserId(userId);
        om.setRole("field_operator");

        FarmMembership fm = new FarmMembership();
        fm.setFarmId(farmId);
        fm.setUserId(userId);
        fm.setRole("vet");
        fm.setScopes(new String[]{"livestock"});
        fm.setExpiresAt(OffsetDateTime.now(ZoneOffset.UTC).plusDays(7));

        FarmMapper farms = mock(FarmMapper.class);
        OrganizationMembershipMapper oms = mock(OrganizationMembershipMapper.class);
        FarmMembershipMapper fms = mock(FarmMembershipMapper.class);
        ZoneMapper zones = mock(ZoneMapper.class);

        when(farms.selectById(farmId)).thenReturn(farm);
        when(oms.selectOne(any())).thenReturn(om);
        when(fms.selectOne(any())).thenReturn(fm);

        FarmAccessGuard guard = new FarmAccessGuard(farms, oms, fms, zones);

        // Generic ladder check rejects VET
        assertThrows(AccessDeniedException.class, () -> guard.require(userId, farmId, Role.FIELD_OPERATOR));
        assertThrows(AccessDeniedException.class, () -> guard.requireScope(userId, farmId, Role.SUPERVISOR, "livestock"));

        // Explicit specialist endpoint with matching scope succeeds
        Role resolved = guard.requireRoleOrSpecialist(userId, farmId, Role.SUPERVISOR, Set.of(Role.VET), "livestock");
        assertEquals(Role.VET, resolved);

        // Wrong scope rejected
        assertThrows(AccessDeniedException.class,
                () -> guard.requireRoleOrSpecialist(userId, farmId, Role.SUPERVISOR, Set.of(Role.VET), "crop"));

        // Wrong specialist rejected
        assertThrows(AccessDeniedException.class,
                () -> guard.requireRoleOrSpecialist(userId, farmId, Role.SUPERVISOR, Set.of(Role.AGRONOMIST), "livestock"));
    }

    @Test
    void guardRejectsExpiredFarmMembership() {
        UUID orgId = UUID.randomUUID();
        UUID farmId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        Farm farm = new Farm();
        farm.setId(farmId);
        farm.setOrganizationId(orgId);

        OrganizationMembership om = new OrganizationMembership();
        om.setOrganizationId(orgId);
        om.setUserId(userId);
        om.setRole("field_operator");

        FarmMembership expired = new FarmMembership();
        expired.setFarmId(farmId);
        expired.setUserId(userId);
        expired.setRole("agronomist");
        expired.setScopes(new String[]{"crop"});
        expired.setExpiresAt(OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(1));

        FarmMapper farms = mock(FarmMapper.class);
        OrganizationMembershipMapper oms = mock(OrganizationMembershipMapper.class);
        FarmMembershipMapper fms = mock(FarmMembershipMapper.class);
        ZoneMapper zones = mock(ZoneMapper.class);

        when(farms.selectById(farmId)).thenReturn(farm);
        when(oms.selectOne(any())).thenReturn(om);
        when(fms.selectOne(any())).thenReturn(expired);

        FarmAccessGuard guard = new FarmAccessGuard(farms, oms, fms, zones);

        assertTrue(guard.effectiveRole(userId, farmId).isEmpty());
        assertThrows(AccessDeniedException.class,
                () -> guard.requireRoleOrSpecialist(userId, farmId, Role.SUPERVISOR, Set.of(Role.AGRONOMIST), "crop"));
    }

    @Test
    void accessibleFarmsExcludesExpiredRows() {
        UUID orgId = UUID.randomUUID();
        UUID activeFarmId = UUID.randomUUID();
        UUID expiredFarmId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        Farm f1 = new Farm();
        f1.setId(activeFarmId);
        f1.setOrganizationId(orgId);
        Farm f2 = new Farm();
        f2.setId(expiredFarmId);
        f2.setOrganizationId(orgId);

        OrganizationMembership om = new OrganizationMembership();
        om.setOrganizationId(orgId);
        om.setUserId(userId);
        om.setRole("field_operator");

        FarmMembership fm1 = new FarmMembership();
        fm1.setFarmId(activeFarmId);
        fm1.setUserId(userId);
        fm1.setRole("vet");
        fm1.setExpiresAt(OffsetDateTime.now(ZoneOffset.UTC).plusHours(2));

        FarmMembership fm2 = new FarmMembership();
        fm2.setFarmId(expiredFarmId);
        fm2.setUserId(userId);
        fm2.setRole("agronomist");
        fm2.setExpiresAt(OffsetDateTime.now(ZoneOffset.UTC).minusHours(2));

        FarmMapper farms = mock(FarmMapper.class);
        OrganizationMembershipMapper oms = mock(OrganizationMembershipMapper.class);
        FarmMembershipMapper fms = mock(FarmMembershipMapper.class);
        ZoneMapper zones = mock(ZoneMapper.class);

        when(oms.selectList(any())).thenReturn(List.of(om));
        when(fms.selectList(any())).thenReturn(List.of(fm1, fm2));
        when(farms.selectList(any())).thenReturn(List.of(f1, f2));

        FarmAccessGuard guard = new FarmAccessGuard(farms, oms, fms, zones);
        List<Farm> result = guard.accessibleFarms(userId);
        assertEquals(1, result.size());
        assertEquals(activeFarmId, result.get(0).getId());
    }
}
