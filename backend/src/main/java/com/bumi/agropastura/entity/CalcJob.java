package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.*;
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
@TableName(value = "calc_jobs", autoResultMap = true)
public class CalcJob {
    @TableId(type = IdType.AUTO)
    private Long id;
    private UUID farmId;
    private String moduleKey;
    private String subjectType;
    private UUID subjectId;
    private LocalDate periodDate;
    private LocalDate originDate;
    private String reason;
    private String status;
    private Integer attempts;
    private String lastError;
    private UUID runId;
    private OffsetDateTime createdAt;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
}
