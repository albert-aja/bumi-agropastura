package com.bumi.agropastura.platform;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.CalcConfigVersion;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.mapper.CalcConfigVersionMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.UUID;

/** Picks the config (and thereby module version) in force on a date: latest effective_from <= date, ties by version. */
@Component
@RequiredArgsConstructor
public class ConfigResolver {

    private final CalcConfigVersionMapper configs;
    private final FarmMapper farms;

    /**
     * The config in force on {@code date} for an organization: the latest effective_from wins; on the same date the
     * organization's own row beats the global one, then the higher version. So a newer global default replaces an
     * older organization override.
     *
     * @param organizationId null = global rows only
     */
    /** Same precedence as {@link #resolve}, returning {@code Optional.empty()} when no row exists. */
    public java.util.Optional<CalcConfigVersion> resolveOptional(String moduleKey, LocalDate date, UUID organizationId) {
        LambdaQueryWrapper<CalcConfigVersion> q = new LambdaQueryWrapper<CalcConfigVersion>()
                .eq(CalcConfigVersion::getModule, moduleKey).le(CalcConfigVersion::getEffectiveFrom, date);
        if (organizationId == null) q.isNull(CalcConfigVersion::getOrganizationId);
        else q.and(w -> w.isNull(CalcConfigVersion::getOrganizationId)
                .or().eq(CalcConfigVersion::getOrganizationId, organizationId));
        return java.util.Optional.ofNullable(configs.selectOne(
                q.last("order by effective_from desc, organization_id nulls last, revision desc, created_at desc, id desc limit 1")));
    }

    /** Same precedence, among the rows of one module version only: for a caller that picks the version itself. */
    public CalcConfigVersion resolveVersion(String moduleKey, int moduleVersion, LocalDate date, UUID organizationId) {
        LambdaQueryWrapper<CalcConfigVersion> q = new LambdaQueryWrapper<CalcConfigVersion>()
                .eq(CalcConfigVersion::getModule, moduleKey).eq(CalcConfigVersion::getModuleVersion, moduleVersion)
                .le(CalcConfigVersion::getEffectiveFrom, date);
        if (organizationId == null) q.isNull(CalcConfigVersion::getOrganizationId);
        else q.and(w -> w.isNull(CalcConfigVersion::getOrganizationId)
                .or().eq(CalcConfigVersion::getOrganizationId, organizationId));
        CalcConfigVersion row = configs.selectOne(
                q.last("order by effective_from desc, organization_id nulls last, version desc limit 1"));
        if (row == null) throw new IllegalStateException(
                "no calc_config_versions row for " + moduleKey + "@" + moduleVersion + " effective on " + date);
        return row;
    }

    public CalcConfigVersion resolve(String moduleKey, LocalDate date, UUID organizationId) {
        return resolveOptional(moduleKey, date, organizationId)
                .orElseThrow(() -> new IllegalStateException("no calc_config_versions row for " + moduleKey + " effective on " + date));
    }

    /** {@link #resolve} for the organization that owns the farm. */
    public CalcConfigVersion resolveForFarm(String moduleKey, LocalDate date, UUID farmId) {
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new IllegalStateException("farm " + farmId + " not found");
        return resolve(moduleKey, date, farm.getOrganizationId());
    }
}
