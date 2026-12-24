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
@TableName("fertilizer_stock_movements")
public class StockMovement extends BaseEntity {
    private UUID batchId;
    private UUID farmId;
    private UUID skuId;
    private String movementType;
    private BigDecimal quantity;
    private Integer packs;
    private UUID referenceId;
    private UUID recordedBy;
}
