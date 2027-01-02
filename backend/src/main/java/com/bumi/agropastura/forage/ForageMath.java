package com.bumi.agropastura.forage;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** Days of grazing left from measured grass. Growth is not counted. */
public final class ForageMath {

    private static final BigDecimal M2_PER_HA = new BigDecimal("10000");

    private ForageMath() {}

    /** {@code kgDmHeadDay} is null when nobody entered the need of this herd. */
    public record HerdNeed(int heads, BigDecimal kgDmHeadDay) {}

    /** {@code missing} names the first missing input; {@code daysLeft} is null exactly when it is set. */
    public record Result(BigDecimal usableKgDm, BigDecimal dailyNeedKgDm, BigDecimal daysLeft, String missing) {}

    public static Result daysLeft(BigDecimal forageKgDmHa, BigDecimal minResidualKgDmHa, BigDecimal areaM2,
                                  List<HerdNeed> herds) {
        // a herd without heads eats nothing, so its need does not matter
        List<HerdNeed> eating = herds.stream().filter(h -> h.heads() > 0).toList();

        BigDecimal usable = forageKgDmHa == null || minResidualKgDmHa == null || areaM2 == null ? null
                : forageKgDmHa.subtract(minResidualKgDmHa).max(BigDecimal.ZERO).multiply(areaM2)
                        .divide(M2_PER_HA, 2, RoundingMode.DOWN);
        BigDecimal need = eating.isEmpty() || eating.stream().anyMatch(h -> h.kgDmHeadDay() == null) ? null
                : eating.stream().map(h -> h.kgDmHeadDay().multiply(BigDecimal.valueOf(h.heads())))
                        .reduce(BigDecimal.ZERO, BigDecimal::add);

        String missing = forageKgDmHa == null ? "NO_MEASUREMENT"
                : minResidualKgDmHa == null ? "NO_MIN_RESIDUAL"
                : areaM2 == null ? "NO_AREA"
                : eating.isEmpty() ? "NO_HERD"
                : need == null ? "NO_NEED" : null;
        BigDecimal days = missing == null ? usable.divide(need, 1, RoundingMode.DOWN) : null;
        return new Result(usable, need, days, missing);
    }

    /** What is left after the days that passed since the measurement. */
    public static BigDecimal afterDays(BigDecimal daysLeft, long passed) {
        return daysLeft == null ? null : daysLeft.subtract(BigDecimal.valueOf(passed)).max(BigDecimal.ZERO);
    }
}
