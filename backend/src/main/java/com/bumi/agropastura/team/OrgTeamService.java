package com.bumi.agropastura.team;

import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.MemberService;
import com.bumi.agropastura.team.OrgTeamDtos.*;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Array;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Owner-only organization team management with DB-only invites and soft revocation.
 * No external Supabase Auth Admin API calls.
 */
@Service
@RequiredArgsConstructor
public class OrgTeamService {

    public static final Set<String> ORG_ROLES = Set.of("owner", "manager", "supervisor", "field_operator");
    public static final Set<String> FARM_ROLES = Set.of("manager", "supervisor", "field_operator", "vet", "agronomist");

    private final JdbcTemplate jdbc;

    public OrgTeamDto getTeam(UUID callerId, UUID orgId) {
        requireOrgOwner(callerId, orgId);

        List<Map<String, Object>> orgRows = jdbc.queryForList(
                "select id, name from organizations where id = ?", orgId);
        if (orgRows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "organization not found");
        }
        String orgName = (String) orgRows.get(0).get("name");

        List<OrgFarmRefDto> farms = jdbc.query(
                "select id, name, code from farms where organization_id = ? order by name, code",
                (rs, i) -> new OrgFarmRefDto(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("code")),
                orgId);

        Map<UUID, List<MemberFarmAssignmentDto>> byUser = new LinkedHashMap<>();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        jdbc.query(
                "select fm.user_id, fm.farm_id, f.name as farm_name, fm.role, fm.scopes, fm.revoked_at, fm.expires_at"
                        + " from farm_memberships fm"
                        + " join farms f on f.id = fm.farm_id"
                        + " where f.organization_id = ?"
                        + " order by f.name, f.code",
                (rs, i) -> {
                    UUID uid = rs.getObject("user_id", UUID.class);
                    OffsetDateTime revokedAt = toOffsetDateTime(rs.getObject("revoked_at"));
                    OffsetDateTime expiresAt = toOffsetDateTime(rs.getObject("expires_at"));
                    boolean active = revokedAt == null && (expiresAt == null || expiresAt.isAfter(now));
                    byUser.computeIfAbsent(uid, k -> new ArrayList<>()).add(new MemberFarmAssignmentDto(
                            rs.getObject("farm_id", UUID.class),
                            rs.getString("farm_name"),
                            rs.getString("role"),
                            toScopes(rs.getArray("scopes")),
                            active,
                            expiresAt));
                    return null;
                },
                orgId);

        List<OrgMemberDto> members = jdbc.query(
                "select om.user_id, p.email, p.display_name, om.role, om.revoked_at"
                        + " from organization_memberships om"
                        + " left join user_profiles p on p.user_id = om.user_id"
                        + " where om.organization_id = ?"
                        + " order by (om.revoked_at is not null), p.display_name nulls last, om.user_id",
                (rs, i) -> {
                    UUID uid = rs.getObject("user_id", UUID.class);
                    OffsetDateTime revokedAt = toOffsetDateTime(rs.getObject("revoked_at"));
                    return new OrgMemberDto(
                            uid,
                            rs.getString("email"),
                            rs.getString("display_name"),
                            rs.getString("role"),
                            revokedAt == null,
                            revokedAt,
                            byUser.getOrDefault(uid, List.of()));
                },
                orgId);

        List<PendingInviteDto> invites = jdbc.query(
                "select i.id, i.email, i.org_role, i.farm_id, f.name as farm_name, i.farm_role, i.scopes, i.invited_by, i.created_at"
                        + " from org_member_invites i"
                        + " left join farms f on f.id = i.farm_id"
                        + " where i.organization_id = ? and i.status = 'pending'"
                        + " order by i.created_at desc",
                (rs, i) -> new PendingInviteDto(
                        rs.getObject("id", UUID.class),
                        rs.getString("email"),
                        rs.getString("org_role"),
                        rs.getObject("farm_id", UUID.class),
                        rs.getString("farm_name"),
                        rs.getString("farm_role"),
                        toScopes(rs.getArray("scopes")),
                        rs.getObject("invited_by", UUID.class),
                        toOffsetDateTime(rs.getObject("created_at"))),
                orgId);

        return new OrgTeamDto(orgId, orgName, farms, members, invites);
    }

    @Transactional
    public InviteOutcomeDto invite(UUID callerId, UUID orgId, CreateInviteRequest req) {
        requireOrgOwner(callerId, orgId);
        String email = normalizeEmail(req.email());
        String orgRole = validateOrgRole(req.orgRole());
        OffsetDateTime expiresAt = validateExpiresAt(req.expiresAt());
        String farmRole = null;
        if (req.farmId() != null) {
            requireFarmInOrg(req.farmId(), orgId);
            String candidate = (req.farmRole() == null || req.farmRole().isBlank())
                    ? (FARM_ROLES.contains(orgRole) ? orgRole : "manager")
                    : req.farmRole().trim();
            farmRole = validateFarmRole(candidate);
        }
        List<String> scopes = normalizeScopesForRole(req.scopes(), farmRole);

        // Check if an existing user profile matches this email (DB-only, no Auth Admin API)
        List<UUID> existingUsers = jdbc.queryForList(
                "select user_id from user_profiles where lower(email) = ? order by updated_at desc limit 1",
                UUID.class, email);
        if (!existingUsers.isEmpty()) {
            UUID targetUserId = existingUsers.get(0);
            upsertOrgMembership(orgId, targetUserId, orgRole);
            if (req.farmId() != null) {
                upsertFarmMembership(req.farmId(), targetUserId, farmRole, scopes, true, expiresAt, callerId);
            }
            return new InviteOutcomeDto("added_existing_user", targetUserId, null);
        }

        // Otherwise create a DB-stored pending invite that auto-claims on /me/bootstrap
        String scopesLit = String.join(",", scopes);
        try {
            UUID inviteId = jdbc.queryForObject(
                    "insert into org_member_invites (organization_id, email, org_role, farm_id, farm_role, scopes, invited_by)"
                            + " values (?, ?, ?, ?, ?, string_to_array(?, ','), ?) returning id",
                    UUID.class, orgId, email, orgRole, req.farmId(), farmRole, scopesLit, callerId);
            return new InviteOutcomeDto("invite_pending", null, inviteId);
        } catch (DuplicateKeyException e) {
            throw new ConflictException("pending invite already exists for " + email);
        }
    }

    @Transactional
    public void revokeInvite(UUID callerId, UUID orgId, UUID inviteId) {
        requireOrgOwner(callerId, orgId);
        int updated = jdbc.update(
                "update org_member_invites set status = 'revoked', revoked_at = now(), revoked_by = ?"
                        + " where id = ? and organization_id = ? and status = 'pending'",
                callerId, inviteId, orgId);
        if (updated == 0) {
            throw new ConflictException("invite is not pending");
        }
    }

    @Transactional
    public void updateMember(UUID callerId, UUID orgId, UUID targetUserId, UpdateOrgMemberRequest req) {
        requireOrgOwner(callerId, orgId);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select role, revoked_at from organization_memberships where organization_id = ? and user_id = ? for update",
                orgId, targetUserId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "member not found");
        }
        String currentRole = (String) rows.get(0).get("role");
        boolean currentlyActive = rows.get(0).get("revoked_at") == null;

        String nextRole = (req.orgRole() == null || req.orgRole().isBlank())
                ? currentRole
                : validateOrgRole(req.orgRole());
        boolean nextActive = req.active() == null ? currentlyActive : req.active();

        boolean losingOwner = currentlyActive && "owner".equals(currentRole)
                && (!nextActive || !"owner".equals(nextRole));
        if (losingOwner) {
            Integer activeOwners = jdbc.queryForObject(
                    "select count(*) from organization_memberships"
                            + " where organization_id = ? and role = 'owner' and revoked_at is null",
                    Integer.class, orgId);
            if (activeOwners == null || activeOwners <= 1) {
                throw new LastOwnerException();
            }
        }

        if (nextActive) {
            jdbc.update("update organization_memberships set role = ?, revoked_at = null, revoked_by = null"
                            + " where organization_id = ? and user_id = ?",
                    nextRole, orgId, targetUserId);
        } else {
            jdbc.update("update organization_memberships set role = ?, revoked_at = now(), revoked_by = ?"
                            + " where organization_id = ? and user_id = ?",
                    nextRole, callerId, orgId, targetUserId);
            // Deactivating an org member immediately revokes their farm memberships in that org
            jdbc.update("update farm_memberships fm set revoked_at = now(), revoked_by = ?"
                            + " from farms f where fm.farm_id = f.id and f.organization_id = ?"
                            + " and fm.user_id = ? and fm.revoked_at is null",
                    callerId, orgId, targetUserId);
        }
    }

    @Transactional
    public void upsertFarmAssignment(UUID callerId, UUID orgId, UUID targetUserId, UUID farmId,
                                     UpsertFarmAssignmentRequest req) {
        requireOrgOwner(callerId, orgId);
        requireFarmInOrg(farmId, orgId);
        String role = validateFarmRole(req.role());
        OffsetDateTime expiresAt = validateExpiresAt(req.expiresAt());
        List<String> scopes = normalizeScopesForRole(req.scopes(), role);

        List<Map<String, Object>> memberRows = jdbc.queryForList(
                "select 1 from organization_memberships where organization_id = ? and user_id = ?",
                orgId, targetUserId);
        if (memberRows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "member not found in organization");
        }
        upsertFarmMembership(farmId, targetUserId, role, scopes, Boolean.TRUE.equals(req.active()), expiresAt, callerId);
    }

    /**
     * Transactionally claims all pending DB invites matching the signed-in user's normalized email.
     * Idempotent: once accepted, subsequent bootstrap calls find zero pending invites.
     */
    @Transactional
    public int claimPendingInvites(UUID userId, String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()) return 0;
        String email = rawEmail.trim().toLowerCase(Locale.ROOT);
        List<Map<String, Object>> pending = jdbc.queryForList(
                "select id, organization_id, org_role, farm_id, farm_role, scopes"
                        + " from org_member_invites"
                        + " where email = ? and status = 'pending'"
                        + " and created_at >= now() - interval '14 days'"
                        + " for update",
                email);
        if (pending.isEmpty()) return 0;

        for (Map<String, Object> inv : pending) {
            UUID inviteId = (UUID) inv.get("id");
            UUID orgId = (UUID) inv.get("organization_id");
            String orgRole = (String) inv.get("org_role");
            UUID farmId = (UUID) inv.get("farm_id");
            String farmRole = (String) inv.get("farm_role");
            List<String> scopes = parseScopesObject(inv.get("scopes"));

            upsertOrgMembership(orgId, userId, orgRole);
            if (farmId != null) {
                String effectiveFarmRole = (farmRole != null && FARM_ROLES.contains(farmRole))
                        ? farmRole
                        : (FARM_ROLES.contains(orgRole) ? orgRole : "manager");
                upsertFarmMembership(farmId, userId, effectiveFarmRole, scopes, true, null, userId);
            }
            jdbc.update(
                    "update org_member_invites set status = 'accepted', accepted_at = now(), accepted_by = ?"
                            + " where id = ? and status = 'pending'",
                    userId, inviteId);
        }
        return pending.size();
    }

    private void requireOrgOwner(UUID userId, UUID orgId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select 1 from organization_memberships"
                        + " where organization_id = ? and user_id = ? and role = 'owner' and revoked_at is null",
                orgId, userId);
        if (rows.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
    }

    private void requireFarmInOrg(UUID farmId, UUID orgId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select 1 from farms where id = ? and organization_id = ?", farmId, orgId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "farm not found in organization");
        }
    }

    private void upsertOrgMembership(UUID orgId, UUID userId, String orgRole) {
        jdbc.update("insert into organization_memberships (organization_id, user_id, role)"
                        + " values (?, ?, ?)"
                        + " on conflict (organization_id, user_id)"
                        + " do update set role = excluded.role, revoked_at = null, revoked_by = null",
                orgId, userId, orgRole);
    }

    private void upsertFarmMembership(UUID farmId, UUID userId, String role, List<String> scopes, boolean active,
                                      OffsetDateTime expiresAt, UUID actorId) {
        String scopesLit = String.join(",", scopes);
        if (active) {
            jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes, expires_at)"
                            + " values (?, ?, ?, string_to_array(?, ','), ?)"
                            + " on conflict (farm_id, user_id)"
                            + " do update set role = excluded.role, scopes = excluded.scopes,"
                            + " expires_at = excluded.expires_at, revoked_at = null, revoked_by = null",
                    farmId, userId, role, scopesLit, expiresAt);
        } else {
            jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes, expires_at, revoked_at, revoked_by)"
                            + " values (?, ?, ?, string_to_array(?, ','), ?, now(), ?)"
                            + " on conflict (farm_id, user_id)"
                            + " do update set role = excluded.role, scopes = excluded.scopes,"
                            + " expires_at = excluded.expires_at, revoked_at = now(), revoked_by = excluded.revoked_by",
                    farmId, userId, role, scopesLit, expiresAt, actorId);
        }
    }

    static OffsetDateTime validateExpiresAt(OffsetDateTime expiresAt) {
        if (expiresAt != null && !expiresAt.isAfter(OffsetDateTime.now())) {
            throw new IllegalArgumentException("expiresAt must be in the future");
        }
        return expiresAt;
    }

    static List<String> normalizeScopesForRole(List<String> raw, String farmRole) {
        boolean empty = raw == null || raw.stream().filter(Objects::nonNull).map(String::trim).allMatch(String::isEmpty);
        if (empty) {
            if ("vet".equals(farmRole)) return List.of("livestock");
            if ("agronomist".equals(farmRole)) return List.of("crop", "water");
        }
        return normalizeScopes(raw);
    }

    static String normalizeEmail(String raw) {
        String email = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (email.isEmpty() || !email.contains("@") || email.startsWith("@") || email.endsWith("@")) {
            throw new IllegalArgumentException("valid email is required");
        }
        return email;
    }

    static String validateOrgRole(String role) {
        String r = role == null ? "" : role.trim();
        if (!ORG_ROLES.contains(r)) throw new IllegalArgumentException("invalid org role: " + r);
        return r;
    }

    static String validateFarmRole(String role) {
        String r = role == null ? "" : role.trim();
        if (!FARM_ROLES.contains(r)) throw new IllegalArgumentException("invalid farm role: " + r);
        return r;
    }

    static List<String> normalizeScopes(List<String> raw) {
        if (raw == null || raw.isEmpty()) return List.of("all");
        List<String> clean = raw.stream().filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();
        if (clean.isEmpty()) throw new IllegalArgumentException("scopes must not be empty");
        if (!MemberService.SCOPE_TOKENS.containsAll(clean)) throw new IllegalArgumentException("unknown scope");
        if (clean.contains("all") && clean.size() > 1) return List.of("all");
        return clean;
    }

    private static List<String> toScopes(Array array) throws SQLException {
        if (array == null) return List.of("all");
        String[] raw = (String[]) array.getArray();
        return raw.length == 0 ? List.of("all") : List.of(raw);
    }

    private static List<String> parseScopesObject(Object value) {
        if (value == null) return List.of("all");
        if (value instanceof Array sqlArray) {
            try {
                return toScopes(sqlArray);
            } catch (SQLException e) {
                return List.of("all");
            }
        }
        if (value instanceof String[] arr) {
            return arr.length == 0 ? List.of("all") : List.of(arr);
        }
        return List.of("all");
    }

    private static OffsetDateTime toOffsetDateTime(Object value) {
        if (value == null) return null;
        if (value instanceof OffsetDateTime odt) return odt;
        if (value instanceof java.sql.Timestamp ts) return ts.toInstant().atOffset(ZoneOffset.UTC);
        return null;
    }
}
