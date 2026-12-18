package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "calculation_results", autoResultMap = true)
public class CalculationResult extends BaseEntity {
    private UUID runId;
    private UUID farmId;
    private String moduleKey;
    private String subjectType;
    private UUID subjectId;
    private OffsetDateTime periodStart;
    private OffsetDateTime periodEnd;
    private String acceptanceStatus;
    private Boolean isLatestAccepted;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> outputs;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> flags;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> completeness;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Map<String, Object>> calculationTraceJson;
    private OffsetDateTime createdAt;
}
