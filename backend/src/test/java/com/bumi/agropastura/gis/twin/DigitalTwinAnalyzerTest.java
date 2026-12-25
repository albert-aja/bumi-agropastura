package com.bumi.agropastura.gis.twin;

import com.bumi.agropastura.gis.dto.GisDtos.DigitalTwinZoneDto;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DigitalTwinAnalyzerTest {

    private static DigitalTwinZoneDto zone(
            String code, String waterStatus, int alerts, boolean connected,
            String drainage, String runoff, BigDecimal rain, BigDecimal actualIrr,
            String satQuality, BigDecimal ndvi, int devices
    ) {
        return new DigitalTwinZoneDto(
                UUID.randomUUID(), code, code, "B-1",
                BigDecimal.valueOf(1000), BigDecimal.valueOf(1000), UUID.randomUUID(), 1,
                BigDecimal.valueOf(107.6), BigDecimal.valueOf(-6.9), null,
                "CORN", "growing", "active",
                null, LocalDate.of(2026, 3, 1), waterStatus, BigDecimal.valueOf(100), BigDecimal.valueOf(90),
                BigDecimal.valueOf(10), actualIrr, actualIrr, rain, BigDecimal.valueOf(31), BigDecimal.valueOf(5),
                alerts, connected, connected ? 1 : 0,
                BigDecimal.valueOf(770), BigDecimal.valueOf(5), "moderate", drainage, runoff,
                LocalDate.of(2026, 3, 1), satQuality, ndvi, null, null, null,
                devices,
                DigitalTwinAnalyzer.classifyConditionBand(waterStatus, alerts, ndvi, connected, drainage, runoff)
        );
    }

    @Test
    void classifyConditionBand_distinguishesOptimalWatchAttentionAndNoData() {
        assertEquals("attention", DigitalTwinAnalyzer.classifyConditionBand("CRITICAL", 0, BigDecimal.valueOf(0.7), true, "well_drained", "low"));
        assertEquals("attention", DigitalTwinAnalyzer.classifyConditionBand("OK", 1, BigDecimal.valueOf(0.7), true, "well_drained", "low"));
        assertEquals("watch", DigitalTwinAnalyzer.classifyConditionBand("OK", 0, BigDecimal.valueOf(0.7), false, "well_drained", "low"));
        assertEquals("watch", DigitalTwinAnalyzer.classifyConditionBand("OK", 0, BigDecimal.valueOf(0.7), true, "waterlogging_prone", "low"));
        assertEquals("no_data", DigitalTwinAnalyzer.classifyConditionBand(null, 0, null, true, "well_drained", "low"));
        assertEquals("optimal", DigitalTwinAnalyzer.classifyConditionBand("OK", 0, BigDecimal.valueOf(0.7), true, "well_drained", "low"));
    }

    @Test
    void deriveInsights_emitsAllSixCodesSortedBySeverity() {
        var zCrit = zone("Z-1", "CRITICAL", 1, false, "well_drained", "high", BigDecimal.ZERO, BigDecimal.valueOf(8), "cloudy_masked", null, 0);
        var zWet = zone("Z-2", "OK", 0, true, "waterlogging_prone", "low", BigDecimal.valueOf(20), BigDecimal.ZERO, "valid", BigDecimal.valueOf(0.7), 1);

        var insights = DigitalTwinAnalyzer.deriveInsights(List.of(zCrit, zWet));
        var codes = insights.stream().map(i -> i.code()).toList();
        assertTrue(codes.contains("WATER_DEFICIT_HOTSPOT"));
        assertTrue(codes.contains("HYDRAULIC_COVERAGE_GAP"));
        assertTrue(codes.contains("RUNOFF_IRRIGATION_RISK"));
        assertTrue(codes.contains("WATERLOGGING_COMPOUND_RISK"));
        assertTrue(codes.contains("CANOPY_CLOUD_BLIND"));
        assertTrue(codes.contains("IOT_COVERAGE_GAP"));

        assertEquals("CRITICAL", insights.get(0).severity());
        assertEquals("INFO", insights.get(insights.size() - 1).severity());
    }
}
