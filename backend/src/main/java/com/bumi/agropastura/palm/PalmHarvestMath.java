package com.bumi.agropastura.palm;

import com.bumi.agropastura.palm.PalmHarvestDtos.PalmPlantingYearSummaryDto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** Pure oil palm harvest (panen) calculations. Zero DB or clock dependency. */
public final class PalmHarvestMath {

    private static final BigDecimal TEN_THOUSAND = BigDecimal.valueOf(10_000);
    private static final BigDecimal TEN = BigDecimal.TEN;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private PalmHarvestMath() {
    }

    public record RotationStats(
            LocalDate lastHarvestDate,
            Integer latestRotationDays,
            BigDecimal avgRotationDays,
            Integer daysSinceLastHarvest,
            boolean rotationOverdue) {
    }

    public record BlockCohortInput(
            Integer plantingYear,
            BigDecimal areaM2,
            long bunchCount,
            long weighedBunchCount,
            BigDecimal totalWeightKg,
            Long totalBunchLosses,
            BigDecimal looseFruitLossKg) {
    }

    /**
     * Average bunch weight (BJR) in kg/bunch.
     * Caller MUST pass only bunches from weighed entries so unweighed bunches never dilute ABW.
     */
    public static BigDecimal averageBunchWeightKg(long weighedBunches, BigDecimal totalWeightKg) {
        if (totalWeightKg == null || weighedBunches <= 0) {
            return null;
        }
        return totalWeightKg.divide(BigDecimal.valueOf(weighedBunches), 3, RoundingMode.HALF_UP);
    }

    /** Converts square metres to hectares (4 decimal places). */
    public static BigDecimal areaHa(BigDecimal areaM2) {
        if (areaM2 == null || areaM2.signum() <= 0) {
            return null;
        }
        return areaM2.divide(TEN_THOUSAND, 4, RoundingMode.HALF_UP);
    }

    /**
     * Yield in metric tonnes per hectare: (kg / 1000) / (areaM2 / 10000) = kg * 10 / areaM2.
     * Returns null when weight or positive area is missing.
     */
    public static BigDecimal yieldTonPerHa(BigDecimal totalWeightKg, BigDecimal areaM2) {
        if (totalWeightKg == null || areaM2 == null || areaM2.signum() <= 0) {
            return null;
        }
        return totalWeightKg.multiply(TEN).divide(areaM2, 3, RoundingMode.HALF_UP);
    }

    /** Palms per hectare (1 decimal). Null when the palm count or a positive area is missing. */
    public static BigDecimal palmsPerHa(Integer palmCount, BigDecimal areaM2) {
        if (palmCount == null || palmCount <= 0 || areaM2 == null || areaM2.signum() <= 0) {
            return null;
        }
        return BigDecimal.valueOf(palmCount).multiply(TEN_THOUSAND).divide(areaM2, 1, RoundingMode.HALF_UP);
    }

    /** Harvested kg per palm over the period (2 decimals). Null when weight or palm count is missing. */
    public static BigDecimal kgPerPalm(BigDecimal totalWeightKg, Integer palmCount) {
        if (totalWeightKg == null || palmCount == null || palmCount <= 0) {
            return null;
        }
        return totalWeightKg.divide(BigDecimal.valueOf(palmCount), 2, RoundingMode.HALF_UP);
    }

    /**
     * Harvest rotation stats from distinct harvest dates inside the selected period
     * plus the all-time latest harvest date up to {@code asOf}.
     */
    public static RotationStats rotationStats(
            Collection<LocalDate> periodDates,
            LocalDate allTimeLastDate,
            LocalDate asOf,
            Integer targetRotationDays) {
        TreeSet<LocalDate> sorted = new TreeSet<>();
        if (periodDates != null) {
            for (LocalDate d : periodDates) {
                if (d != null) {
                    sorted.add(d);
                }
            }
        }
        Integer latestRotation = null;
        BigDecimal avgRotation = null;
        if (sorted.size() >= 2) {
            List<LocalDate> list = new ArrayList<>(sorted);
            long sumIntervals = 0;
            int countIntervals = 0;
            for (int i = 1; i < list.size(); i++) {
                long days = ChronoUnit.DAYS.between(list.get(i - 1), list.get(i));
                sumIntervals += days;
                countIntervals++;
                latestRotation = (int) days;
            }
            avgRotation = BigDecimal.valueOf(sumIntervals)
                    .divide(BigDecimal.valueOf(countIntervals), 1, RoundingMode.HALF_UP);
        }
        LocalDate lastDate = allTimeLastDate != null
                ? allTimeLastDate
                : (sorted.isEmpty() ? null : sorted.last());
        Integer daysSince = (lastDate == null || asOf == null || asOf.isBefore(lastDate))
                ? null
                : (int) ChronoUnit.DAYS.between(lastDate, asOf);
        boolean overdue = daysSince != null
                && targetRotationDays != null
                && daysSince > targetRotationDays;
        return new RotationStats(lastDate, latestRotation, avgRotation, daysSince, overdue);
    }

    /** Returns null only when both loss counts were unrecorded. */
    public static Long totalBunchLosses(Long unharvested, Long uncollected) {
        if (unharvested == null && uncollected == null) {
            return null;
        }
        return (unharvested == null ? 0L : unharvested) + (uncollected == null ? 0L : uncollected);
    }

    /**
     * Bunch loss rate (%): totalBunchLosses * 100 / (harvestedBunches + totalBunchLosses).
     * Returns null when losses are unrecorded or total denominator is 0.
     */
    public static BigDecimal lossRatePct(long harvestedBunches, Long totalBunchLosses) {
        if (totalBunchLosses == null) {
            return null;
        }
        long denom = harvestedBunches + totalBunchLosses;
        if (denom <= 0) {
            return null;
        }
        return BigDecimal.valueOf(totalBunchLosses)
                .multiply(HUNDRED)
                .divide(BigDecimal.valueOf(denom), 2, RoundingMode.HALF_UP);
    }

    /**
     * Groups block summaries by planting year (ascending, null last).
     * Cohort yield (t/ha) uses strictly blocks that have BOTH weighed kg and positive area.
     */
    public static List<PalmPlantingYearSummaryDto> byPlantingYear(List<BlockCohortInput> blocks) {
        Map<Integer, List<BlockCohortInput>> grouped = blocks.stream()
                .collect(Collectors.groupingBy(
                        b -> b.plantingYear() == null ? Integer.MAX_VALUE : b.plantingYear()));
        List<Integer> keys = new ArrayList<>(grouped.keySet());
        keys.sort(Comparator.naturalOrder());

        List<PalmPlantingYearSummaryDto> result = new ArrayList<>(keys.size());
        for (Integer key : keys) {
            Integer year = key == Integer.MAX_VALUE ? null : key;
            List<BlockCohortInput> rows = grouped.get(key);
            BigDecimal sumAreaM2 = null;
            BigDecimal weighedKg = null;
            BigDecimal yieldKg = null;
            BigDecimal yieldAreaM2 = null;
            long bunches = 0;
            long weighedBunches = 0;
            Long losses = null;
            BigDecimal looseKg = null;

            for (BlockCohortInput b : rows) {
                if (b.areaM2() != null && b.areaM2().signum() > 0) {
                    sumAreaM2 = sumAreaM2 == null ? b.areaM2() : sumAreaM2.add(b.areaM2());
                }
                bunches += b.bunchCount();
                weighedBunches += b.weighedBunchCount();
                if (b.totalWeightKg() != null) {
                    weighedKg = weighedKg == null ? b.totalWeightKg() : weighedKg.add(b.totalWeightKg());
                    if (b.areaM2() != null && b.areaM2().signum() > 0) {
                        yieldKg = yieldKg == null ? b.totalWeightKg() : yieldKg.add(b.totalWeightKg());
                        yieldAreaM2 = yieldAreaM2 == null ? b.areaM2() : yieldAreaM2.add(b.areaM2());
                    }
                }
                if (b.totalBunchLosses() != null) {
                    losses = (losses == null ? 0L : losses) + b.totalBunchLosses();
                }
                if (b.looseFruitLossKg() != null) {
                    looseKg = looseKg == null ? b.looseFruitLossKg() : looseKg.add(b.looseFruitLossKg());
                }
            }

            result.add(new PalmPlantingYearSummaryDto(
                    year,
                    rows.size(),
                    areaHa(sumAreaM2),
                    bunches,
                    weighedBunches,
                    weighedKg,
                    averageBunchWeightKg(weighedBunches, weighedKg),
                    yieldTonPerHa(yieldKg, yieldAreaM2),
                    losses,
                    looseKg,
                    lossRatePct(bunches, losses)));
        }
        return result;
    }
}
