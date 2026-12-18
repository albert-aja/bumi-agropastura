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
@TableName(value = "alert_transitions", autoResultMap = true)
public class AlertTransition extends BaseEntity {
    private UUID alertId;
    private String fromStatus;
    private String toStatus;
    private String actorType;
    private UUID actorUserId;
    private UUID runId;
    private String reason;
    private OffsetDateTime createdAt;
}
