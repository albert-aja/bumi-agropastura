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
@TableName(value = "spatial_assets", autoResultMap = true)
public class SpatialAsset extends BaseEntity {
    private UUID farmId;
    private UUID hierarchyNodeId;
    private String assetCategory;
    private String code;
    private String name;
    private String linkedTable;
    private UUID linkedId;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> attributes;
    private String status;
    private UUID createdBy;
    private OffsetDateTime createdAt;
}
