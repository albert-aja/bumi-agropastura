package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** An hourly prediction for one farm hour. Never an input to a calculation. */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("weather_hourly_forecasts")
public class WeatherHourlyForecast extends BaseEntity {
    private UUID farmId;
    private String provider;
    private OffsetDateTime forecastHour;
    private OffsetDateTime fetchedAt;
    private BigDecimal rainMm;
    private Integer rainProbPct;
    private BigDecimal windKmh;
}
