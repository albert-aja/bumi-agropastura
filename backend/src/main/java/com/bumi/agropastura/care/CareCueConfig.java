package com.bumi.agropastura.care;

import java.util.Map;

/**
 * The {@code care.cues} settings row. A missing key is null, and a rule that needs it produces no cue.
 *
 * @param placeholder true until an expert confirms the row
 */
public record CareCueConfig(
        boolean placeholder,
        Integer horizonDays,
        Integer recentSprayHours,
        Integer arrivalWatchDays,
        Integer postWeaningWatchDays,
        Integer harvestLookbackHours,
        Integer latePregnancyDays,
        Integer heatCheckSoonDays,
        Map<?, ?> fastingDays,
        Map<?, ?> flocks,
        Map<?, ?> gradingDays,
        Map<?, ?> harvestTargets) {

    public record FlockStages(Integer broodingUntilDay, Integer growerFromDay, Integer lateGrowthFromDay) {}

    /** Settings read without their confirmation state count as unconfirmed. */
    public static CareCueConfig from(Map<String, Object> config) {
        return from(config, true);
    }

    public static CareCueConfig from(Map<String, Object> config, boolean placeholder) {
        return new CareCueConfig(placeholder,
                integer(config, "horizon_days"),
                integer(config, "recent_spray_hours"),
                integer(config, "arrival_watch_days"),
                integer(config, "post_weaning_watch_days"),
                integer(config, "harvest_lookback_hours"),
                integer(config, "late_pregnancy_days"),
                integer(config, "heat_check_soon_days"),
                object(config, "fasting_days_before"),
                object(config, "flock"),
                object(config, "grading_every_days"),
                object(config, "harvest_target_hours"));
    }

    /** {@code kind} is {@code livestock}, {@code poultry} or {@code aqua}. */
    public Integer fastingDaysBefore(String kind) {
        return integer(fastingDays, kind);
    }

    public FlockStages flock(String speciesProfileCode) {
        Map<?, ?> stages = object(flocks, speciesProfileCode);
        return new FlockStages(integer(stages, "brooding_until_day"), integer(stages, "grower_from_day"),
                integer(stages, "late_growth_from_day"));
    }

    public Integer gradingEveryDays(String species) {
        return integer(gradingDays, species);
    }

    public Integer harvestTargetHours(String product) {
        return integer(harvestTargets, product);
    }

    private static Integer integer(Map<?, ?> map, String key) {
        return map.get(key) instanceof Number n ? n.intValue() : null;
    }

    private static Map<?, ?> object(Map<?, ?> map, String key) {
        return map.get(key) instanceof Map<?, ?> m ? m : Map.of();
    }
}
