package com.bumi.agropastura.gis.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import com.bumi.agropastura.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "satellite_observations", autoResultMap = true)
public class SatelliteObservation extends BaseEntity {
    private UUID farmId;
    private String sceneId;
    private String satellite;
    private String productLevel;
    private LocalDate observationDate;
    private OffsetDateTime acquiredAt;
    private BigDecimal cloudCoverPct;
    private BigDecimal resolutionM;
    private String stacItemUrl;
    private String sourceUri;
    private String tileUrlTemplate;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> bandSamplesJson;
    private String processingStatus;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> metadata;
    private UUID createdBy;
    private OffsetDateTime createdAt;
}
