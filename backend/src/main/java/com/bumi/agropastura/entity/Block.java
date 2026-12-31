package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "blocks", autoResultMap = true)
public class Block extends BaseEntity {
    private UUID farmId;
    private String code;
    private String name;
    private BigDecimal areaM2;
    private Integer plantingYear;
    private Integer targetRotationDays;
    private Integer palmCount;
    private String ownershipMode;
    private UUID partnerId;
    private OffsetDateTime createdAt;
}
