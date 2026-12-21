package com.bumi.agropastura.gis.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import com.bumi.agropastura.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "hydraulic_nodes", autoResultMap = true)
public class HydraulicNode extends BaseEntity {
    private UUID farmId;
    private String nodeKind;
    private String code;
    private String name;
    private String linkedTable;
    private UUID linkedId;
    private UUID spatialAssetId;
    private BigDecimal elevationM;
    private String status;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> metadata;
    private UUID createdBy;
    private OffsetDateTime createdAt;
}
