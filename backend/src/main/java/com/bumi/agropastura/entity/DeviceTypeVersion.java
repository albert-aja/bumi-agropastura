package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "device_type_versions", autoResultMap = true)
public class DeviceTypeVersion extends BaseEntity {
    private UUID deviceTypeId;
    private Integer version;
    /** Array of {channel, unit, min, max, agg[], threshold?}. */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Map<String, Object>> channels;
    private Integer sampleIntervalS;
    private Integer staleAfterMin;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> battery;
    private OffsetDateTime createdAt;
}
