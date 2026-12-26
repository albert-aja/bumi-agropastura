package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.OrgModuleConfig;
import com.bumi.agropastura.mapper.OrgModuleConfigMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Tenant module feature flags stored in org_module_configs (post_production & commerce_b2b default false). */
@Service
@RequiredArgsConstructor
public class ModuleConfigService {

    private final OrgModuleConfigMapper configs;
    private final JdbcTemplate jdbc;

    /** Only an owner of that organization may switch a module; an unknown module is refused. */
    public void setEnabled(UUID userId, UUID organizationId, String moduleKey, boolean enabled) {
        if (jdbc.queryForList("select 1 from organization_memberships where organization_id = ? and user_id = ?"
                + " and role = 'owner'", organizationId, userId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        if (jdbc.update("update org_module_configs set enabled = ?, updated_by = ?, updated_at = now()"
                + " where organization_id = ? and module_key = ?", enabled, userId, organizationId, moduleKey) == 0) {
            throw new IllegalArgumentException("unknown module");
        }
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
