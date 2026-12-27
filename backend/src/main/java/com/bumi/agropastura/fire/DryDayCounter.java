package com.bumi.agropastura.fire;

import java.time.LocalDate;
import java.util.Map;

/** Days without rain, counted back from yesterday. A day with no data is never counted as dry. */
public final class DryDayCounter {

    static final double WET_MM = 1.0;
    static final int WATCH_DAYS = 7;
    static final int HIGH_DAYS = 14;

    /** atLeast: the count stopped on a day with no data, so the real spell may be longer. */
    public record DryDays(int days, boolean atLeast, String level) {
    }

    private DryDayCounter() {
    }

    public static DryDays count(LocalDate today, Map<LocalDate, Double> rainMm) {
        return count(today, rainMm, WATCH_DAYS, HIGH_DAYS);
    }

    public static DryDays count(LocalDate today, Map<LocalDate, Double> rainMm, int watchDays, int highDays) {
        return count(today, rainMm, watchDays, highDays, WET_MM);
    }

    public static DryDays count(LocalDate today, Map<LocalDate, Double> rainMm, int watchDays, int highDays, double wetDayMm) {
        int days = 0;
        LocalDate day = today.minusDays(1);
        Double rain = rainMm.get(day);
        while (rain != null && rain < wetDayMm) {
            days++;
            day = day.minusDays(1);
            rain = rainMm.get(day);
        }
        boolean atLeast = rain == null;
        String level = days >= highDays ? "high" : days >= watchDays ? "watch"
                : atLeast && days == 0 ? "unknown" : "normal";
        return new DryDays(days, atLeast, level);
    }
}
