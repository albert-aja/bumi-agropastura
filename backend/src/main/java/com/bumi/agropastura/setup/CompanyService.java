package com.bumi.agropastura.setup;

import com.bumi.agropastura.dto.ApiDtos.OrganizationDto;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Redeems one-time setup codes, lists caller organizations, and lets owners create farms. */
@Service
@RequiredArgsConstructor
public class CompanyService {

    private static final String INVALID_MSG = "setup code is invalid or expired";

    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Transactional
    public UUID redeem(String code, String companyName, UUID userId) {
        String normalized = SetupCodes.normalize(code);
        if (normalized.isEmpty()) {
            throw new SetupException("SETUP_CODE_INVALID", INVALID_MSG);
        }
        String hash = SetupCodes.hash(normalized);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select id, expires_at, used_at, used_by, organization_id from setup_codes where code_hash = ? for update",
                hash);
        if (rows.isEmpty()) {
            throw new SetupException("SETUP_CODE_INVALID", INVALID_MSG);
        }
        Map<String, Object> row = rows.get(0);
        UUID codeId = (UUID) row.get("id");
        UUID usedBy = (UUID) row.get("used_by");
        UUID existingOrgId = (UUID) row.get("organization_id");
        OffsetDateTime expiresAt = toOffsetDateTime(row.get("expires_at"));

        if (usedBy != null) {
            // Same caller retrying after a lost response gets the same company back.
            if (userId.equals(usedBy)) {
                return existingOrgId;
            }
            throw new SetupException("SETUP_CODE_INVALID", INVALID_MSG);
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        if (expiresAt == null || expiresAt.isBefore(now)) {
            throw new SetupException("SETUP_CODE_INVALID", INVALID_MSG);
        }

        String trimmedName = companyName == null ? "" : companyName.trim();
        if (trimmedName.isEmpty()) {
            throw new IllegalArgumentException("companyName must not be blank");
        }

        // trg_orgs_default_modules seeds org_module_configs for the new organization.
        UUID orgId = jdbc.queryForObject(
                "insert into organizations (name) values (?) returning id",
                UUID.class, trimmedName);
        // Stay on water_balance@1 until v2 values are confirmed by an agronomist.
        jdbc.query("select pin_water_balance_v1(?)", rs -> {}, orgId);
        jdbc.update(
                "insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')",
                orgId, userId);
        jdbc.update(
                "update setup_codes set used_at = ?, used_by = ?, organization_id = ? where id = ?",
                now, userId, orgId, codeId);
        return orgId;
    }

    public List<OrganizationDto> listOrganizations(UUID userId) {
        return jdbc.query(
                "select o.id, o.name, om.role"
                        + " from organization_memberships om"
                        + " join organizations o on o.id = om.organization_id"
                        + " where om.user_id = ? and om.revoked_at is null"
                        + " order by o.name, o.id",
                (rs, i) -> new OrganizationDto(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("role")),
                userId);
    }

    @Transactional
    public UUID createFarm(UUID organizationId, SetupDtos.FarmCreateRequest req, UUID userId) {
        List<String> roles = jdbc.queryForList(
                "select role from organization_memberships where organization_id = ? and user_id = ? and revoked_at is null",
                String.class, organizationId, userId);
        if (roles.isEmpty() || !"owner".equals(roles.get(0))) {
            throw new AccessDeniedException("access denied");
        }
        if ((req.latitude() == null) != (req.longitude() == null)) {
            throw new IllegalArgumentException("latitude and longitude must be given together");
        }
        String tz = req.timezone().trim();
        Integer pgTz = jdbc.queryForObject(
                "select count(*) from pg_timezone_names where name = ?",
                Integer.class, tz);
        if (!ZoneId.getAvailableZoneIds().contains(tz) || pgTz == null || pgTz == 0) {
            throw new SetupException("TIMEZONE_UNKNOWN", "unknown time zone: " + tz);
        }
        return jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone, latitude, longitude, elevation_m)"
                        + " values (?, ?, ?, ?, ?, ?, ?) returning id",
                UUID.class, organizationId, req.code().trim(), req.name().trim(), tz,
                req.latitude(), req.longitude(), req.elevationM());
    }

    private static OffsetDateTime toOffsetDateTime(Object value) {
        if (value == null) return null;
        if (value instanceof OffsetDateTime odt) return odt;
        if (value instanceof java.sql.Timestamp ts) return ts.toInstant().atOffset(java.time.ZoneOffset.UTC);
        throw new IllegalStateException("unexpected timestamp type: " + value.getClass().getName());
    }
}
