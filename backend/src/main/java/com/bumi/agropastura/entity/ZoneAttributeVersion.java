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
@TableName(value = "zone_attribute_versions", autoResultMap = true)
public class ZoneAttributeVersion extends BaseEntity {
    private UUID farmId;
    private UUID zoneId;
    private LocalDate effectiveFrom;
    private BigDecimal exposureIndex;
    private BigDecimal fCover;
    private String notes;
    private UUID createdBy;
    private OffsetDateTime createdAt;
}
