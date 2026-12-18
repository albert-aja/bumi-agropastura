package com.bumi.agropastura.engine.modules.water;

import lombok.Builder;

import java.time.LocalDate;
import java.util.Set;

/**
 * Everything one zone-day needs, resolved from profile VERSIONS and actual state by the service.
 * Nullable Double = unknown (never 0). Units: mm, degC, m2.
 */
@Builder
public record WaterBalanceInput(
        LocalDate calcDate,
        // crop (from crop_profile_versions.params, current batch stage)
        String stage,
        double kc,
        boolean irrigationCutoff,
        Double heatThresholdC,
        double areaM2,
        // weather / readings with quality tags (quality 'missing' or null value = missing)
        Double rainfallMm, String rainfallQuality,
        Double et0Mm, String et0Quality,
        Double tempMaxC, String tempMaxQuality,
        Double soilMoistureMm, String soilMoistureQuality,   // optional end-of-day sensor value
        // irrigation: planned (schedule) vs actual (logged events)
        Double plannedIrrigationMm,       // null = no plan
        Double actualIrrigationMm,        // null = nothing logged
        // opening storage
        Double openingMm,                 // null = no snapshot and no baseline
        String openingBasis,              // previous_snapshot | baseline
        Integer openingGapDays,           // days between opening state and calcDate beyond 1
        // soil (from soil_profile_versions)
        double fieldCapacityMm,
        double wiltingPointMm,
        double maxDailyDrainageMm,
        double readilyAvailableFraction,
        double runoffFactor,
        // calc_config_versions.config
        Set<String> requiredInputs,
        double sensorDriftMm,
        double irrigationApplicationEfficiency,
        double planDeviationFraction,
        int maxOpeningGapDays) {
}
