package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.bumi.agropastura.typehandler.UuidArrayTypeHandler;
import lombok.Data;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Data
@TableName(value = "telemetry_features", autoResultMap = true)
public class TelemetryFeature {
    @TableId(type = IdType.AUTO)
    private Long id;
    private UUID farmId;
    private String subjectType;
    private UUID subjectId;
    private String channel;
    private String periodType;
    private OffsetDateTime periodStart;
    private OffsetDateTime periodEnd;
    private Integer revision;
    private Boolean isCurrent;
    private BigDecimal minValue;
    private BigDecimal maxValue;
    private BigDecimal meanValue;
    private BigDecimal sumValue;
    private BigDecimal timeAboveMin;
    private Integer sampleCount;
    private BigDecimal expectedCount;
    private BigDecimal completeness;
    private String quality;
    @TableField(typeHandler = UuidArrayTypeHandler.class)
    private List<UUID> deviceIds;
    private Long firstReadingId;
    private Long lastReadingId;
    private OffsetDateTime createdAt;
}
