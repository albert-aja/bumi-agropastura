package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "devices", autoResultMap = true)
public class Device extends BaseEntity {
    private UUID farmId;
    private UUID deviceTypeVersionId;
    private String serial;
    private String name;
    private String status;
    private Boolean isSimulated;
    private String keyHash;
    private OffsetDateTime keyRotatedAt;
    private OffsetDateTime createdAt;
}
