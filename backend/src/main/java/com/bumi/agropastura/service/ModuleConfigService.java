package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.OrgModuleConfig;
import com.bumi.agropastura.mapper.OrgModuleConfigMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Tenant module feature flags stored in org_module_configs (opt-in modules default false). */
@Service
@RequiredArgsConstructor
public class ModuleConfigService {

    /** Matches seed_default_org_modules() in migrations 114 and 165. */
    public static final Set<String> OPT_IN_MODULES = Set.of(
            "post_production",
            "commerce_b2b",
            "aquaculture",
            "bioconversion_substrate",
            "iot_actuation"
    );

    public record OrgModuleConfigDto(
            String moduleKey,
            boolean enabled,
            boolean defaultEnabled,
            OffsetDateTime updatedAt,
            UUID updatedBy
    ) {}

    private final OrgModuleConfigMapper configs;
    private final JdbcTemplate jdbc;

    /** Organization managers and owners may read module switch state for their org. */
    public List<OrgModuleConfigDto> listModules(UUID userId, UUID organizationId) {
        if (jdbc.queryForList("select 1 from organization_memberships where organization_id = ? and user_id = ?"
                + " and revoked_at is null and role in ('owner', 'manager')", organizationId, userId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        List<OrgModuleConfig> rows = configs.selectList(new LambdaQueryWrapper<OrgModuleConfig>()
                .eq(OrgModuleConfig::getOrganizationId, organizationId)
                .orderByAsc(OrgModuleConfig::getModuleKey));
        return rows.stream().map(ModuleConfigService::toDto).toList();
    }

    /** Only an owner of that organization may switch a module; an unknown module is refused. */
    public OrgModuleConfigDto setEnabled(UUID userId, UUID organizationId, String moduleKey, boolean enabled) {
        if (jdbc.queryForList("select 1 from organization_memberships where organization_id = ? and user_id = ?"
                + " and revoked_at is null and role = 'owner'", organizationId, userId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        if (jdbc.update("update org_module_configs set enabled = ?, updated_by = ?, updated_at = now()"
                + " where organization_id = ? and module_key = ?", enabled, userId, organizationId, moduleKey) == 0) {
            throw new IllegalArgumentException("unknown module");
        }
        OrgModuleConfig updated = configs.selectOne(new LambdaQueryWrapper<OrgModuleConfig>()
                .eq(OrgModuleConfig::getOrganizationId, organizationId)
                .eq(OrgModuleConfig::getModuleKey, moduleKey));
        if (updated == null) {
            return new OrgModuleConfigDto(moduleKey, enabled, !OPT_IN_MODULES.contains(moduleKey), OffsetDateTime.now(), userId);
        }
        return toDto(updated);
    }

    private static OrgModuleConfigDto toDto(OrgModuleConfig row) {
        String key = row.getModuleKey();
        return new OrgModuleConfigDto(
                key,
                Boolean.TRUE.equals(row.getEnabled()),
                !OPT_IN_MODULES.contains(key),
                row.getUpdatedAt(),
                row.getUpdatedBy()
        );
    }

    public Map<String, Boolean> enabledModules(UUID organizationId) {
        List<OrgModuleConfig> rows = configs.selectList(new LambdaQueryWrapper<OrgModuleConfig>()
                .eq(OrgModuleConfig::getOrganizationId, organizationId)
                .orderByAsc(OrgModuleConfig::getModuleKey));
        Map<String, Boolean> out = new LinkedHashMap<>();
        for (OrgModuleConfig row : rows) {
            out.put(row.getModuleKey(), Boolean.TRUE.equals(row.getEnabled()));
        }
        return out;
    }

    public boolean isEnabled(UUID organizationId, String moduleKey) {
        OrgModuleConfig row = configs.selectOne(new LambdaQueryWrapper<OrgModuleConfig>()
                .eq(OrgModuleConfig::getOrganizationId, organizationId)
                .eq(OrgModuleConfig::getModuleKey, moduleKey));
        return row != null && Boolean.TRUE.equals(row.getEnabled());
    }

    public void requireEnabled(UUID organizationId, String moduleKey) {
        if (!isEnabled(organizationId, moduleKey)) {
            throw new AccessDeniedException("module not enabled: " + moduleKey);
        }
    }
}
