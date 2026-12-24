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
@TableName("fertilizer_reservations")
public class Reservation extends BaseEntity {
    private UUID organizationId;
    private UUID farmId;
    private UUID batchId;
    private String type;
    private UUID blockId;
    private String customerRef;
    private UUID skuId;
    private Integer packs;
    private BigDecimal quantity;
    private BigDecimal fulfilledQuantity;
    private BigDecimal freightCost;
    private LocalDate neededBy;
    private String status;
    private UUID createdBy;
}
