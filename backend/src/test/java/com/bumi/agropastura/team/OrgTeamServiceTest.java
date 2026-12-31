package com.bumi.agropastura.team;

import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.team.OrgTeamDtos.*;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrgTeamServiceTest {

    private static final UUID ORG_A = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    private static final UUID ORG_B = UUID.fromString("a0000000-0000-0000-0000-000000000002");
    private static final UUID FARM_1 = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    private static final UUID OWNER = UUID.fromString("b0000000-0000-0000-0000-000000000001");
    private static final UUID MANAGER = UUID.fromString("b0000000-0000-0000-0000-000000000002");
    private static final UUID EXISTING = UUID.fromString("b0000000-0000-0000-0000-000000000005");
    private static final UUID INVITE_ID = UUID.fromString("d0000000-0000-0000-0000-000000000001");

    private static void stubOwner(JdbcTemplate jdbc, UUID orgId, UUID userId) {
        when(jdbc.queryForList(contains("role = 'owner' and revoked_at is null"), eq(orgId), eq(userId)))
                .thenReturn(List.of(Map.of("1", 1)));
    }

    @Test
    void nonOwnerAndCrossOrgOwner_areRejected() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("role = 'owner'"), any(UUID.class), any(UUID.class)))
                .thenReturn(List.of());
        OrgTeamService service = new OrgTeamService(jdbc);

        assertThrows(AccessDeniedException.class, () -> service.getTeam(MANAGER, ORG_A));
        assertThrows(AccessDeniedException.class, () -> service.getTeam(OWNER, ORG_B));
        assertThrows(AccessDeniedException.class, () -> service.invite(MANAGER, ORG_A,
                new CreateInviteRequest("new@example.com", "supervisor", null, null, null, null)));
        assertThrows(AccessDeniedException.class, () -> service.revokeInvite(OWNER, ORG_B, INVITE_ID));
        assertThrows(AccessDeniedException.class, () -> service.updateMember(MANAGER, ORG_A, EXISTING,
                new UpdateOrgMemberRequest("supervisor", true)));
    }

    @Test
    void invite_existingUser_addsImmediatelyWithoutPendingRow() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        stubOwner(jdbc, ORG_A, OWNER);
        when(jdbc.queryForList(contains("from farms where id = ?"), eq(FARM_1), eq(ORG_A)))
                .thenReturn(List.of(Map.of("1", 1)));
        when(jdbc.queryForList(contains("from user_profiles where lower(email)"), eq(UUID.class), eq("alice@example.com")))
                .thenReturn(List.of(EXISTING));

        OrgTeamService service = new OrgTeamService(jdbc);
        InviteOutcomeDto out = service.invite(OWNER, ORG_A,
                new CreateInviteRequest("  Alice@Example.COM ", "supervisor", FARM_1, "supervisor", List.of("crop", "water"), null));

        assertEquals("added_existing_user", out.outcome());
        assertEquals(EXISTING, out.userId());
        assertNull(out.inviteId());
        verify(jdbc).update(contains("insert into organization_memberships"), eq(ORG_A), eq(EXISTING), eq("supervisor"));
        verify(jdbc).update(contains("insert into farm_memberships"), eq(FARM_1), eq(EXISTING), eq("supervisor"), eq("crop,water"), isNull());
    }

    @Test
    void invite_unknownEmail_createsPendingInvite_andDuplicateThrowsConflict() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        stubOwner(jdbc, ORG_A, OWNER);
        when(jdbc.queryForList(contains("from user_profiles where lower(email)"), eq(UUID.class), eq("new@example.com")))
                .thenReturn(List.of());
        when(jdbc.queryForObject(contains("insert into org_member_invites"), eq(UUID.class),
                eq(ORG_A), eq("new@example.com"), eq("field_operator"), isNull(), isNull(), eq("all"), eq(OWNER)))
                .thenReturn(INVITE_ID);

        OrgTeamService service = new OrgTeamService(jdbc);
        InviteOutcomeDto out = service.invite(OWNER, ORG_A,
                new CreateInviteRequest("New@Example.com", "field_operator", null, null, null, null));
        assertEquals("invite_pending", out.outcome());
        assertNull(out.userId());
        assertEquals(INVITE_ID, out.inviteId());

        when(jdbc.queryForObject(contains("insert into org_member_invites"), eq(UUID.class),
                any(), any(), any(), any(), any(), any(), any()))
                .thenThrow(new DuplicateKeyException("ux_org_member_invites_pending"));
        assertThrows(ConflictException.class, () -> service.invite(OWNER, ORG_A,
                new CreateInviteRequest("new@example.com", "field_operator", null, null, null, null)));
    }

    @Test
    void revokeInvite_marksRevoked_orThrowsConflictWhenNotPending() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        stubOwner(jdbc, ORG_A, OWNER);
        when(jdbc.update(contains("update org_member_invites set status = 'revoked'"), eq(OWNER), eq(INVITE_ID), eq(ORG_A)))
                .thenReturn(1)
                .thenReturn(0);

        OrgTeamService service = new OrgTeamService(jdbc);
        assertDoesNotThrow(() -> service.revokeInvite(OWNER, ORG_A, INVITE_ID));
        assertThrows(ConflictException.class, () -> service.revokeInvite(OWNER, ORG_A, INVITE_ID));
    }

    @Test
    void updateMember_protectsLastOwnerFromDemotionAndDeactivation() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        stubOwner(jdbc, ORG_A, OWNER);
        when(jdbc.queryForList(contains("from organization_memberships where organization_id = ? and user_id = ? for update"),
                eq(ORG_A), eq(OWNER)))
                .thenReturn(List.of(Map.of("role", "owner")));
        when(jdbc.queryForObject(contains("count(*) from organization_memberships"), eq(Integer.class), eq(ORG_A)))
                .thenReturn(1);

        OrgTeamService service = new OrgTeamService(jdbc);
        assertThrows(LastOwnerException.class, () -> service.updateMember(OWNER, ORG_A, OWNER,
                new UpdateOrgMemberRequest("manager", null)));
        assertThrows(LastOwnerException.class, () -> service.updateMember(OWNER, ORG_A, OWNER,
                new UpdateOrgMemberRequest(null, false)));
        verify(jdbc, never()).update(contains("set role = ?"), any(), any(), any(), any());
    }

    @Test
    void updateMember_deactivatingNonLastMember_cascadesToFarmMemberships() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        stubOwner(jdbc, ORG_A, OWNER);
        when(jdbc.queryForList(contains("from organization_memberships where organization_id = ? and user_id = ? for update"),
                eq(ORG_A), eq(EXISTING)))
                .thenReturn(List.of(Map.of("role", "supervisor")));

        OrgTeamService service = new OrgTeamService(jdbc);
        service.updateMember(OWNER, ORG_A, EXISTING, new UpdateOrgMemberRequest("supervisor", false));

        verify(jdbc).update(contains("revoked_at = now()"), eq("supervisor"), eq(OWNER), eq(ORG_A), eq(EXISTING));
        verify(jdbc).update(contains("update farm_memberships fm set revoked_at = now()"), eq(OWNER), eq(ORG_A), eq(EXISTING));
    }

    @Test
    void claimPendingInvites_grantsOrgAndFarm_andIsIdempotent() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("from org_member_invites"), eq("bob@example.com")))
                .thenReturn(List.of(Map.of(
                        "id", INVITE_ID,
                        "organization_id", ORG_A,
                        "org_role", "supervisor",
                        "farm_id", FARM_1,
                        "farm_role", "supervisor",
                        "scopes", new String[]{"crop", "water"}
                )))
                .thenReturn(List.of());

        OrgTeamService service = new OrgTeamService(jdbc);
        assertEquals(1, service.claimPendingInvites(EXISTING, "Bob@Example.com"));
        verify(jdbc).update(contains("insert into organization_memberships"), eq(ORG_A), eq(EXISTING), eq("supervisor"));
        verify(jdbc).update(contains("insert into farm_memberships"), eq(FARM_1), eq(EXISTING), eq("supervisor"), eq("crop,water"), isNull());
        verify(jdbc).update(contains("status = 'accepted'"), eq(EXISTING), eq(INVITE_ID));

        assertEquals(0, service.claimPendingInvites(EXISTING, "bob@example.com"));
    }

    @Test
    void normalizeScopes_enforcesAllExclusivityAnd12Tokens() {
        assertEquals(List.of("all"), OrgTeamService.normalizeScopes(null));
        assertEquals(List.of("all"), OrgTeamService.normalizeScopes(List.of()));
        assertEquals(List.of("all"), OrgTeamService.normalizeScopes(List.of("all", "crop")));
        assertEquals(List.of("crop", "aquaculture"), OrgTeamService.normalizeScopes(List.of("crop", "aquaculture", "crop")));
        assertThrows(IllegalArgumentException.class, () -> OrgTeamService.normalizeScopes(List.of("bogus")));
    }

    @Test
    void specialistScopeDefaultsAndExpiresAtValidation() {
        assertEquals(List.of("livestock"), OrgTeamService.normalizeScopesForRole(null, "vet"));
        assertEquals(List.of("livestock"), OrgTeamService.normalizeScopesForRole(List.of(), "vet"));
        assertEquals(List.of("crop", "water"), OrgTeamService.normalizeScopesForRole(null, "agronomist"));
        assertEquals(List.of("crop"), OrgTeamService.normalizeScopesForRole(List.of("crop"), "agronomist"));
        assertEquals(List.of("all"), OrgTeamService.normalizeScopesForRole(null, "supervisor"));

        assertNull(OrgTeamService.validateExpiresAt(null));
        assertDoesNotThrow(() -> OrgTeamService.validateExpiresAt(java.time.OffsetDateTime.now().plusDays(1)));
        assertThrows(IllegalArgumentException.class,
                () -> OrgTeamService.validateExpiresAt(java.time.OffsetDateTime.now().minusMinutes(5)));
    }
}
