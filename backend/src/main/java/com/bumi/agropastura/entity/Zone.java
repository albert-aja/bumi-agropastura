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
@TableName(value = "zones", autoResultMap = true)
public class Zone extends BaseEntity {
    private UUID farmId;
    private UUID blockId;
    private String code;
    private String name;
    private String zoneType;
    private BigDecimal areaM2;
    private UUID soilProfileVersionId;
    private Boolean isActive;
    private OffsetDateTime createdAt;
}
