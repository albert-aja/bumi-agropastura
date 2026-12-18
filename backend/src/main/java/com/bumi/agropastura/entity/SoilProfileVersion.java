package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "soil_profile_versions", autoResultMap = true)
public class SoilProfileVersion extends BaseEntity {
    private UUID soilProfileId;
    private Integer version;
    private BigDecimal fieldCapacityMm;
    private BigDecimal wiltingPointMm;
    private BigDecimal maxDailyDrainageRateMm;
    private BigDecimal readilyAvailableFraction;
    private BigDecimal runoffFactor;
    private String notes;
    private OffsetDateTime createdAt;
}
