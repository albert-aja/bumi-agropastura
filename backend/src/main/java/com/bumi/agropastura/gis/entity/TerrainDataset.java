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
@TableName(value = "terrain_datasets", autoResultMap = true)
public class TerrainDataset extends BaseEntity {
    private UUID farmId;
    private String code;
    private String name;
    private String datasetKind;
    private String sourceProvider;
    private String format;
    private Integer sourceSrid;
    private String verticalDatum;
    private BigDecimal resolutionM;
    private BigDecimal minElevationM;
    private BigDecimal maxElevationM;
    private String sourceUri;
    private String tileUrlTemplate;
    private String checksumSha256;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> gridPayload;
    private String status;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> metadata;
    private UUID createdBy;
    private OffsetDateTime createdAt;
}
