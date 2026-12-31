package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.bumi.agropastura.entity.handler.StringArrayTypeHandler;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "farm_memberships", autoResultMap = true)
public class FarmMembership extends BaseEntity {
    private UUID farmId;
    private UUID userId;
    private String role;
    @TableField(typeHandler = StringArrayTypeHandler.class)
    private String[] scopes;
    private OffsetDateTime createdAt;
    private OffsetDateTime revokedAt;
    private UUID revokedBy;
    private OffsetDateTime expiresAt;
}
