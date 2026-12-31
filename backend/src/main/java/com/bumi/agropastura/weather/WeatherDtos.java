package com.bumi.agropastura.weather;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class WeatherDtos {

    private WeatherDtos() {}

    public record WeatherForecastDayDto(LocalDate date, BigDecimal rainMm, Integer rainProbPct, BigDecimal tempMaxC,
                                        BigDecimal tempMinC, BigDecimal rhMeanPct, BigDecimal windMaxKmh,
                                        BigDecimal et0FaoMm, Integer weatherCode) {}

    public record WeatherForecastHourDto(OffsetDateTime time, BigDecimal rainMm, Integer rainProbPct,
                                         BigDecimal windKmh) {}

    public record WeatherForecastResponseDto(UUID farmId, boolean hasCoordinates, String provider,
                                             OffsetDateTime fetchedAt, String lastStatus, String lastError,
                                             List<WeatherForecastDayDto> days,
                                             List<WeatherForecastHourDto> hours) {}
}
