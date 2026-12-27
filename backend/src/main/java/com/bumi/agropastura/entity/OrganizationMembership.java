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
@TableName(value = "organization_memberships", autoResultMap = true)
public class OrganizationMembership extends BaseEntity {
    private UUID organizationId;
    private UUID userId;
    private String role;
    private OffsetDateTime createdAt;
    private OffsetDateTime revokedAt;
    private UUID revokedBy;
}
