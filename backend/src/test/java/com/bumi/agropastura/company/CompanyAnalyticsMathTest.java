package com.bumi.agropastura.company;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/** Pure offline math tests for H6 Whole Company analytics (Slices 17-20). */
class CompanyAnalyticsMathTest {

    @Test
    void pctDeltaAndPerUnit_handleZeroAndNullSafely() {
        assertEquals(new BigDecimal("25.0"),
                CompanyAnalyticsService.pctDelta(new BigDecimal("100"), new BigDecimal("125")));
        assertEquals(new BigDecimal("-20.0"),
                CompanyAnalyticsService.pctDelta(new BigDecimal("50"), new BigDecimal("40")));
        assertNull(CompanyAnalyticsService.pctDelta(BigDecimal.ZERO, new BigDecimal("10")));
        assertNull(CompanyAnalyticsService.pctDelta(null, new BigDecimal("10")));

        assertEquals(new BigDecimal("12.50"),
                CompanyAnalyticsService.perUnit(new BigDecimal("100"), new BigDecimal("8")));
        assertNull(CompanyAnalyticsService.perUnit(new BigDecimal("100"), BigDecimal.ZERO));
        assertNull(CompanyAnalyticsService.perUnit(null, new BigDecimal("8")));
    }

    @Test
    void whatIf_completeBaselineComputesExactProjectedMargin() {
        var calc = CompanyAnalyticsService.simulateWhatIf(
                new BigDecimal("1000000"),
                new BigDecimal("100000"),
                new BigDecimal("200000"),
                new BigDecimal("300000"),
                false,
                new BigDecimal("10"),
                new BigDecimal("20"),
                new BigDecimal("5"),
                new BigDecimal("10"));

        // Income: 1,000,000 * 1.05 * 1.10 = 1,155,000
        assertEquals(new BigDecimal("1155000.00"), calc.projectedIncome());
        // Water: 110,000; Feed: 240,000; Other: 300,000 -> Known: 650,000
        assertEquals(new BigDecimal("110000.00"), calc.projectedWaterCost());
        assertEquals(new BigDecimal("240000.00"), calc.projectedFeedCost());
        assertEquals(new BigDecimal("650000.00"), calc.projectedTotalCost());
        // Baseline margin 400,000; Projected margin 505,000 -> Delta +105,000
        assertEquals(new BigDecimal("400000.00"), calc.baselineMargin());
        assertEquals(new BigDecimal("505000.00"), calc.projectedMargin());
        assertEquals(new BigDecimal("105000.00"), calc.marginDelta());
        assertEquals(new BigDecimal("50000.00"), calc.knownCostDelta());
    }

    @Test
    void whatIf_incompleteBaselineKeepsTotalAndMarginNull() {
        var calc = CompanyAnalyticsService.simulateWhatIf(
                new BigDecimal("500000"),
                new BigDecimal("50000"),
                BigDecimal.ZERO,
                new BigDecimal("100000"),
                true,
                new BigDecimal("20"),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO);

        assertNull(calc.baselineTotalCost());
        assertNull(calc.baselineMargin());
        assertNull(calc.projectedTotalCost());
        assertNull(calc.projectedMargin());
        assertNull(calc.marginDelta());
        assertEquals(new BigDecimal("10000.00"), calc.knownCostDelta());
    }

    @Test
    void machineRisk_scoresSparseDownHealthyAndHighRisk() {
        var sparse = CompanyAnalyticsService.scoreMachineRisk(
                2, 10, BigDecimal.ZERO, 0, BigDecimal.ZERO, 10, false);
        assertEquals("insufficient_data", sparse.riskLevel());
        assertFalse(sparse.sufficientHistory());
        assertEquals(0, sparse.riskScore());
        assertTrue(sparse.reasonCodes().contains("INSUFFICIENT_HISTORY"));

        var downSparse = CompanyAnalyticsService.scoreMachineRisk(
                1, 0, BigDecimal.ZERO, 1, new BigDecimal("24"), null, true);
        assertEquals("medium", downSparse.riskLevel());
        assertTrue(downSparse.reasonCodes().contains("CURRENTLY_DOWN"));

        var high = CompanyAnalyticsService.scoreMachineRisk(
                12, 180, new BigDecimal("650"), 4, new BigDecimal("60"), 120, true);
        assertEquals("high", high.riskLevel());
        assertEquals(100, high.riskScore());
        assertTrue(high.reasonCodes().contains("FREQUENT_BREAKDOWNS"));
        assertTrue(high.reasonCodes().contains("HIGH_DOWNTIME"));
        assertTrue(high.reasonCodes().contains("OVERDUE_MAINTENANCE"));
        assertTrue(high.reasonCodes().contains("HIGH_USAGE_HOURS"));

        var healthy = CompanyAnalyticsService.scoreMachineRisk(
                10, 180, new BigDecimal("220"), 0, BigDecimal.ZERO, 14, false);
        assertEquals("low", healthy.riskLevel());
        assertEquals(0, healthy.riskScore());
        assertTrue(healthy.reasonCodes().isEmpty());
    }

    @Test
    void sustainabilityIntensities_handleZeroOutputAndNutrients() {
        var ok = CompanyAnalyticsService.computeSustainabilityIntensities(
                new BigDecimal("10"), new BigDecimal("250"), new BigDecimal("300"),
                new BigDecimal("100"), new BigDecimal("500"));
        assertEquals(new BigDecimal("25.00"), ok.waterM3PerTonne());
        assertEquals(new BigDecimal("30.00"), ok.purchasedNutrientKgPerTonne());
        assertEquals(new BigDecimal("10.00"), ok.reusedNutrientKgPerTonne());
        assertEquals(new BigDecimal("50.00"), ok.circularReuseKgPerTonne());
        assertEquals(new BigDecimal("25.0"), ok.nutrientReuseSharePct());

        var zeroOut = CompanyAnalyticsService.computeSustainabilityIntensities(
                BigDecimal.ZERO, new BigDecimal("100"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        assertNull(zeroOut.waterM3PerTonne());
        assertNull(zeroOut.purchasedNutrientKgPerTonne());
        assertNull(zeroOut.nutrientReuseSharePct());

        var noIrrigation = CompanyAnalyticsService.computeSustainabilityIntensities(
                new BigDecimal("10"), null, new BigDecimal("50"), BigDecimal.ZERO, BigDecimal.ZERO);
        assertNull(noIrrigation.waterM3PerTonne());
        assertEquals(new BigDecimal("5.00"), noIrrigation.purchasedNutrientKgPerTonne());
    }
}
