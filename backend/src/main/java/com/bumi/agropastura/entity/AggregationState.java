package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** Single-row watermark table (id is always 1). */
@Data
@TableName(value = "aggregation_state", autoResultMap = true)
public class AggregationState {
    @TableId(type = IdType.INPUT)
    private Integer id;
    private OffsetDateTime lastReceivedAt;
    private OffsetDateTime lastHourEnd;
}
