package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/** Immutable, effective-dated water_balance@2 parameters of a crop profile (keys: see migration 023). */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "crop_water_param_versions", autoResultMap = true)
public class CropWaterParamVersion extends BaseEntity {
    private UUID cropProfileId;
    private LocalDate effectiveFrom;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> params;
    private String notes;
    private OffsetDateTime createdAt;
}
