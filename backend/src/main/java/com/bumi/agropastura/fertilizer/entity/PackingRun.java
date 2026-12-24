package com.bumi.agropastura.fertilizer.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.bumi.agropastura.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("fertilizer_packing_runs")
public class PackingRun extends BaseEntity {
    private UUID batchId;
    private UUID farmId;
    private UUID skuId;
    private Integer packs;
    private BigDecimal bulkConsumed;
    private BigDecimal lossQuantity;
    private BigDecimal unitCostPerPack;
    private UUID packedBy;
}
