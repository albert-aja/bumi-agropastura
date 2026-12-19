package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@TableName(value = "telemetry_readings", autoResultMap = true)
public class TelemetryReading {
    @TableId(type = IdType.AUTO)
    private Long id;
    private UUID farmId;
    private UUID deviceId;
    private String channel;
    private OffsetDateTime ts;
    private Integer seq;
    private BigDecimal value;
    private BigDecimal rawValue;
    private String unit;
    private String source;
    private String quality;
    private String rejectReason;
    private OffsetDateTime receivedAt;
}
