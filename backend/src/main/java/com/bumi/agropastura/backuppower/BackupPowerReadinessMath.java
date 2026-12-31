package com.bumi.agropastura.backuppower;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

/**
 * Pure, stateless math and status classification for backup-power readiness.
 * Never coerces NULL inputs to zero; incomplete peer/load inputs remain explicitly flagged.
 */
public final class BackupPowerReadinessMath {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private BackupPowerReadinessMath() {
    }

    public record SharedPoolResult(BigDecimal runtimeHours, boolean incomplete) {
    }

    public record LoadSummary(
            BigDecimal knownConnectedLoadKw,
            BigDecimal totalConnectedLoadKw,
            boolean incomplete,
            BigDecimal utilizationPct,
            boolean overloadWarning) {
    }

    public record DrillEval(Long daysSinceLastDrill, Long daysUntilDrillDue, String status) {
    }

    public static BigDecimal computeRuntimeHours(BigDecimal fuelLitres, BigDecimal burnRateLPerHr) {
        if (fuelLitres == null || burnRateLPerHr == null || burnRateLPerHr.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        if (fuelLitres.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
        }
        return fuelLitres.divide(burnRateLPerHr, 1, RoundingMode.HALF_UP);
    }

    public static SharedPoolResult computeSharedPoolRuntimeHours(
            BigDecimal fuelLitres, List<BigDecimal> peerBurnRates) {
        if (fuelLitres == null || peerBurnRates == null || peerBurnRates.isEmpty()) {
            return new SharedPoolResult(null, false);
        }
        BigDecimal totalBurn = BigDecimal.ZERO;
        for (BigDecimal rate : peerBurnRates) {
            if (rate == null || rate.compareTo(BigDecimal.ZERO) <= 0) {
                return new SharedPoolResult(null, true);
            }
            totalBurn = totalBurn.add(rate);
        }
        return new SharedPoolResult(computeRuntimeHours(fuelLitres, totalBurn), false);
    }

    public static String computeFuelStatus(
            BigDecimal effectiveFuelL,
            BigDecimal burnRateLPerHr,
            BigDecimal effectiveRuntimeHours,
            BigDecimal targetRuntimeHours) {
        if (effectiveFuelL == null || burnRateLPerHr == null || burnRateLPerHr.compareTo(BigDecimal.ZERO) <= 0) {
            return "incomplete";
        }
        if (effectiveFuelL.compareTo(BigDecimal.ZERO) <= 0) {
            return "empty";
        }
        if (targetRuntimeHours != null
                && effectiveRuntimeHours != null
                && effectiveRuntimeHours.compareTo(targetRuntimeHours) < 0) {
            return "below_target";
        }
        return "ok";
    }

    public static LoadSummary computeLoadSummary(List<BigDecimal> effectiveLoadsKw, BigDecimal ratedKw) {
        if (effectiveLoadsKw == null || effectiveLoadsKw.isEmpty()) {
            return new LoadSummary(BigDecimal.ZERO, BigDecimal.ZERO, false, null, false);
        }
        BigDecimal known = BigDecimal.ZERO;
        boolean incomplete = false;
        for (BigDecimal load : effectiveLoadsKw) {
            if (load == null) {
                incomplete = true;
            } else {
                known = known.add(load);
            }
        }
        BigDecimal total = incomplete ? null : known;
        BigDecimal utilization = null;
        boolean overload = false;
        if (ratedKw != null && ratedKw.compareTo(BigDecimal.ZERO) > 0 && known.compareTo(BigDecimal.ZERO) > 0) {
            utilization = known.multiply(HUNDRED).divide(ratedKw, 1, RoundingMode.HALF_UP);
            overload = known.compareTo(ratedKw) > 0;
        }
        return new LoadSummary(known, total, incomplete, utilization, overload);
    }

    public static DrillEval computeDrillStatus(
            String lastOutcome, LocalDate lastDrillDate, Integer drillIntervalDays, LocalDate today) {
        if (lastDrillDate == null || lastOutcome == null || today == null) {
            return new DrillEval(null, null, "never_drilled");
        }
        long daysSince = Math.max(0L, ChronoUnit.DAYS.between(lastDrillDate, today));
        Long daysUntilDue = drillIntervalDays == null ? null : drillIntervalDays - daysSince;
        if ("fail".equals(lastOutcome)) {
            return new DrillEval(daysSince, daysUntilDue, "failed_last");
        }
        if ("pass_with_issues".equals(lastOutcome)) {
            return new DrillEval(daysSince, daysUntilDue, "issues_last");
        }
        if (daysUntilDue != null) {
            if (daysUntilDue < 0) {
                return new DrillEval(daysSince, daysUntilDue, "overdue");
            }
            int soonWindow = Math.min(7, Math.max(1, drillIntervalDays / 4));
            if (daysUntilDue <= soonWindow) {
                return new DrillEval(daysSince, daysUntilDue, "due_soon");
            }
        }
        return new DrillEval(daysSince, daysUntilDue, "ok");
    }

    public static String computeReadinessStatus(
            String equipmentStatus,
            String fuelStatus,
            String drillStatus,
            boolean overloadWarning,
            boolean hasLinkedAssets) {
        if ("retired".equals(equipmentStatus)) {
            return "retired";
        }
        if ("under_repair".equals(equipmentStatus)
                || "empty".equals(fuelStatus)
                || "failed_last".equals(drillStatus)
                || overloadWarning) {
            return "critical";
        }
        if ("below_target".equals(fuelStatus)
                || "overdue".equals(drillStatus)
                || "issues_last".equals(drillStatus)
                || "never_drilled".equals(drillStatus)
                || ("incomplete".equals(fuelStatus) && hasLinkedAssets)) {
            return "warning";
        }
        return "ready";
    }

    public static BigDecimal toLitres(BigDecimal quantity, String dimension, BigDecimal toBaseFactor) {
        if (quantity == null || !"volume".equals(dimension) || toBaseFactor == null) {
            return null;
        }
        return quantity.multiply(toBaseFactor).setScale(2, RoundingMode.HALF_UP);
    }

    public static BigDecimal estimateTankLitres(BigDecimal capacityL, BigDecimal levelPct) {
        if (capacityL == null || levelPct == null) {
            return null;
        }
        BigDecimal clamped = levelPct.max(BigDecimal.ZERO).min(HUNDRED);
        return capacityL.multiply(clamped).divide(HUNDRED, 2, RoundingMode.HALF_UP);
    }

    public static boolean isCriticalAssetPriority(String assetType, String subtype) {
        return "cold_room".equals(assetType)
                || "pump".equals(assetType)
                || ("water_unit".equals(assetType) && ("biofloc_tank".equals(subtype) || "ras_tank".equals(subtype)));
    }

    public static BigDecimal firstNonNull(BigDecimal primary, BigDecimal fallback) {
        return Objects.nonNull(primary) ? primary : fallback;
    }
}
