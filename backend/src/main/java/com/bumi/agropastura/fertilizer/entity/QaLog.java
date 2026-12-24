package com.bumi.agropastura.fertilizer.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.bumi.agropastura.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("fertilizer_qa_logs")
public class QaLog extends BaseEntity {
    private UUID batchId;
    private UUID farmId;
    private LocalDate loggedOn;
    private Integer curingDays;
    private BigDecimal temperatureC;
    private BigDecimal moisturePct;
    private BigDecimal cnRatio;
    private String labCertificateRef;
    @TableField("lab_n_pct")
    private BigDecimal labNPct;
    @TableField("lab_p_pct")
    private BigDecimal labPPct;
    @TableField("lab_k_pct")
    private BigDecimal labKPct;
    private LocalDate expiresOn;
    private UUID loggedBy;
    /** Set by the database (clock_timestamp). */
    private OffsetDateTime createdAt;
}
