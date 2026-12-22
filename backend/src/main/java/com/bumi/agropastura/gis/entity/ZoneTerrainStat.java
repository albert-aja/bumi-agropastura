package com.bumi.agropastura.gis.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.bumi.agropastura.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "zone_terrain_stats")
public class ZoneTerrainStat extends BaseEntity {
    private UUID farmId;
    private UUID runId;
    private UUID terrainDatasetId;
    private UUID zoneId;
    private UUID spatialFeatureVersionId;
    private Boolean isCurrent;
    private BigDecimal elevationMinM;
    private BigDecimal elevationMaxM;
    private BigDecimal elevationMeanM;
    private BigDecimal elevationReliefM;
    private BigDecimal slopeMeanDeg;
    private BigDecimal slopeMaxDeg;
    private BigDecimal slopeMeanPct;
    private String slopeClass;
    private BigDecimal aspectMeanDeg;
    private String aspectCardinal;
    private BigDecimal twiMean;
    private BigDecimal twiMax;
    private BigDecimal flowAccumulationMax;
    private String drainageClass;
    private String runoffRiskClass;
    private Integer sampleCount;
    private String samplingMethod;
    private OffsetDateTime createdAt;
}
