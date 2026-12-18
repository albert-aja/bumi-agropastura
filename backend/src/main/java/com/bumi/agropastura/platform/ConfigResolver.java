package com.bumi.agropastura.platform;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.CalcConfigVersion;
import com.bumi.agropastura.mapper.CalcConfigVersionMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/** Picks the config (and thereby module version) in force on a date: latest effective_from <= date, ties by version. */
@Component
@RequiredArgsConstructor
public class ConfigResolver {

    private final CalcConfigVersionMapper configs;

    public CalcConfigVersion resolve(String moduleKey, LocalDate date) {
        CalcConfigVersion cfg = configs.selectOne(new LambdaQueryWrapper<CalcConfigVersion>()
                .eq(CalcConfigVersion::getModule, moduleKey).le(CalcConfigVersion::getEffectiveFrom, date)
                .orderByDesc(CalcConfigVersion::getEffectiveFrom).orderByDesc(CalcConfigVersion::getVersion)
                .last("limit 1"));
        if (cfg == null) {
            throw new IllegalStateException("no calc_config_versions row for " + moduleKey + " effective on " + date);
        }
        return cfg;
    }
}
