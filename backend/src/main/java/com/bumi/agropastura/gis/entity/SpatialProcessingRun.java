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
@TableName(value = "spatial_processing_runs", autoResultMap = true)
public class SpatialProcessingRun extends BaseEntity {
    private UUID farmId;
    private String pipelineKey;
    private String pipelineVersion;
    private UUID sourceDatasetId;
    private String status;
    private Integer attemptCount;
    private Integer maxAttempts;
    private String idempotencyKey;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> configJson;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> resultSummary;
    private String errorDetail;
    private UUID requestedBy;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
    private OffsetDateTime createdAt;
}
