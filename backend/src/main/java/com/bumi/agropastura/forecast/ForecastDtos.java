package com.bumi.agropastura.forecast;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Read-only DTOs for H3 Slice 10 forecasts (with ranges) and unusual-value risk flags. */
public final class ForecastDtos {
    private ForecastDtos() {}

    public record StreamForecastDto(
            String stream,
            String unit,
            int lookbackDays,
            int horizonDays,
            int sampleCount,
            int spanDays,
            boolean sufficientData,
            String reason,
            BigDecimal lowEstimate,
            BigDecimal midEstimate,
            BigDecimal highEstimate,
            BigDecimal recentWeeklyAvg,
            BigDecimal trendPct
    ) {}

    public record UnusualValueFlagDto(
            String flagId,
            String category,
            String code,
            String severity,
            LocalDate observedOn,
            String entityLabel,
            BigDecimal observedValue,
            String expectedRange,
            String unit
    ) {}

    public record ForecastRiskSummaryDto(
            UUID farmId,
            LocalDate asOf,
            int lookbackDays,
            int horizonDays,
            List<StreamForecastDto> forecasts,
            int criticalFlagCount,
            int warningFlagCount,
            List<UnusualValueFlagDto> flags
    ) {}
}
