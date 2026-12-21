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
@TableName(value = "spatial_hierarchy_nodes", autoResultMap = true)
public class SpatialHierarchyNode extends BaseEntity {
    private UUID farmId;
    private UUID parentId;
    private String nodeType;
    private String code;
    private String name;
    private String linkedTable;
    private UUID linkedId;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> metadata;
    private Boolean isActive;
    private UUID createdBy;
    private OffsetDateTime createdAt;
}
