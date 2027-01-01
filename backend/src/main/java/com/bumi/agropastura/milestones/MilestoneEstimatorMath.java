package com.bumi.agropastura.milestones;

import com.bumi.agropastura.engine.modules.aqua.AquaGrowthModule;
import com.bumi.agropastura.engine.modules.aqua.AquaGrowthModule.GrowthConfig;
import com.bumi.agropastura.engine.modules.aqua.AquaGrowthModule.WeightBand;
import com.bumi.agropastura.milestones.MilestoneDtos.MilestoneEstimateDto;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Pure deterministic math for forward harvest and milestone date estimates.
 * Zero DB, clock, or weather-forecast dependency. Missing traits or recent samples
 * stay {@code null} (UI renders {@code —}), never coerced to zero or guessed.
 */
public final class MilestoneEstimatorMath {

    public static final String DOMAIN_CROP = "crop";
    public static final String DOMAIN_OIL_PALM = "oil_palm";
    public static final String DOMAIN_POULTRY = "poultry";
    public static final String DOMAIN_AQUACULTURE = "aquaculture";

    public static final String CODE_CROP_HARVEST = "crop_harvest";
    public static final String CODE_OIL_PALM_NEXT_ROUND = "oil_palm_next_round";
    public static final String CODE_POULTRY_POINT_OF_LAY = "poultry_point_of_lay";
    public static final String CODE_POULTRY_PEAK_LAY = "poultry_peak_lay";
    public static final String CODE_POULTRY_CULLING = "poultry_culling";
    public static final String CODE_POULTRY_HATCH = "poultry_hatch";
    public static final String CODE_POND_TARGET_SIZE = "pond_target_size";

    public static final String STATUS_OVERDUE = "overdue";
    public static final String STATUS_DUE_SOON = "due_soon";
    public static final String STATUS_UPCOMING = "upcoming";
    public static final String STATUS_READY = "ready";
    public static final String STATUS_MISSING_DATA = "missing_data";

    public static final String MISSING_NO_HARVEST_GDD_TRAIT = "no_harvest_gdd_trait";
    public static final String MISSING_NO_RECENT_GDD = "no_recent_gdd";
    public static final String MISSING_ZERO_GDD_RATE = "zero_gdd_rate";
    public static final String MISSING_NO_HARVEST_HISTORY = "no_harvest_history";
    public static final String MISSING_NO_ROTATION_TRAIT = "no_rotation_trait";
    public static final String MISSING_PLACED_ON = "missing_placed_on";
    public static final String MISSING_HATCH_SET_ON = "missing_hatch_set_on";
    public static final String MISSING_NO_POULTRY_TRAIT = "no_poultry_trait";
    public static final String MISSING_NO_RECENT_SAMPLE = "no_recent_sample";
    public static final String MISSING_NO_TARGET_SIZE_TRAIT = "no_target_size_trait";
    public static final String MISSING_NO_GROWTH_CONFIG = "no_growth_config";
    public static final String MISSING_HORIZON_EXCEEDED = "horizon_exceeded";

    public static final int DUE_SOON_DAYS = 7;
    public static final int PALM_DUE_SOON_DAYS = 2;
    public static final int MAX_GDD_SAMPLE_AGE_DAYS = 14;
    public static final int MIN_GDD_RATE_DAYS = 3;
    public static final int MAX_AQUA_PROJECTION_DAYS = 730;
    public static final int FORECAST_PAST_GRACE_DAYS = 14;

    private MilestoneEstimatorMath() {
    }

    public static MilestoneEstimateDto estimateOilPalmNextRound(
            UUID blockId,
            String blockCode,
            String blockName,
            LocalDate lastHarvestDate,
            Integer targetRotationDays,
            LocalDate asOf,
            boolean isPlaceholder) {
        if (targetRotationDays == null || targetRotationDays <= 0) {
            return missing(DOMAIN_OIL_PALM, CODE_OIL_PALM_NEXT_ROUND, "block", blockId,
                    blockCode, blockName, null, MISSING_NO_ROTATION_TRAIT, isPlaceholder);
        }
        if (lastHarvestDate == null || asOf == null || asOf.isBefore(lastHarvestDate)) {
            return missing(DOMAIN_OIL_PALM, CODE_OIL_PALM_NEXT_ROUND, "block", blockId,
                    blockCode, blockName, null, MISSING_NO_HARVEST_HISTORY, isPlaceholder);
        }
        LocalDate nextDate = lastHarvestDate.plusDays(targetRotationDays);
        int daysRem = (int) ChronoUnit.DAYS.between(asOf, nextDate);
        String status = daysRem < 0
                ? STATUS_OVERDUE
                : (daysRem <= PALM_DUE_SOON_DAYS ? STATUS_DUE_SOON : STATUS_UPCOMING);
        String basis = targetRotationDays + "d rotation";
        return new MilestoneEstimateDto(
                DOMAIN_OIL_PALM, CODE_OIL_PALM_NEXT_ROUND, "block", blockId,
                blockCode, blockName, null, nextDate, daysRem, status, null, isPlaceholder, basis);
    }

    public static MilestoneEstimateDto estimateCropHarvest(
            UUID zoneId,
            String zoneCode,
            String zoneName,
            String cropName,
            Double harvestWindowGdd,
            BigDecimal gddCum,
            LocalDate latestGddDate,
            List<BigDecimal> recentGddDays,
            LocalDate asOf,
            boolean isPlaceholder) {
        if (harvestWindowGdd == null || !Double.isFinite(harvestWindowGdd) || harvestWindowGdd <= 0.0) {
            return missing(DOMAIN_CROP, CODE_CROP_HARVEST, "zone", zoneId,
                    zoneCode, zoneName, cropName, MISSING_NO_HARVEST_GDD_TRAIT, isPlaceholder);
        }
        if (gddCum == null || latestGddDate == null || asOf == null
                || latestGddDate.isAfter(asOf)
                || ChronoUnit.DAYS.between(latestGddDate, asOf) > MAX_GDD_SAMPLE_AGE_DAYS) {
            return missing(DOMAIN_CROP, CODE_CROP_HARVEST, "zone", zoneId,
                    zoneCode, zoneName, cropName, MISSING_NO_RECENT_GDD, isPlaceholder);
        }

        double remaining = harvestWindowGdd - gddCum.doubleValue();
        if (remaining <= 0.0) {
            return new MilestoneEstimateDto(
                    DOMAIN_CROP, CODE_CROP_HARVEST, "zone", zoneId,
                    zoneCode, zoneName, cropName, asOf, 0, STATUS_READY, null, isPlaceholder,
                    "0 °C·d remaining");
        }

        double sum = 0.0;
        int count = 0;
        if (recentGddDays != null) {
            for (BigDecimal d : recentGddDays) {
                if (d != null && Double.isFinite(d.doubleValue())) {
                    sum += d.doubleValue();
                    count++;
                }
            }
        }
        if (count < MIN_GDD_RATE_DAYS) {
            return missing(DOMAIN_CROP, CODE_CROP_HARVEST, "zone", zoneId,
                    zoneCode, zoneName, cropName, MISSING_NO_RECENT_GDD, isPlaceholder);
        }
        double meanDailyGdd = sum / count;
        if (!Double.isFinite(meanDailyGdd) || meanDailyGdd <= 0.0) {
            return missing(DOMAIN_CROP, CODE_CROP_HARVEST, "zone", zoneId,
                    zoneCode, zoneName, cropName, MISSING_ZERO_GDD_RATE, isPlaceholder);
        }

        int daysFromLatest = (int) Math.ceil(remaining / meanDailyGdd);
        LocalDate estDate = latestGddDate.plusDays(daysFromLatest);
        String basis = String.format(Locale.ROOT, "%.0f °C·d left @ %.1f °C·d/d", remaining, meanDailyGdd);

        if (!estDate.isAfter(asOf)) {
            return new MilestoneEstimateDto(
                    DOMAIN_CROP, CODE_CROP_HARVEST, "zone", zoneId,
                    zoneCode, zoneName, cropName, asOf, 0, STATUS_READY, null, isPlaceholder, basis);
        }
        int daysRem = (int) ChronoUnit.DAYS.between(asOf, estDate);
        String status = daysRem <= DUE_SOON_DAYS ? STATUS_DUE_SOON : STATUS_UPCOMING;
        return new MilestoneEstimateDto(
                DOMAIN_CROP, CODE_CROP_HARVEST, "zone", zoneId,
                zoneCode, zoneName, cropName, estDate, daysRem, status, null, isPlaceholder, basis);
    }

    public static List<MilestoneEstimateDto> estimatePoultryMilestones(
            UUID groupId,
            String groupCode,
            String groupName,
            String profileName,
            String purpose,
            LocalDate placedOn,
            LocalDate hatchSetOn,
            Integer pointOfLayDays,
            Integer peakLayDays,
            Integer cullingDays,
            Integer incubationDays,
            LocalDate asOf,
            boolean isPlaceholder,
            boolean includeUnsetHatch) {
        return estimatePoultryMilestones(
                groupId, groupCode, groupName, profileName, purpose,
                placedOn, null, hatchSetOn,
                pointOfLayDays, peakLayDays, cullingDays, incubationDays,
                asOf, isPlaceholder, includeUnsetHatch);
    }

    public static List<MilestoneEstimateDto> estimatePoultryMilestones(
            UUID groupId,
            String groupCode,
            String groupName,
            String profileName,
            String purpose,
            LocalDate placedOn,
            Integer placedAgeDays,
            LocalDate hatchSetOn,
            Integer pointOfLayDays,
            Integer peakLayDays,
            Integer cullingDays,
            Integer incubationDays,
            LocalDate asOf,
            boolean isPlaceholder,
            boolean includeUnsetHatch) {
        List<MilestoneEstimateDto> out = new ArrayList<>(4);
        boolean isEgg = "egg".equalsIgnoreCase(purpose);
        boolean isBreeder = "breeder".equalsIgnoreCase(purpose);

        if (pointOfLayDays != null || isEgg) {
            out.add(poultryAgeMilestone(groupId, groupCode, groupName, profileName,
                    CODE_POULTRY_POINT_OF_LAY, placedOn, placedAgeDays, pointOfLayDays, asOf, isPlaceholder));
        }
        if (peakLayDays != null || isEgg) {
            out.add(poultryAgeMilestone(groupId, groupCode, groupName, profileName,
                    CODE_POULTRY_PEAK_LAY, placedOn, placedAgeDays, peakLayDays, asOf, isPlaceholder));
        }
        out.add(poultryAgeMilestone(groupId, groupCode, groupName, profileName,
                CODE_POULTRY_CULLING, placedOn, placedAgeDays, cullingDays, asOf, isPlaceholder));

        if (hatchSetOn != null || isBreeder || (includeUnsetHatch && incubationDays != null)) {
            if (incubationDays == null || incubationDays <= 0) {
                out.add(missing(DOMAIN_POULTRY, CODE_POULTRY_HATCH, "herd", groupId,
                        groupCode, groupName, profileName, MISSING_NO_POULTRY_TRAIT, isPlaceholder));
            } else if (hatchSetOn == null || asOf == null) {
                out.add(missing(DOMAIN_POULTRY, CODE_POULTRY_HATCH, "herd", groupId,
                        groupCode, groupName, profileName, MISSING_HATCH_SET_ON, isPlaceholder));
            } else {
                LocalDate estDate = hatchSetOn.plusDays(incubationDays);
                int daysRem = (int) ChronoUnit.DAYS.between(asOf, estDate);
                String status = classifyDateStatus(daysRem);
                out.add(new MilestoneEstimateDto(
                        DOMAIN_POULTRY, CODE_POULTRY_HATCH, "herd", groupId,
                        groupCode, groupName, profileName, estDate, daysRem, status, null,
                        isPlaceholder, incubationDays + "d incubation"));
            }
        }
        return out;
    }

    private static MilestoneEstimateDto poultryAgeMilestone(
            UUID groupId,
            String groupCode,
            String groupName,
            String profileName,
            String code,
            LocalDate placedOn,
            Integer placedAgeDays,
            Integer targetDays,
            LocalDate asOf,
            boolean isPlaceholder) {
        if (targetDays == null || targetDays <= 0) {
            return missing(DOMAIN_POULTRY, code, "herd", groupId,
                    groupCode, groupName, profileName, MISSING_NO_POULTRY_TRAIT, isPlaceholder);
        }
        if (placedOn == null || asOf == null) {
            return missing(DOMAIN_POULTRY, code, "herd", groupId,
                    groupCode, groupName, profileName, MISSING_PLACED_ON, isPlaceholder);
        }
        int ageOffset = (placedAgeDays == null || placedAgeDays < 0) ? 0 : placedAgeDays;
        LocalDate estDate = placedOn.minusDays(ageOffset).plusDays(targetDays);
        int daysRem = (int) ChronoUnit.DAYS.between(asOf, estDate);
        String status = classifyDateStatus(daysRem);
        String basis = ageOffset > 0
                ? targetDays + "d age (placed at " + ageOffset + "d)"
                : targetDays + "d from placement";
        return new MilestoneEstimateDto(
                DOMAIN_POULTRY, code, "herd", groupId,
                groupCode, groupName, profileName, estDate, daysRem, status, null,
                isPlaceholder, basis);
    }

    public static MilestoneEstimateDto estimatePondTargetSize(
            UUID waterUnitId,
            String unitCode,
            String unitName,
            String cohortCode,
            String profileCode,
            boolean usesFeed,
            BigDecimal targetHarvestWeightG,
            LocalDate sampledOn,
            BigDecimal sampleAvgWeightG,
            GrowthConfig growthConfig,
            LocalDate asOf,
            boolean isPlaceholder) {
        if (!usesFeed) {
            return null;
        }
        String detail = (cohortCode != null && profileCode != null)
                ? cohortCode + " · " + profileCode
                : (cohortCode != null ? cohortCode : profileCode);

        if (targetHarvestWeightG == null || targetHarvestWeightG.signum() <= 0) {
            return missing(DOMAIN_AQUACULTURE, CODE_POND_TARGET_SIZE, "water_unit", waterUnitId,
                    unitCode, unitName, detail, MISSING_NO_TARGET_SIZE_TRAIT, isPlaceholder);
        }
        List<WeightBand> bands = growthConfig == null ? List.of() : growthConfig.bandsFor(profileCode);
        if (bands.isEmpty()) {
            return missing(DOMAIN_AQUACULTURE, CODE_POND_TARGET_SIZE, "water_unit", waterUnitId,
                    unitCode, unitName, detail, MISSING_NO_GROWTH_CONFIG, isPlaceholder);
        }
        if (sampledOn == null || sampleAvgWeightG == null || sampleAvgWeightG.signum() <= 0 || asOf == null) {
            return missing(DOMAIN_AQUACULTURE, CODE_POND_TARGET_SIZE, "water_unit", waterUnitId,
                    unitCode, unitName, detail, MISSING_NO_RECENT_SAMPLE, isPlaceholder);
        }
        long ageDays = ChronoUnit.DAYS.between(sampledOn, asOf);
        if (ageDays < 0 || ageDays > growthConfig.maxSampleAgeDays()) {
            return missing(DOMAIN_AQUACULTURE, CODE_POND_TARGET_SIZE, "water_unit", waterUnitId,
                    unitCode, unitName, detail, MISSING_NO_RECENT_SAMPLE, isPlaceholder);
        }

        double target = targetHarvestWeightG.doubleValue();
        double w = sampleAvgWeightG.doubleValue();
        String basis = String.format(Locale.ROOT, "%.1f g → %.0f g", w, target);
        if (w >= target) {
            return new MilestoneEstimateDto(
                    DOMAIN_AQUACULTURE, CODE_POND_TARGET_SIZE, "water_unit", waterUnitId,
                    unitCode, unitName, detail, asOf, 0, STATUS_READY, null, isPlaceholder, basis);
        }

        for (int day = 1; day <= MAX_AQUA_PROJECTION_DAYS; day++) {
            WeightBand band = findBand(bands, w);
            if (band == null || !Double.isFinite(band.dailyGrowthPct()) || band.dailyGrowthPct() <= 0.0) {
                return missing(DOMAIN_AQUACULTURE, CODE_POND_TARGET_SIZE, "water_unit", waterUnitId,
                        unitCode, unitName, detail, MISSING_NO_GROWTH_CONFIG, isPlaceholder);
            }
            w = w * (1.0 + band.dailyGrowthPct() / 100.0);
            if (w >= target) {
                LocalDate estDate = sampledOn.plusDays(day);
                if (!estDate.isAfter(asOf)) {
                    return new MilestoneEstimateDto(
                            DOMAIN_AQUACULTURE, CODE_POND_TARGET_SIZE, "water_unit", waterUnitId,
                            unitCode, unitName, detail, asOf, 0, STATUS_READY, null, isPlaceholder, basis);
                }
                int daysRem = (int) ChronoUnit.DAYS.between(asOf, estDate);
                String status = daysRem <= DUE_SOON_DAYS ? STATUS_DUE_SOON : STATUS_UPCOMING;
                return new MilestoneEstimateDto(
                        DOMAIN_AQUACULTURE, CODE_POND_TARGET_SIZE, "water_unit", waterUnitId,
                        unitCode, unitName, detail, estDate, daysRem, status, null, isPlaceholder, basis);
            }
        }
        return missing(DOMAIN_AQUACULTURE, CODE_POND_TARGET_SIZE, "water_unit", waterUnitId,
                unitCode, unitName, detail, MISSING_HORIZON_EXCEEDED, isPlaceholder);
    }

    public static List<MilestoneEstimateDto> filterAndSortForForecast(
            List<MilestoneEstimateDto> raw, LocalDate asOf, int horizonDays) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        LocalDate horizonEnd = asOf.plusDays(horizonDays);
        LocalDate pastCutoff = asOf.minusDays(FORECAST_PAST_GRACE_DAYS);
        List<MilestoneEstimateDto> filtered = new ArrayList<>();
        for (MilestoneEstimateDto m : raw) {
            if (m == null) continue;
            if (m.estimatedDate() == null) {
                filtered.add(m);
            } else if (CODE_OIL_PALM_NEXT_ROUND.equals(m.milestoneCode())) {
                if (!m.estimatedDate().isAfter(horizonEnd)) {
                    filtered.add(m);
                }
            } else if (!m.estimatedDate().isBefore(pastCutoff) && !m.estimatedDate().isAfter(horizonEnd)) {
                filtered.add(m);
            }
        }
        filtered.sort(Comparator
                .comparing((MilestoneEstimateDto m) -> m.estimatedDate() == null ? 1 : 0)
                .thenComparing(MilestoneEstimateDto::estimatedDate, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(MilestoneEstimateDto::domain, Comparator.nullsLast(String::compareTo))
                .thenComparing(MilestoneEstimateDto::subjectCode, Comparator.nullsLast(String::compareTo))
                .thenComparing(MilestoneEstimateDto::milestoneCode, Comparator.nullsLast(String::compareTo)));
        return List.copyOf(filtered);
    }

    private static WeightBand findBand(List<WeightBand> bands, double weightG) {
        for (WeightBand b : bands) {
            if (b.matches(weightG)) return b;
        }
        return null;
    }

    private static String classifyDateStatus(int daysRem) {
        if (daysRem < 0) return STATUS_OVERDUE;
        if (daysRem == 0) return STATUS_READY;
        if (daysRem <= DUE_SOON_DAYS) return STATUS_DUE_SOON;
        return STATUS_UPCOMING;
    }

    private static MilestoneEstimateDto missing(
            String domain,
            String code,
            String subjectType,
            UUID subjectId,
            String subjectCode,
            String subjectName,
            String detailLabel,
            String reason,
            boolean isPlaceholder) {
        return new MilestoneEstimateDto(
                domain, code, subjectType, subjectId, subjectCode, subjectName,
                detailLabel, null, null, STATUS_MISSING_DATA, reason, isPlaceholder, null);
    }
}
