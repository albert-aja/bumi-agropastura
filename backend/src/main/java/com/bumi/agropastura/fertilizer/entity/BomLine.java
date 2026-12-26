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
@TableName("fertilizer_bom_lines")
public class BomLine extends BaseEntity {
    private UUID batchId;
    private UUID farmId;
    private String sourceKind;
    private String itemLabel;
    private UUID sourceTraceLotId;
    private BigDecimal quantity;
    private BigDecimal unitCost;
    @TableField("n_pct")
    private BigDecimal nPct;
    @TableField("p_pct")
    private BigDecimal pPct;
    @TableField("k_pct")
    private BigDecimal kPct;
    private String pkBasis;
}
