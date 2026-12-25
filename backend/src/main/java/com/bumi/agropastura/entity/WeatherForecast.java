package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A prediction for one farm day. Never an input to a calculation. */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("weather_forecasts")
public class WeatherForecast extends BaseEntity {
    private UUID farmId;
    private String provider;
    private LocalDate forecastDate;
    private OffsetDateTime fetchedAt;
    private BigDecimal rainMm;
    private Integer rainProbPct;
    private BigDecimal tempMaxC;
    private BigDecimal tempMinC;
    private BigDecimal rhMeanPct;
    private BigDecimal windMaxKmh;
    private BigDecimal et0FaoMm;
    private Integer weatherCode;
}
