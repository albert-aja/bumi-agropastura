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
@TableName(value = "farms", autoResultMap = true)
public class Farm extends BaseEntity {
    private UUID organizationId;
    private String code;
    private String name;
    private String timezone;
    private BigDecimal latitude;
    private BigDecimal longitude;
    private BigDecimal elevationM;
    private Integer utmSrid;
    private String provinceCode;
    private Boolean enforceNonOverlappingZones;
    private OffsetDateTime createdAt;
}
