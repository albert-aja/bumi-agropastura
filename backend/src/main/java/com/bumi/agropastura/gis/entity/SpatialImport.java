package com.bumi.agropastura.gis.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import com.bumi.agropastura.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "spatial_imports", autoResultMap = true)
public class SpatialImport extends BaseEntity {
    private UUID farmId;
    private String fileName;
    private String format;
    private Integer detectedSrid;
    private String targetType;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> fieldMapping;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Map<String, Object>> stagedFeatures;
    private String status;
    private String idempotencyKey;
    private Integer featureCount;
    private Integer validCount;
    private Integer errorCount;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Map<String, Object>> validationReport;
    private UUID uploadedBy;
    private UUID committedBy;
    private OffsetDateTime committedAt;
    private UUID revertedBy;
    private OffsetDateTime revertedAt;
    private OffsetDateTime createdAt;
}
