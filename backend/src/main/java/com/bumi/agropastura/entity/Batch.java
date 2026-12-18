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
@TableName(value = "batches", autoResultMap = true)
public class Batch extends BaseEntity {
    private UUID farmId;
    private UUID zoneId;
    private String subareaKey;
    private UUID cropProfileVersionId;
    private String status;
    private LocalDate startDate;
    private LocalDate endDate;
    private String stage;
    private LocalDate stageUpdatedOn;
    private UUID createdBy;
    private OffsetDateTime createdAt;
}
