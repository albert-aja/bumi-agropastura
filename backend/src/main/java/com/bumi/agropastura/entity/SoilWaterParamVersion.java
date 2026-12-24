package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Immutable, effective-dated surface evaporation parameters (REW, TEW) of a soil profile. */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "soil_water_param_versions", autoResultMap = true)
public class SoilWaterParamVersion extends BaseEntity {
    private UUID soilProfileId;
    private LocalDate effectiveFrom;
    private BigDecimal rewMm;
    private BigDecimal tewMm;
    private String notes;
    private OffsetDateTime createdAt;
}
