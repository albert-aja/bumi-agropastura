package com.bumi.agropastura.fertilizer.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.bumi.agropastura.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("fertilizer_batches")
public class FertilizerBatch extends BaseEntity {
    private UUID organizationId;
    private UUID farmId;
    private String batchCode;
    private String form;
    private String uomCode;
    private LocalDate startedOn;
    private BigDecimal inputQuantity;
    private BigDecimal outputQuantity;
    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private BigDecimal yieldPct;
    @TableField("est_n_pct")
    private BigDecimal estNPct;
    @TableField("est_p_pct")
    private BigDecimal estPPct;
    @TableField("est_k_pct")
    private BigDecimal estKPct;
    private BigDecimal inputCost;
    private BigDecimal laborCost;
    private BigDecimal freightCost;
    private BigDecimal unitCost;
    private String disposition;
    private UUID traceLotId;
    private UUID createdBy;
    /** What P and K are counted as: element, oxide, or null when not known. */
    private String pkUnit;
}
