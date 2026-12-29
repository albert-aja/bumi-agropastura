package com.bumi.agropastura.livestock;

import com.bumi.agropastura.livestock.LivestockDtos.PaddockRestDto;
import com.bumi.agropastura.livestock.LivestockDtos.ProductionCurveDto;
import com.bumi.agropastura.livestock.LivestockDtos.ProductionCurvePointDto;
import com.bumi.agropastura.livestock.LivestockDtos.TargetWeightPlanDto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pure deterministic math for milk/egg production curves, target-weight sale date planning,
 * and paddock rest days. Zero DB or clock dependency.
 */
public final class LivestockCurvesMath {

    public static final String ALERT_PRODUCTION_CURVE_DROP = "PRODUCTION_CURVE_DROP";
    public static final int MAX_SAMPLE_AGE_DAYS = 30;
    public static final int MIN_BASELINE_DAYS = 3;
    public static final BigDecimal DEFAULT_DROP_THRESHOLD_PCT = BigDecimal.valueOf(20);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private LivestockCurvesMath() {
    }

    /** Daily logged output total (null quantity means unlogged / missing day, never 0). */
    public record DailyOutputSample(LocalDate date, BigDecimal totalQuantity) {
    }

    public static String curveDedupKey(UUID farmId, UUID groupId) {
        return farmId + ":" + groupId + ":" + ALERT_PRODUCTION_CURVE_DROP;
    }

    /**
     * Evaluates a daily milk (L/head) or egg (lay %) curve over [asOf - (days-1), asOf].
     * Missing collection days stay {@code null} and NEVER trigger or auto-close alerts.
     */
    public static ProductionCurveDto evaluateProductionCurve(
            UUID farmId,
            UUID groupId,
            String groupCode,
            String product,
            int headCount,
            List<DailyOutputSample> loggedSamples,
            LocalDate asOf,
            int days,
            BigDecimal dropThresholdPct) {
        String normalized = "egg".equalsIgnoreCase(product) ? "egg" : "milk";
        String unit = "egg".equals(normalized) ? "%" : "L/head";
        BigDecimal threshold = (dropThresholdPct != null && dropThresholdPct.signum() > 0)
                ? dropThresholdPct
                : DEFAULT_DROP_THRESHOLD_PCT;
        int windowDays = Math.max(1, days);

        Map<LocalDate, BigDecimal> byDate = new HashMap<>();
        if (loggedSamples != null) {
            for (DailyOutputSample s : loggedSamples) {
                if (s != null && s.date() != null && s.totalQuantity() != null) {
                    byDate.merge(s.date(), s.totalQuantity(), BigDecimal::add);
                }
            }
        }

        LocalDate start = asOf.minusDays(windowDays - 1L);
        List<ProductionCurvePointDto> points = new ArrayList<>(windowDays);
        List<BigDecimal> priorRates = new ArrayList<>();
        BigDecimal latestRate = null;

        for (int i = 0; i < windowDays; i++) {
            LocalDate d = start.plusDays(i);
            BigDecimal qty = byDate.get(d);
            boolean missing = qty == null;
            BigDecimal rate = (!missing && headCount > 0)
                    ? toRate(normalized, qty, headCount)
                    : null;
            points.add(new ProductionCurvePointDto(d, qty, rate, missing));
            if (d.equals(asOf)) {
                latestRate = rate;
            } else if (rate != null) {
                priorRates.add(rate);
            }
        }

        BigDecimal baselineRate = null;
        if (priorRates.size() >= MIN_BASELINE_DAYS) {
            BigDecimal sum = BigDecimal.ZERO;
            for (BigDecimal r : priorRates) {
                sum = sum.add(r);
            }
            baselineRate = sum.divide(BigDecimal.valueOf(priorRates.size()), 3, RoundingMode.HALF_UP);
        }

        BigDecimal dropPct = null;
        String alertAction = "NONE";
        boolean alertTriggered = false;

        // Guardrail: unlogged / missing asOf day stays null and NEVER opens or closes an alert.
        if (latestRate != null && baselineRate != null && baselineRate.signum() > 0) {
            dropPct = baselineRate.subtract(latestRate)
                    .multiply(HUNDRED)
                    .divide(baselineRate, 2, RoundingMode.HALF_UP);
            if (dropPct.compareTo(threshold) >= 0) {
                alertAction = "OPEN";
                alertTriggered = true;
            } else {
                alertAction = "RESOLVE";
                alertTriggered = false;
            }
        }

        return new ProductionCurveDto(
                groupId,
                groupCode,
                normalized,
                unit,
                baselineRate,
                latestRate,
                dropPct,
                ALERT_PRODUCTION_CURVE_DROP,
                alertAction,
                alertTriggered,
                curveDedupKey(farmId, groupId),
                points);
    }

    private static BigDecimal toRate(String product, BigDecimal totalQuantity, int headCount) {
        if ("egg".equals(product)) {
            return totalQuantity.multiply(HUNDRED)
                    .divide(BigDecimal.valueOf(headCount), 2, RoundingMode.HALF_UP);
        }
        return totalQuantity.divide(BigDecimal.valueOf(headCount), 3, RoundingMode.HALF_UP);
    }

    /**
     * Projects days & date to target sale weight by reusing {@link LivestockMath#averageDailyGain}.
     * Enforces {@link #MAX_SAMPLE_AGE_DAYS} (30 days): stale weighings return {@code no_recent_sample}
     * with null {@code daysToTarget} and null {@code projectedSaleDate}.
     */
    public static TargetWeightPlanDto projectSaleDate(
            UUID groupId,
            String groupCode,
            String species,
            LocalDate firstWeighedOn,
            BigDecimal firstAvgKg,
            LocalDate lastWeighedOn,
            BigDecimal lastAvgKg,
            BigDecimal targetWeightKg,
            LocalDate asOf) {
        BigDecimal adg = (firstWeighedOn != null && lastWeighedOn != null
                && firstAvgKg != null && lastAvgKg != null)
                ? LivestockMath.averageDailyGain(firstAvgKg, firstWeighedOn, lastAvgKg, lastWeighedOn)
                : null;

        if (lastWeighedOn == null || lastAvgKg == null
                || lastWeighedOn.isBefore(asOf.minusDays(MAX_SAMPLE_AGE_DAYS))
                || lastWeighedOn.isAfter(asOf)) {
            return new TargetWeightPlanDto(
                    groupId, groupCode, species, firstWeighedOn, lastWeighedOn,
                    firstAvgKg, lastAvgKg, adg, targetWeightKg, null, null, "no_recent_sample");
        }

        if (targetWeightKg == null || targetWeightKg.signum() <= 0) {
            return new TargetWeightPlanDto(
                    groupId, groupCode, species, firstWeighedOn, lastWeighedOn,
                    firstAvgKg, lastAvgKg, adg, targetWeightKg, null, null, "no_target");
        }

        if (lastAvgKg.compareTo(targetWeightKg) >= 0) {
            return new TargetWeightPlanDto(
                    groupId, groupCode, species, firstWeighedOn, lastWeighedOn,
                    firstAvgKg, lastAvgKg, adg, targetWeightKg, 0, asOf, "ready");
        }

        if (adg == null || adg.signum() <= 0) {
            return new TargetWeightPlanDto(
                    groupId, groupCode, species, firstWeighedOn, lastWeighedOn,
                    firstAvgKg, lastAvgKg, adg, targetWeightKg, null, null, "no_gain");
        }

        BigDecimal remainingKg = targetWeightKg.subtract(lastAvgKg);
        int daysToTarget = remainingKg.divide(adg, 0, RoundingMode.CEILING).intValueExact();
        LocalDate projectedDate = lastWeighedOn.plusDays(daysToTarget);

        return new TargetWeightPlanDto(
                groupId, groupCode, species, firstWeighedOn, lastWeighedOn,
                firstAvgKg, lastAvgKg, adg, targetWeightKg, daysToTarget, projectedDate, "on_track");
    }

    /**
     * Computes paddock rest days and status ({@code RESTING} / {@code READY}) without coercing
     * missing exit dates or residual forage values to 0.
     */
    public static PaddockRestDto computePaddockRest(
            UUID blockId,
            String blockCode,
            String blockName,
            LocalDate lastExitedOn,
            Integer restTargetDays,
            BigDecimal residualForageKgDmHa,
            boolean occupied,
            LocalDate asOf) {
        if (occupied) {
            return new PaddockRestDto(
                    blockId, blockCode, blockName, lastExitedOn, 0,
                    restTargetDays, "RESTING", residualForageKgDmHa, true);
        }
        if (lastExitedOn == null || asOf == null || asOf.isBefore(lastExitedOn)) {
            return new PaddockRestDto(
                    blockId, blockCode, blockName, lastExitedOn, null,
                    restTargetDays, "NO_HISTORY", residualForageKgDmHa, false);
        }
        int daysRested = (int) ChronoUnit.DAYS.between(lastExitedOn, asOf);
        String status = (restTargetDays != null && daysRested >= restTargetDays) ? "READY" : "RESTING";
        return new PaddockRestDto(
                blockId, blockCode, blockName, lastExitedOn, daysRested,
                restTargetDays, status, residualForageKgDmHa, false);
    }

    /** Convenience sort: READY first, then RESTING (most rested first), then NO_HISTORY. */
    public static List<PaddockRestDto> sortPaddockRest(List<PaddockRestDto> items) {
        List<PaddockRestDto> out = new ArrayList<>(items);
        out.sort(Comparator
                .comparingInt((PaddockRestDto p) -> switch (p.status()) {
                    case "READY" -> 0;
                    case "RESTING" -> 1;
                    default -> 2;
                })
                .thenComparing(PaddockRestDto::daysRested, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(PaddockRestDto::blockCode, Comparator.nullsLast(String::compareTo)));
        return out;
    }
}
