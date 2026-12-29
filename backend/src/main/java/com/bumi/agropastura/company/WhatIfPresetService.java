package com.bumi.agropastura.company;

import com.bumi.agropastura.company.WhatIfPresetDtos.*;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/** Org-scoped saved what-if scenario presets (manager+ only, soft-archive on delete). */
@Service
@RequiredArgsConstructor
public class WhatIfPresetService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final ModuleConfigService modules;

    public List<WhatIfPresetDto> list(UUID userId, UUID orgId) {
        requireOrgManager(userId, orgId);
        modules.requireEnabled(orgId, "ag_business");
        return jdbc.query("""
                select id, organization_id, name, params_json::text, notes, created_by, created_at
                  from company_whatif_presets
                 where organization_id = ? and archived_at is null
                 order by created_at desc, name asc
                """, (rs, i) -> mapRow(rs), orgId);
    }

    @Transactional
    public WhatIfPresetDto create(UUID userId, UUID orgId, CreateWhatIfPresetRequest req) {
        requireOrgManager(userId, orgId);
        modules.requireEnabled(orgId, "ag_business");
        String trimmedName = req.name() == null ? "" : req.name().trim();
        if (trimmedName.isEmpty()) {
            throw new IllegalArgumentException("preset name must not be blank");
        }
        String notes = req.notes() == null || req.notes().isBlank() ? null : req.notes().trim();
        String paramsJson = writeJson(req.params());
        try {
            return jdbc.queryForObject("""
                    insert into company_whatif_presets (organization_id, name, params_json, notes, created_by)
                    values (?, ?, ?::jsonb, ?, ?)
                    returning id, organization_id, name, params_json::text, notes, created_by, created_at
                    """, (rs, i) -> mapRow(rs), orgId, trimmedName, paramsJson, notes, userId);
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "preset name already exists");
        }
    }

    @Transactional
    public void archive(UUID userId, UUID orgId, UUID presetId) {
        requireOrgManager(userId, orgId);
        modules.requireEnabled(orgId, "ag_business");
        int updated = jdbc.update("""
                update company_whatif_presets
                   set archived_at = now()
                 where id = ? and organization_id = ? and archived_at is null
                """, presetId, orgId);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "preset not found");
        }
    }

    void requireOrgManager(UUID userId, UUID orgId) {
        List<String> roles = jdbc.queryForList("""
                select role from organization_memberships
                 where organization_id = ? and user_id = ? and revoked_at is null
                """, String.class, orgId, userId);
        if (roles.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        Role role = Role.fromDb(roles.get(0));
        if (!role.atLeast(Role.MANAGER)) {
            throw new AccessDeniedException("access denied");
        }
    }

    private WhatIfPresetDto mapRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new WhatIfPresetDto(
                rs.getObject("id", UUID.class),
                rs.getObject("organization_id", UUID.class),
                rs.getString("name"),
                readParams(rs.getString(4)),
                rs.getString("notes"),
                rs.getObject("created_by", UUID.class),
                toUtcOffset(rs.getTimestamp("created_at")));
    }

    private WhatIfParamsDto readParams(String json) {
        try {
            return objectMapper.readValue(json, WhatIfParamsDto.class);
        } catch (Exception e) {
            throw new IllegalStateException("failed to parse preset params_json", e);
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("failed to serialize preset params_json", e);
        }
    }

    private static OffsetDateTime toUtcOffset(Timestamp ts) {
        return ts == null ? null : ts.toInstant().atOffset(ZoneOffset.UTC);
    }
}
