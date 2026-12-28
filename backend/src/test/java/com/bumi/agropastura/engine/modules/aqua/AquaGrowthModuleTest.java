package com.bumi.agropastura.engine.modules.aqua;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bumi.agropastura.engine.modules.aqua.AquaGrowthModule.GrowthConfig;
import com.bumi.agropastura.engine.modules.aqua.AquaGrowthModule.GrowthInput;
import com.bumi.agropastura.engine.modules.aqua.AquaGrowthModule.WeightBand;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AquaGrowthModuleTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 28);
    static final GrowthConfig TEST_CONFIG = new GrowthConfig(30, Map.of(
            "TEST_FISH", List.of(
                    new WeightBand(1, 50.0, 5.0, 3.0),
                    new WeightBand(50, null, 3.0, 2.0))));

    @Test
    void grows_fromSample() {
        var out = AquaGrowthModule.compute(new GrowthInput(
                "TEST_FISH", true, TODAY, TODAY.minusDays(10),
                new BigDecimal("100"), 950L, false, new BigDecimal("50"), true, TEST_CONFIG));
        assertEquals(new BigDecimal("121.90"), out.estimatedAvgWeightG());
        assertTrue(out.missing().isEmpty());
    }

    @Test
    void advice_usesWeightBand() {
        var out = AquaGrowthModule.compute(new GrowthInput(
                "TEST_FISH", true, TODAY, TODAY,
                new BigDecimal("100"), 950L, false, new BigDecimal("28.5"), true, TEST_CONFIG));
        assertEquals(new BigDecimal("95.00"), out.estimatedBiomassKg());
        assertEquals(new BigDecimal("2.85"), out.feedAdviceKg());
        assertEquals(new BigDecimal("10.0"), out.feedStockDays());
    }

    @Test
    void sampleOver30Days_givesNoNumbers() {
        var out = AquaGrowthModule.compute(new GrowthInput(
                "TEST_FISH", true, TODAY, TODAY.minusDays(31),
                new BigDecimal("100"), 950L, false, new BigDecimal("28.5"), true, TEST_CONFIG));
        assertNull(out.estimatedAvgWeightG());
        assertNull(out.estimatedBiomassKg());
        assertNull(out.feedAdviceKg());
        assertNull(out.feedStockDays());
        assertEquals(List.of("no_recent_sample"), out.missing());
    }

    @Test
    void lowOxygen_givesNoAmount() {
        var out = AquaGrowthModule.compute(new GrowthInput(
                "TEST_FISH", true, TODAY, TODAY,
                new BigDecimal("100"), 950L, true, new BigDecimal("28.5"), true, TEST_CONFIG));
        assertEquals(new BigDecimal("95.00"), out.estimatedBiomassKg());
        assertNull(out.feedAdviceKg());
        assertTrue(out.missing().contains("check_water_first"));
    }

    @Test
    void noConfig_givesNoConfig() {
        var out = AquaGrowthModule.compute(new GrowthInput(
                "KERAPU", true, TODAY, TODAY,
                new BigDecimal("100"), 950L, false, new BigDecimal("28.5"), true, TEST_CONFIG));
        assertNull(out.estimatedAvgWeightG());
        assertEquals(List.of("no_config"), out.missing());
    }

    @Test
    void seaweedCohort_isSkipped() {
        var out = AquaGrowthModule.compute(new GrowthInput(
                "COTTONII", false, TODAY, TODAY,
                new BigDecimal("100"), 950L, false, new BigDecimal("28.5"), true, TEST_CONFIG));
        assertNull(out.estimatedAvgWeightG());
        assertNull(out.feedAdviceKg());
        assertTrue(out.missing().isEmpty());
    }
}
