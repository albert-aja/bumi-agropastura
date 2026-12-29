package com.bumi.agropastura.fertilizer.entity;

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
@TableName("fertilizer_nutrient_credits")
public class NutrientCredit extends BaseEntity {
    private UUID farmId;
    private UUID blockId;
    private UUID batchId;
    /** Set instead of {@link #batchId} when manure or digestate was spread without a batch. */
    private UUID manureLotId;
    private UUID internalTransferId;
    private LocalDate creditDate;
    @TableField("n_kg")
    private BigDecimal nKg;
    @TableField("p_kg")
    private BigDecimal pKg;
    @TableField("k_kg")
    private BigDecimal kKg;
    private String basis;
    /** What P and K are counted as: element, oxide, or null when not known. */
    private String pkUnit;
}
