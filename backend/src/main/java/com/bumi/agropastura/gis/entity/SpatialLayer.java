package com.bumi.agropastura.gis.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import com.bumi.agropastura.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "spatial_layers", autoResultMap = true)
public class SpatialLayer extends BaseEntity {
    private UUID farmId;
    private String code;
    private String nameKey;
    private String layerGroup;
    private String sourceKind;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> styleJson;
    private Integer zOrder;
    private Boolean defaultVisible;
    private Integer minZoom;
    private Integer maxZoom;
    private OffsetDateTime createdAt;
}
