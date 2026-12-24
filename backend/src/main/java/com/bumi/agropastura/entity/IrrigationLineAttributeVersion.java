package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Immutable, effective-dated line attributes: method, wetted fraction f_w, water EC. Null = unknown. */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "irrigation_line_attribute_versions", autoResultMap = true)
public class IrrigationLineAttributeVersion extends BaseEntity {
    private UUID farmId;
    private UUID irrigationLineId;
    private LocalDate effectiveFrom;
    private String method;
    private BigDecimal wettedFraction;
    private BigDecimal waterEcDsM;
    private UUID createdBy;
    private BigDecimal nominalPressureKpa;
    private String notes;
    private OffsetDateTime createdAt;
}
