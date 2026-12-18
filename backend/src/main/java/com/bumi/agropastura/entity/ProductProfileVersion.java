package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.*;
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
@TableName(value = "product_profile_versions", autoResultMap = true)
public class ProductProfileVersion extends BaseEntity {
    private UUID productProfileId;
    private Integer version;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> params;
    private String notes;
    private OffsetDateTime createdAt;
}
