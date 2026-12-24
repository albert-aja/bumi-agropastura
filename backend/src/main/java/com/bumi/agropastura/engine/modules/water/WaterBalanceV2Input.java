package com.bumi.agropastura.engine.modules.water;

import lombok.Builder;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Everything one zone-day of water_balance@2 needs, resolved by the service from versioned profiles and actual state.
 * A null Double means unknown (never 0). Units: mm, degC, %, m2, L, L/min, dS/m.
 */
@Builder
public record WaterBalanceV2Input(
        LocalDate calcDate,
        String stage,
        boolean irrigationCutoff,
        double areaM2,
        Double latitudeDeg,
        // weather
        Reading rainfall, Reading et0, Reading tempMax, Reading tempMin, Reading rhMean,
        Reading et0Forecast,              // forecast ET0 of calcDate + 1
        // end-of-day soil moisture, calcDate and the day before
        Reading sensor, Reading sensorPrevious,
        // opening state
        Double openingMm,
        String openingBasis,              // previous_snapshot | v1_snapshot | baseline
        Integer openingGapDays,           // days between the opening state and calcDate beyond 1
        Double surfaceDepletionOpenMm,    // De carried from yesterday's accepted v2 snapshot
        Double wettedFractionOpen,        // f_w of the last wetting, carried the same way; null = unknown
        // soil
        double fieldCapacityMm, double wiltingPointMm, double maxDailyDrainageMm, double depletionFraction,
        double runoffFactor, Double rewMm, Double tewMm,
        // crop, current stage
        double kc, Double kcb, Double kcMax, Double heatThresholdC, double alphaHeat, double alphaExp,
        Double interceptionCapacityMm, double ksCritical, double targetFraction, Double ecThresholdDsM,
        // zone attributes
        Double exposureIndex, Double fCover,
        // irrigation
        Double plannedIrrigationMm,       // null = no plan
        Double actualIrrigationMm,        // null = nothing logged and no zone meter
        String actualIrrigationSource,    // zone_meter | irrigation_events
        boolean zoneMeterDataMissing,     // a zone meter exists but has no usable value for the day
        Double wettedFraction,            // f_w of the line(s) used today; null = unknown
        Double waterEcDsM,                // EC_w of the irrigation water
        List<Line> lines,                 // candidate lines for tomorrow's recommendation
        Double meteredVolumeL,            // zone meter volume
        Double lineCoveredVolumeL,        // part of it that line meters already account for (judged by hydraulics.line)
        Double expectedVolumeL,           // sum of line flow * running share * minutes of the irrigation not judged there
        Double faultyLineVolumeL,         // the same on lines with a diagnosed fault: how much really came is unknown
        boolean deferredToLine,           // hydraulics.line judges the day's irrigation: no zone check
        // calc config
        double irrigationEfficiency, double planDeviationFraction, int maxOpeningGapDays,
        double qLow, double qHigh, double dropToleranceMm) {

    /** One observed or imported value. Quality 'missing' wins over a number. */
    public record Reading(Double value, String quality, String source) {
        public Double known() {
            return "missing".equals(quality) ? null : value;
        }
    }

    public record Line(UUID id, String code, double flowLMin) {}
}
