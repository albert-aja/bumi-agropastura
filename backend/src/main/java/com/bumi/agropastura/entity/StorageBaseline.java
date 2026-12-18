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
@TableName(value = "storage_baselines", autoResultMap = true)
public class StorageBaseline extends BaseEntity {
    private UUID farmId;
    private UUID zoneId;
    private LocalDate asOfDate;
    private BigDecimal storageMm;
    private String source;
    private String quality;
    private UUID recordedBy;
    private OffsetDateTime createdAt;
}
