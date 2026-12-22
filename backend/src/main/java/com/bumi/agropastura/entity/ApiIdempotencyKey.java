package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "api_idempotency_keys", autoResultMap = true)
public class ApiIdempotencyKey extends BaseEntity {
    private UUID farmId;
    private UUID userId;
    private String endpoint;
    private String idempotencyKey;
    private String requestHash;
    private Integer responseStatus;
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> responseBody;
    private OffsetDateTime createdAt;
}
