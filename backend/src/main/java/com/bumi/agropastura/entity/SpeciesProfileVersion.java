package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import com.bumi.agropastura.entity.handler.StringArrayTypeHandler;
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
@TableName(value = "species_profile_versions", autoResultMap = true)
public class SpeciesProfileVersion extends BaseEntity {
    private UUID speciesProfileId;
    private Integer version;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> params;
    private String notes;
    private String trackingMode;
    private String trackingUnit;
    private Boolean usesFeed;
    private String feedMode;
    private String harvestMode;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private String[] outputTypes;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private String[] allowedEventTypes;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private String[] enabledCalcModules;
    private Integer gestationDays;
    private Integer oestrousCycleDays;
    private Integer weaningAgeDays;
    private Integer pointOfLayDays;
    private Integer peakLayDays;
    private Integer cullingDays;
    private Integer incubationDays;
    private OffsetDateTime createdAt;
}
