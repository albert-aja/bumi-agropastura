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
@TableName(value = "anomaly_alerts", autoResultMap = true)
public class AnomalyAlert extends BaseEntity {
    private UUID farmId;
    private UUID zoneId;
    private String dedupKey;
    private String code;
    private String severity;
    private String status;
    private String message;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> details;
    private LocalDate firstSeenDate;
    private LocalDate lastSeenDate;
    private Integer occurrenceCount;
    private UUID openedByRunId;
    private UUID lastRunId;
    private OffsetDateTime createdAt;
    private OffsetDateTime resolvedAt;
}
