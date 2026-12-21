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
@TableName(value = "hydraulic_edges", autoResultMap = true)
public class HydraulicEdge extends BaseEntity {
    private UUID farmId;
    private String code;
    private String name;
    private String edgeKind;
    private UUID fromNodeId;
    private UUID toNodeId;
    private UUID linkedIrrigationLineId;
    private UUID spatialAssetId;
    private BigDecimal diameterMm;
    private BigDecimal ratedFlowLMin;
    private BigDecimal allocationFraction;
    private String status;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> metadata;
    private UUID createdBy;
    private OffsetDateTime createdAt;
}
