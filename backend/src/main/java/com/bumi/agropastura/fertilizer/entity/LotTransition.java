package com.bumi.agropastura.fertilizer.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.bumi.agropastura.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("fertilizer_lot_transitions")
public class LotTransition extends BaseEntity {
    private UUID batchId;
    private UUID farmId;
    private String fromDisposition;
    private String toDisposition;
    private String reason;
    private UUID qaLogId;
    private UUID policyVersionId;
    private UUID changedBy;
}
