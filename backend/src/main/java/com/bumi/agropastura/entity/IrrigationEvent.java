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
@TableName(value = "irrigation_events", autoResultMap = true)
public class IrrigationEvent extends BaseEntity {
    private UUID farmId;
    private UUID zoneId;
    private UUID irrigationLineId;
    private UUID planId;
    private LocalDate eventDate;
    private OffsetDateTime startedAt;
    private BigDecimal durationMin;
    private BigDecimal volumeL;
    private String source;
    private String quality;
    private Boolean isVoided;
    private UUID recordedBy;
    private OffsetDateTime createdAt;
}
