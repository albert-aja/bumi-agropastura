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
@TableName(value = "water_balance_snapshots", autoResultMap = true)
public class WaterBalanceSnapshot extends BaseEntity {
    private UUID runId;
    private UUID farmId;
    private UUID zoneId;
    private LocalDate snapshotDate;
    private String acceptanceStatus;
    private Boolean isLatestAccepted;
    /** water_balance version that wrote the row (null on insert = database default 1). */
    private Integer moduleVersion;
    private BigDecimal openingMm;
    private BigDecimal closingMm;
    private String waterStatus;
    private BigDecimal plannedIrrigationMm;
    private BigDecimal actualIrrigationMm;
    private BigDecimal effectiveIrrigationMm;
    /** De carried to the next day (version 2); null = unknown. */
    private BigDecimal surfaceDepletionCloseMm;
    private BigDecimal surfaceWettedFraction;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> inputs;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> outputs;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> completeness;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> activeFlagsJson;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Map<String, Object>> calculationTraceJson;
    private OffsetDateTime createdAt;
}
