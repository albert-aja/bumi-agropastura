package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@TableName("weather_sync_status")
public class WeatherSyncStatus {
    @TableId(type = IdType.INPUT)
    private UUID farmId;
    private String provider;
    private OffsetDateTime lastFetchedAt;
    private LocalDate lastActualsDate;
    private String lastStatus;
    private String lastError;
}
