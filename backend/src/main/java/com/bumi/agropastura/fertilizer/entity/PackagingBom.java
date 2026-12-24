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
@TableName("fertilizer_packaging_boms")
public class PackagingBom extends BaseEntity {
    private UUID skuId;
    private UUID organizationId;
    private String kind;
    private String label;
    private BigDecimal quantityPerPack;
    private BigDecimal unitCost;
}
