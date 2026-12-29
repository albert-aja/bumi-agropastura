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
@TableName(value = "calc_config_versions", autoResultMap = true)
public class CalcConfigVersion extends BaseEntity {
    private UUID organizationId;   // null = global default
    private String module;
    private Integer version;
    private Integer revision;
    private UUID supersedesId;
    private LocalDate effectiveFrom;
    private Integer moduleVersion;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> config;
    private String notes;
    private OffsetDateTime createdAt;
}
