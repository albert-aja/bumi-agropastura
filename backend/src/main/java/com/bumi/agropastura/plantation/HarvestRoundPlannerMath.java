package com.bumi.agropastura.plantation;

import com.bumi.agropastura.plantation.PlantationDtos.HarvestPlanBlockDto;
import com.bumi.agropastura.plantation.PlantationDtos.HarvestPlanDto;
import com.bumi.agropastura.plantation.PlantationDtos.HarvestPlanStatus;
import com.bumi.agropastura.plantation.PlantationDtos.HarvestPlanTotalsDto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Pure deterministic harvest round planner math. Zero DB or clock dependency. */
public final class HarvestRoundPlannerMath {

    private static final int DUE_SOON_WINDOW_DAYS = 2;

    private HarvestRoundPlannerMath() {
    }

    /** Per-block inputs for one planning snapshot. Null values remain null (never coerced to 0). */
    public record BlockPlanInput(
            UUID blockId,
            String blockCode,
            String blockName,
            LocalDate lastHarvestDate,
            Integer blockTargetRotationDays,
            BigDecimal areaHa,
            Integer effectivePalmCount,
            BigDecimal recentYieldKgPerHa,
            BigDecimal recentYieldKgPerPalm) {
    }

    /** Resolved planner configuration from {@code calc_config_versions}. */
    public record PlannerConfig(
            int targetRotationDays,
            BigDecimal kgPerHarvesterDay,
            BigDecimal truckCapacityKg,
            String configSource,
            boolean isPlaceholder) {
    }

    public static HarvestPlanDto plan(LocalDate asOf, List<BlockPlanInput> blocks, PlannerConfig config) {
        List<HarvestPlanBlockDto> out = new ArrayList<>(blocks.size());

        int overdueCount = 0;
        int dueSoonCount = 0;
        int onTrackCount = 0;
        int noHistoryCount = 0;
        BigDecimal totalEstimatedFfbKg = null;
        Integer totalCrew = null;
        Integer totalTruckTrips = null;

        for (BlockPlanInput b : blocks) {
            Integer daysSince = computeDaysSince(b.lastHarvestDate(), asOf);
            int targetDays = b.blockTargetRotationDays() != null
                    ? b.blockTargetRotationDays()
                    : config.targetRotationDays();
            Integer overdueDays = daysSince != null ? daysSince - targetDays : null;
            HarvestPlanStatus status = classifyStatus(daysSince, overdueDays);

            switch (status) {
                case OVERDUE -> overdueCount++;
                case DUE_SOON -> dueSoonCount++;
                case ON_TRACK -> onTrackCount++;
                case NO_HISTORY -> noHistoryCount++;
            }

            YieldEstimate estimate = estimateFfb(b);
            Integer crew = estimate.estimatedFfbKg() != null
                    ? ceilDivide(estimate.estimatedFfbKg(), config.kgPerHarvesterDay())
                    : null;
            Integer trips = estimate.estimatedFfbKg() != null
                    ? ceilDivide(estimate.estimatedFfbKg(), config.truckCapacityKg())
                    : null;

            if (estimate.estimatedFfbKg() != null) {
                totalEstimatedFfbKg = totalEstimatedFfbKg == null
                        ? estimate.estimatedFfbKg()
                        : totalEstimatedFfbKg.add(estimate.estimatedFfbKg());
            }
            if (crew != null) {
                totalCrew = totalCrew == null ? crew : totalCrew + crew;
            }
            if (trips != null) {
                totalTruckTrips = totalTruckTrips == null ? trips : totalTruckTrips + trips;
            }

            out.add(new HarvestPlanBlockDto(
                    b.blockId(),
                    b.blockCode(),
                    b.blockName(),
                    b.lastHarvestDate(),
                    (b.lastHarvestDate() != null && daysSince != null) ? b.lastHarvestDate().plusDays(targetDays) : null,
                    daysSince,
                    targetDays,
                    overdueDays,
                    status,
                    estimate.yieldBasis(),
                    estimate.estimatedFfbKg(),
                    crew,
                    trips));
        }

        out.sort(blockUrgencyComparator());

        HarvestPlanTotalsDto totals = new HarvestPlanTotalsDto(
                overdueCount,
                dueSoonCount,
                onTrackCount,
                noHistoryCount,
                totalEstimatedFfbKg != null ? totalEstimatedFfbKg.setScale(1, RoundingMode.HALF_UP) : null,
                totalCrew,
                totalTruckTrips);

        return new HarvestPlanDto(
                asOf,
                config.configSource(),
                config.isPlaceholder(),
                config.targetRotationDays(),
                config.kgPerHarvesterDay(),
                config.truckCapacityKg(),
                totals,
                out);
    }

    static Integer computeDaysSince(LocalDate lastHarvestDate, LocalDate asOf) {
        if (lastHarvestDate == null || asOf == null || asOf.isBefore(lastHarvestDate)) {
            return null;
        }
        return (int) ChronoUnit.DAYS.between(lastHarvestDate, asOf);
    }

    static HarvestPlanStatus classifyStatus(Integer daysSince, Integer overdueDays) {
        if (daysSince == null || overdueDays == null) {
            return HarvestPlanStatus.NO_HISTORY;
        }
        if (overdueDays > 0) {
            return HarvestPlanStatus.OVERDUE;
        }
        if (overdueDays >= -DUE_SOON_WINDOW_DAYS) {
            return HarvestPlanStatus.DUE_SOON;
        }
        return HarvestPlanStatus.ON_TRACK;
    }

    private record YieldEstimate(String yieldBasis, BigDecimal estimatedFfbKg) {
    }

    private static YieldEstimate estimateFfb(BlockPlanInput b) {
        if (b.recentYieldKgPerHa() != null
                && b.recentYieldKgPerHa().signum() > 0
                && b.areaHa() != null
                && b.areaHa().signum() > 0) {
            BigDecimal est = b.recentYieldKgPerHa().multiply(b.areaHa()).setScale(1, RoundingMode.HALF_UP);
            return new YieldEstimate("yield_per_ha", est);
        }
        if (b.recentYieldKgPerPalm() != null
                && b.recentYieldKgPerPalm().signum() > 0
                && b.effectivePalmCount() != null
                && b.effectivePalmCount() > 0) {
            BigDecimal est = b.recentYieldKgPerPalm()
                    .multiply(BigDecimal.valueOf(b.effectivePalmCount()))
                    .setScale(1, RoundingMode.HALF_UP);
            return new YieldEstimate("yield_per_palm", est);
        }
        return new YieldEstimate(null, null);
    }

    /** Returns ceil(numerator / denominator) when both are strictly positive; otherwise null. */
    static Integer ceilDivide(BigDecimal numerator, BigDecimal denominator) {
        if (numerator == null || numerator.signum() <= 0 || denominator == null || denominator.signum() <= 0) {
            return null;
        }
        return numerator.divide(denominator, 0, RoundingMode.CEILING).intValueExact();
    }

    private static int statusRank(HarvestPlanStatus status) {
        return switch (status) {
            case OVERDUE -> 0;
            case DUE_SOON -> 1;
            case NO_HISTORY -> 2;
            case ON_TRACK -> 3;
        };
    }

    private static Comparator<HarvestPlanBlockDto> blockUrgencyComparator() {
        return Comparator
                .comparingInt((HarvestPlanBlockDto b) -> statusRank(b.status()))
                .thenComparing(
                        b -> b.overdueDays(),
                        Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(HarvestPlanBlockDto::blockCode, Comparator.nullsLast(String::compareTo));
    }
}
