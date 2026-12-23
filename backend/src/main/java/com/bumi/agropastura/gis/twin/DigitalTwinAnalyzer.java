package com.bumi.agropastura.gis.twin;

import com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinInsightDto;
import com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinZoneDto;

import java.math.BigDecimal;
import java.util.*;

/**
 * Pure deterministic Farm Digital Twin cross-domain insight synthesizer.
 * Connects geography, Flora water balance, hydraulic coverage, DEM terrain heuristics,
 * cloud-masked satellite observations, and IoT instrumentation into advisory insights.
 * Never treats missing/cloudy observations as crop stress.
 */
public final class DigitalTwinAnalyzer {

    private static final BigDecimal RAIN_WATERLOG_THRESHOLD = BigDecimal.valueOf(15);

    private DigitalTwinAnalyzer() {}

    /** A satellite observation counts as usable when it is clear or only partially clouded. */
    public static boolean isValidSatellite(String satelliteQuality) {
        return "valid".equals(satelliteQuality) || "partial_cloud".equals(satelliteQuality);
    }

    public static String classifyConditionBand(
            String waterStatus,
            int activeAlertCount,
            BigDecimal ndviMean,
            boolean hydraulicallyConnected,
            String drainageClass,
            String runoffRiskClass
    ) {
        if ("CRITICAL".equals(waterStatus) || "STRESS".equals(waterStatus) || activeAlertCount > 0) {
            return "attention";
        }
        if (!hydraulicallyConnected
                || "waterlogging_prone".equals(drainageClass)
                || "high".equals(runoffRiskClass)
                || "very_high".equals(runoffRiskClass)) {
            return "watch";
        }
        if (waterStatus == null && ndviMean == null) {
            return "no_data";
        }
        return "optimal";
    }

    public static List<DigitalTwinInsightDto> deriveInsights(List<DigitalTwinZoneDto> zones) {
        List<DigitalTwinInsightDto> out = new ArrayList<>();
        for (DigitalTwinZoneDto z : zones) {
            // 1. Flora water deficit hotspot
            if ("CRITICAL".equals(z.waterStatus()) || "STRESS".equals(z.waterStatus())) {
                Map<String, Object> m = new LinkedHashMap<>();
                if (z.closingMm() != null) m.put("closingMm", z.closingMm());
                if (z.plannedIrrigationMm() != null) m.put("plannedMm", z.plannedIrrigationMm());
                if (z.actualIrrigationMm() != null) m.put("actualMm", z.actualIrrigationMm());
                out.add(new DigitalTwinInsightDto(
                        "WATER_DEFICIT_HOTSPOT",
                        "CRITICAL".equals(z.waterStatus()) ? "CRITICAL" : "WARNING",
                        z.zoneId(),
                        z.code(),
                        "flora",
                        m
                ));
            }

            // 2. Explicit hydraulic coverage gap
            if (!z.hydraulicallyConnected()) {
                out.add(new DigitalTwinInsightDto(
                        "HYDRAULIC_COVERAGE_GAP",
                        "WARNING",
                        z.zoneId(),
                        z.code(),
                        "irrigation",
                        Map.of("connectedSources", z.connectedWaterSourceCount())
                ));
            }

            // 3. Compound runoff + irrigation risk
            boolean highRunoff = "high".equals(z.runoffRiskClass()) || "very_high".equals(z.runoffRiskClass());
            boolean hasIrrigation = isPositive(z.actualIrrigationMm()) || isPositive(z.plannedIrrigationMm());
            if (highRunoff && hasIrrigation) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("runoffRiskClass", z.runoffRiskClass());
                if (z.slopeMeanDeg() != null) m.put("slopeMeanDeg", z.slopeMeanDeg());
                if (z.actualIrrigationMm() != null) m.put("actualMm", z.actualIrrigationMm());
                out.add(new DigitalTwinInsightDto(
                        "RUNOFF_IRRIGATION_RISK",
                        "WARNING",
                        z.zoneId(),
                        z.code(),
                        "terrain",
                        m
                ));
            }

            // 4. Compound waterlogging + rain/irrigation risk
            boolean wetGround = isPositive(z.actualIrrigationMm())
                    || (z.rainfallMm() != null && z.rainfallMm().compareTo(RAIN_WATERLOG_THRESHOLD) >= 0);
            if ("waterlogging_prone".equals(z.drainageClass()) && wetGround) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("drainageClass", z.drainageClass());
                if (z.rainfallMm() != null) m.put("rainfallMm", z.rainfallMm());
                if (z.actualIrrigationMm() != null) m.put("actualMm", z.actualIrrigationMm());
                out.add(new DigitalTwinInsightDto(
                        "WATERLOGGING_COMPOUND_RISK",
                        "WARNING",
                        z.zoneId(),
                        z.code(),
                        "terrain",
                        m
                ));
            }

            // 5. Cloud-blind satellite observation (informational, NOT crop stress)
            if ("cloudy_masked".equals(z.satelliteQuality()) || "missing".equals(z.satelliteQuality())) {
                out.add(new DigitalTwinInsightDto(
                        "CANOPY_CLOUD_BLIND",
                        "INFO",
                        z.zoneId(),
                        z.code(),
                        "satellite",
                        Map.of("quality", z.satelliteQuality())
                ));
            }

            // 6. Uninstrumented IoT coverage gap
            if (z.attachedDeviceCount() == 0) {
                out.add(new DigitalTwinInsightDto(
                        "IOT_COVERAGE_GAP",
                        "INFO",
                        z.zoneId(),
                        z.code(),
                        "iot",
                        Map.of("attachedDevices", 0)
                ));
            }
        }

        out.sort(Comparator.comparingInt((DigitalTwinInsightDto i) -> severityRank(i.severity()))
                .thenComparing(DigitalTwinInsightDto::zoneCode, Comparator.nullsLast(String::compareTo))
                .thenComparing(DigitalTwinInsightDto::code));
        return out;
    }

    private static boolean isPositive(BigDecimal v) {
        return v != null && v.compareTo(BigDecimal.ZERO) > 0;
    }

    private static int severityRank(String sev) {
        return switch (sev == null ? "" : sev) {
            case "CRITICAL" -> 0;
            case "WARNING" -> 1;
            default -> 2;
        };
    }
}
