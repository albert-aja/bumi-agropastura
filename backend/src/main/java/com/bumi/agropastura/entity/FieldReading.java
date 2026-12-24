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
@TableName(value = "field_readings", autoResultMap = true)
public class FieldReading extends BaseEntity {
    private UUID farmId;
    private UUID zoneId;
    private LocalDate readingDate;
    private Integer revision;
    private Boolean isCurrent;
    private BigDecimal rainfallMm;
    private String rainfallSource;
    private String rainfallQuality;
    private BigDecimal tempMaxC;
    private String tempMaxSource;
    private String tempMaxQuality;
    private BigDecimal et0Mm;
    private String et0Source;
    private String et0Quality;
    private BigDecimal soilMoistureMm;
    private String soilMoistureSource;
    private String soilMoistureQuality;
    // optional water_balance@2 inputs; quality null = never reported
    private BigDecimal tempMinC;
    private String tempMinSource;
    private String tempMinQuality;
    private BigDecimal rhMeanPct;
    private String rhMeanSource;
    private String rhMeanQuality;
    /** Forecast ET0 of the day after readingDate. */
    private BigDecimal et0ForecastMm;
    private String et0ForecastSource;
    private String et0ForecastQuality;
    private UUID recordedBy;
    private OffsetDateTime createdAt;
}
