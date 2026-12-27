package com.bumi.agropastura.palm;

import com.bumi.agropastura.palm.PalmHarvestDtos.PalmPlantingYearSummaryDto;
import com.bumi.agropastura.palm.PalmHarvestMath.BlockCohortInput;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PalmHarvestMathTest {

    @Test
    void averageBunchWeight_usesWeighedBunchesOnly() {
        assertNull(PalmHarvestMath.averageBunchWeightKg(10, null));
        assertNull(PalmHarvestMath.averageBunchWeightKg(0, BigDecimal.ZERO));
        assertEquals(
                new BigDecimal("18.500"),
                PalmHarvestMath.averageBunchWeightKg(20, new BigDecimal("370.000")));
    }

    @Test
    void yieldTonPerHa_requiresPositiveAreaAndWeight() {
        assertNull(PalmHarvestMath.yieldTonPerHa(null, new BigDecimal("10000")));
        assertNull(PalmHarvestMath.yieldTonPerHa(new BigDecimal("2500"), null));
        assertNull(PalmHarvestMath.yieldTonPerHa(new BigDecimal("2500"), BigDecimal.ZERO));
        // 2500 kg on 10000 m2 (1 ha) = 2.500 t/ha
        assertEquals(
                new BigDecimal("2.500"),
                PalmHarvestMath.yieldTonPerHa(new BigDecimal("2500"), new BigDecimal("10000")));
        // 6000 kg on 25000 m2 (2.5 ha) = 2.400 t/ha
        assertEquals(
                new BigDecimal("2.400"),
                PalmHarvestMath.yieldTonPerHa(new BigDecimal("6000"), new BigDecimal("25000")));
    }

    @Test
    void palmsPerHa_needsCountAndArea() {
        assertNull(PalmHarvestMath.palmsPerHa(null, new BigDecimal("10000")));
        assertNull(PalmHarvestMath.palmsPerHa(0, new BigDecimal("10000")));
        assertNull(PalmHarvestMath.palmsPerHa(140, null));
        assertNull(PalmHarvestMath.palmsPerHa(140, BigDecimal.ZERO));
        // 143 palms on 1 ha
        assertEquals(new BigDecimal("143.0"), PalmHarvestMath.palmsPerHa(143, new BigDecimal("10000")));
        // 280 palms on 2 ha = 140 per ha
        assertEquals(new BigDecimal("140.0"), PalmHarvestMath.palmsPerHa(280, new BigDecimal("20000")));
    }

    @Test
    void kgPerPalm_needsWeightAndCount() {
        assertNull(PalmHarvestMath.kgPerPalm(null, 100));
        assertNull(PalmHarvestMath.kgPerPalm(new BigDecimal("1000"), null));
        assertNull(PalmHarvestMath.kgPerPalm(new BigDecimal("1000"), 0));
        assertEquals(new BigDecimal("12.50"), PalmHarvestMath.kgPerPalm(new BigDecimal("1000"), 80));
    }

    @Test
    void rotationStats_deduplicatesSameDayAndDetectsOverdue() {
        var stats = PalmHarvestMath.rotationStats(
                List.of(
                        LocalDate.of(2026, 3, 1),
                        LocalDate.of(2026, 3, 1),
                        LocalDate.of(2026, 3, 9),
                        LocalDate.of(2026, 3, 19)),
                LocalDate.of(2026, 3, 19),
                LocalDate.of(2026, 3, 30),
                10);

        assertEquals(LocalDate.of(2026, 3, 19), stats.lastHarvestDate());
        assertEquals(10, stats.latestRotationDays());
        assertEquals(new BigDecimal("9.0"), stats.avgRotationDays());
        assertEquals(11, stats.daysSinceLastHarvest());
        assertTrue(stats.rotationOverdue());

        var single = PalmHarvestMath.rotationStats(
                List.of(LocalDate.of(2026, 3, 19)),
                LocalDate.of(2026, 3, 19),
                LocalDate.of(2026, 3, 25),
                10);
        assertNull(single.latestRotationDays());
        assertNull(single.avgRotationDays());
        assertEquals(6, single.daysSinceLastHarvest());
        assertFalse(single.rotationOverdue());
    }

    @Test
    void lossesAndLossRate_preserveNullVsZero() {
        assertNull(PalmHarvestMath.totalBunchLosses(null, null));
        assertEquals(0L, PalmHarvestMath.totalBunchLosses(0L, null));
        assertEquals(5L, PalmHarvestMath.totalBunchLosses(2L, 3L));

        assertNull(PalmHarvestMath.lossRatePct(100, null));
        assertNull(PalmHarvestMath.lossRatePct(0, 0L));
        assertEquals(new BigDecimal("0.00"), PalmHarvestMath.lossRatePct(100, 0L));
        // 5 / (95 + 5) = 5.00%
        assertEquals(new BigDecimal("5.00"), PalmHarvestMath.lossRatePct(95, 5L));
    }

    @Test
    void byPlantingYear_groupsAscendingWithNullLastAndSkipsMissingAreasForYield() {
        List<PalmPlantingYearSummaryDto> cohorts = PalmHarvestMath.byPlantingYear(List.of(
                new BlockCohortInput(null, new BigDecimal("10000"), 10, 10, new BigDecimal("100"), null, null),
                new BlockCohortInput(2018, new BigDecimal("10000"), 100, 80, new BigDecimal("1600"), 4L, new BigDecimal("12.5")),
                new BlockCohortInput(2018, null, 20, 20, new BigDecimal("400"), 1L, new BigDecimal("2.5")),
                new BlockCohortInput(2014, new BigDecimal("20000"), 50, 0, null, 0L, BigDecimal.ZERO)));

        assertEquals(3, cohorts.size());
        assertEquals(2014, cohorts.get(0).plantingYear());
        assertNull(cohorts.get(0).avgBunchWeightKg());
        assertNull(cohorts.get(0).yieldTonPerHa());
        assertEquals(0L, cohorts.get(0).totalBunchLosses());
        assertEquals(BigDecimal.ZERO, cohorts.get(0).looseFruitLossKg());

        PalmPlantingYearSummaryDto c2018 = cohorts.get(1);
        assertEquals(2018, c2018.plantingYear());
        assertEquals(2, c2018.blockCount());
        assertEquals(120, c2018.bunchCount());
        assertEquals(100, c2018.weighedBunchCount());
        // ABW = (1600 + 400) / (80 + 20) = 20.000
        assertEquals(new BigDecimal("20.000"), c2018.avgBunchWeightKg());
        // Yield uses strictly the block with both weight & area: 1600 kg on 1 ha = 1.600 t/ha
        assertEquals(new BigDecimal("1.600"), c2018.yieldTonPerHa());
        assertEquals(5L, c2018.totalBunchLosses());
        assertEquals(new BigDecimal("15.0"), c2018.looseFruitLossKg());

        assertNull(cohorts.get(2).plantingYear());
    }
}
