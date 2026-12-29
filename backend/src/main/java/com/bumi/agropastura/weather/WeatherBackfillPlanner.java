package com.bumi.agropastura.weather;

import java.time.LocalDate;
import java.util.Optional;

/**
 * Computes the completed farm-local date range to backfill for daily weather actuals.
 * Never returns today or future dates, and clamps newly created or long-offline farms to {@code backfillMaxDays}.
 */
public final class WeatherBackfillPlanner {

    public record DateRange(LocalDate startDate, LocalDate endDate) {}

    private WeatherBackfillPlanner() {}

    /**
     * @param lastActualsDate last farm-local date successfully imported (nullable for a brand-new farm)
     * @param todayFarmLocal  current date in the farm's IANA timezone
     * @param backfillMaxDays max lookback days including yesterday; values {@code <= 1} disable multi-day backfill
     * @return inclusive {@code [startDate, endDate]} to fetch and import, or empty when already caught up
     */
    public static Optional<DateRange> plan(LocalDate lastActualsDate, LocalDate todayFarmLocal, int backfillMaxDays) {
        LocalDate yesterday = todayFarmLocal.minusDays(1);
        if (lastActualsDate != null && !lastActualsDate.isBefore(yesterday)) {
            return Optional.empty();
        }
        if (backfillMaxDays <= 1) {
            return Optional.of(new DateRange(yesterday, yesterday));
        }
        LocalDate clampStart = yesterday.minusDays(backfillMaxDays - 1L);
        LocalDate start = lastActualsDate == null ? clampStart : lastActualsDate.plusDays(1);
        if (start.isBefore(clampStart)) {
            start = clampStart;
        }
        if (start.isAfter(yesterday)) {
            return Optional.empty();
        }
        return Optional.of(new DateRange(start, yesterday));
    }
}
