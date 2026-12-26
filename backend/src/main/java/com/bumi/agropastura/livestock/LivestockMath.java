package com.bumi.agropastura.livestock;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;

/** Pure herd performance formulas. No database. */
public final class LivestockMath {

    /** Typical gestation in days. Species that lay eggs or are not listed have no due date. */
    private static final Map<String, Integer> GESTATION_DAYS = Map.of(
            "cattle", 283, "buffalo", 310, "goat", 150, "sheep", 147,
            "pig", 114, "horse", 340, "rabbit", 31);

    private LivestockMath() {
    }

    public static LocalDate expectedDue(String species, LocalDate bredOn) {
        Integer days = GESTATION_DAYS.get(species);
        return days == null ? null : bredOn.plusDays(days);
    }

    /** Average daily gain in kg per head per day, or null when the two dates are not in order. */
    public static BigDecimal averageDailyGain(BigDecimal firstAvgKg, LocalDate firstOn,
                                              BigDecimal lastAvgKg, LocalDate lastOn) {
        long days = ChronoUnit.DAYS.between(firstOn, lastOn);
        if (days <= 0) {
            return null;
        }
        return lastAvgKg.subtract(firstAvgKg).divide(BigDecimal.valueOf(days), 4, RoundingMode.HALF_UP);
    }

    /** Feed conversion ratio (kg feed per kg gained), or null without feed or without gain. */
    public static BigDecimal feedConversion(BigDecimal feedKg, BigDecimal gainKg) {
        if (feedKg.signum() <= 0 || gainKg.signum() <= 0) {
            return null;
        }
        return feedKg.divide(gainKg, 3, RoundingMode.HALF_UP);
    }

    /** Whole age months between birth and target date. */
    public static Integer ageMonths(LocalDate birthDate, LocalDate targetDate) {
        if (birthDate == null || targetDate.isBefore(birthDate)) {
            return null;
        }
        long months = ChronoUnit.MONTHS.between(birthDate, targetDate);
        return (int) (birthDate.plusMonths(months + 1).isAfter(targetDate) ? months : months + 1);
    }

    /** Adds configured/observed daily gain over the remaining days. */
    public static BigDecimal projectedWeight(BigDecimal currentKg, BigDecimal adgKgDay, LocalDate weighedOn, LocalDate target) {
        if (currentKg == null || weighedOn == null || target.isBefore(weighedOn)) {
            return null;
        }
        long days = ChronoUnit.DAYS.between(weighedOn, target);
        return currentKg.add(adgKgDay.multiply(BigDecimal.valueOf(days))).setScale(3, RoundingMode.HALF_UP);
    }
}
