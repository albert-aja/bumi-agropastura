package com.bumi.agropastura.gis.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.bumi.agropastura.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "vegetation_index_results")
public class VegetationIndexResult extends BaseEntity {
    private UUID farmId;
    private UUID observationId;
    private UUID runId;
    private UUID zoneId;
    private UUID spatialFeatureVersionId;
    private LocalDate observationDate;
    private Boolean isLatest;
    private String observationQuality;
    private BigDecimal validPixelRatio;
    private BigDecimal cloudMaskedPct;
    private BigDecimal ndviMean;
    private BigDecimal ndviMin;
    private BigDecimal ndviMax;
    private BigDecimal ndviStd;
    private BigDecimal ndwiMean;
    private BigDecimal ndwiMin;
    private BigDecimal ndwiMax;
    private BigDecimal eviMean;
    private BigDecimal eviMin;
    private BigDecimal eviMax;
    private BigDecimal suggestedFCover;
    private String advisoryNote;
    private Integer sampleCount;
    private OffsetDateTime createdAt;
}
