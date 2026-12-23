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
@TableName("fertilizer_skus")
public class Sku extends BaseEntity {
    private UUID organizationId;
    private String code;
    private String name;
    private String packType;
    private BigDecimal netQuantity;
    private String uomCode;
    private BigDecimal lossPct;
    private UUID createdBy;
}
