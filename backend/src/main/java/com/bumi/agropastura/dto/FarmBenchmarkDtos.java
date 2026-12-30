package com.bumi.agropastura.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Multi-farm benchmark and weekly/seasonal trend DTOs.
 * Missing or zero-denominator metrics stay {@code null} (never coerced to {@code 0}).
 */
public final class FarmBenchmarkDtos {

    private FarmBenchmarkDtos() {}

    public record FarmBenchmarkRowDto(
            UUID farmId,
            String farmCode,
            String farmName,
            int zones,
            BigDecimal mappedAreaHa,
            int activeAlerts,
            BigDecimal alertsPer100Ha,
            BigDecimal waterStressPct,
            BigDecimal sensorStalenessPct,
            BigDecimal completenessPct
    ) {}

    public record FarmBenchmarkDto(
            LocalDate asOfDate,
            int farmCount,
            List<FarmBenchmarkRowDto> farms
    ) {}

    public record FarmTrendBucketDto(
            UUID farmId,
            String farmCode,
            String farmName,
            LocalDate bucketStart,
            LocalDate bucketEnd,
            String bucketLabel,
            BigDecimal alertsPer100Ha,
            BigDecimal waterStressPct,
            BigDecimal sensorStalenessPct,
            BigDecimal completenessPct
    ) {}

    public record FarmBenchmarkTrendsDto(
            String granularity,
            int weeks,
            LocalDate fromDate,
            LocalDate toDate,
            List<FarmTrendBucketDto> series
    ) {}
}
