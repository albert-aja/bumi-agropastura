package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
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
@TableName(value = "calculation_runs", autoResultMap = true)
public class CalculationRun extends BaseEntity {
    private UUID farmId;
    private UUID zoneId;
    private Integer moduleVersion;
    private String subjectType;
    private UUID subjectId;
    private LocalDate calcDate;
    private String module;
    private UUID calcConfigVersionId;
    private String idempotencyKey;
    private String status;
    private UUID supersedesRunId;
    private UUID requestedBy;
    private String errorDetail;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
}
