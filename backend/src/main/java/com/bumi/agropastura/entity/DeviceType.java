package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "device_types", autoResultMap = true)
public class DeviceType extends BaseEntity {
    private String code;
    private String name;
}
