package com.bumi.agropastura.gis.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import com.bumi.agropastura.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "water_sources", autoResultMap = true)
public class WaterSource extends BaseEntity {
    private UUID farmId;
    private String code;
    private String name;
    private String sourceType;
    private BigDecimal capacityM3;
    private BigDecimal reliableFlowLMin;
    private String status;
    private UUID spatialAssetId;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> metadata;
    private UUID createdBy;
    private OffsetDateTime createdAt;
}
