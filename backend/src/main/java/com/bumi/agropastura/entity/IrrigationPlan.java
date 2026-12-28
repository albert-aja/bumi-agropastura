package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "irrigation_plans", autoResultMap = true)
public class IrrigationPlan extends BaseEntity {
    private UUID farmId;
    private UUID zoneId;
    private UUID irrigationLineId;
    private LocalDate planDate;
    private BigDecimal plannedDepthMm;
    private LocalTime startTime;
    private BigDecimal durationMin;
    private String status;
    private String source;
    private UUID sourceSnapshotId;
    private String note;
    private UUID createdBy;
    private OffsetDateTime createdAt;
    private UUID cancelledBy;
    private OffsetDateTime cancelledAt;
    private String cancelReason;
    private UUID approvedBy;
    private OffsetDateTime approvedAt;
    private UUID rejectedBy;
    private OffsetDateTime rejectedAt;
    private String rejectReason;
    private UUID supersededByPlanId;
    private UUID supersededBy;
    private OffsetDateTime supersededAt;
    private String replaceReason;
}
