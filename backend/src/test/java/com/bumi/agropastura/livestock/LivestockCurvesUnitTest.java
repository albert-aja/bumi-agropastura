package com.bumi.agropastura.livestock;

import com.bumi.agropastura.livestock.LivestockCurvesMath.DailyOutputSample;
import com.bumi.agropastura.livestock.LivestockDtos.PaddockRestDto;
import com.bumi.agropastura.livestock.LivestockDtos.ProductionCurveDto;
import com.bumi.agropastura.livestock.LivestockDtos.TargetWeightPlanDto;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LivestockCurvesUnitTest {

    private static final UUID FARM_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID GROUP_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final LocalDate AS_OF = LocalDate.of(2026, 12, 29);

    @Test
    void missingCollectionDay_staysNullAndNeverTriggersOrClosesAlert() {
        List<DailyOutputSample> samples = List.of(
                new DailyOutputSample(AS_OF.minusDays(4), BigDecimal.valueOf(100)),
                new DailyOutputSample(AS_OF.minusDays(3), BigDecimal.valueOf(100)),
                new DailyOutputSample(AS_OF.minusDays(2), BigDecimal.valueOf(100)),
                new DailyOutputSample(AS_OF.minusDays(1), BigDecimal.valueOf(100))
                // AS_OF intentionally unlogged
        );

        ProductionCurveDto curve = LivestockCurvesMath.evaluateProductionCurve(
                FARM_ID, GROUP_ID, "DAIRY-A", "milk", 10, samples, AS_OF, 5, BigDecimal.valueOf(20));

        assertEquals(new BigDecimal("10.000"), curve.baselineRate());
        assertNull(curve.latestRate());
        assertNull(curve.dropPct());
        assertEquals("NONE", curve.alertAction());
        assertFalse(curve.alertTriggered());
        assertTrue(curve.points().get(curve.points().size() - 1).missing());
        assertEquals(FARM_ID + ":" + GROUP_ID + ":PRODUCTION_CURVE_DROP", curve.dedupKey());
    }

    @Test
    void milkDropAboveThreshold_opensProductionCurveDropAlert() {
        List<DailyOutputSample> samples = List.of(
                new DailyOutputSample(AS_OF.minusDays(3), BigDecimal.valueOf(100)),
                new DailyOutputSample(AS_OF.minusDays(2), BigDecimal.valueOf(100)),
                new DailyOutputSample(AS_OF.minusDays(1), BigDecimal.valueOf(100)),
                new DailyOutputSample(AS_OF, BigDecimal.valueOf(70))
        );

        ProductionCurveDto curve = LivestockCurvesMath.evaluateProductionCurve(
                FARM_ID, GROUP_ID, "DAIRY-A", "milk", 10, samples, AS_OF, 4, BigDecimal.valueOf(20));

        assertEquals(new BigDecimal("10.000"), curve.baselineRate());
        assertEquals(new BigDecimal("7.000"), curve.latestRate());
        assertEquals(new BigDecimal("30.00"), curve.dropPct());
        assertEquals("PRODUCTION_CURVE_DROP", curve.alertCode());
        assertEquals("OPEN", curve.alertAction());
        assertTrue(curve.alertTriggered());
    }

    @Test
    void eggRecoveryWithinThreshold_resolvesAlert() {
        List<DailyOutputSample> samples = List.of(
                new DailyOutputSample(AS_OF.minusDays(3), BigDecimal.valueOf(80)),
                new DailyOutputSample(AS_OF.minusDays(2), BigDecimal.valueOf(80)),
                new DailyOutputSample(AS_OF.minusDays(1), BigDecimal.valueOf(80)),
                new DailyOutputSample(AS_OF, BigDecimal.valueOf(78))
        );

        ProductionCurveDto curve = LivestockCurvesMath.evaluateProductionCurve(
                FARM_ID, GROUP_ID, "LAYER-1", "egg", 100, samples, AS_OF, 4, BigDecimal.valueOf(20));

        assertEquals("%", curve.unit());
        assertEquals(new BigDecimal("78.00"), curve.latestRate());
        assertEquals("RESOLVE", curve.alertAction());
        assertFalse(curve.alertTriggered());
    }

    @Test
    void staleWeighingOver30Days_returnsNullSaleDateNoRecentSample() {
        TargetWeightPlanDto plan = LivestockCurvesMath.projectSaleDate(
                GROUP_ID, "GOAT-1", "goat",
                AS_OF.minusDays(61), BigDecimal.valueOf(20),
                AS_OF.minusDays(31), BigDecimal.valueOf(26),
                BigDecimal.valueOf(35),
                AS_OF);

        assertEquals("no_recent_sample", plan.status());
        assertNull(plan.daysToTarget());
        assertNull(plan.projectedSaleDate());
        assertEquals(new BigDecimal("0.2000"), plan.adgKgDay());
    }

    @Test
    void adgProjection_matchesLivestockMath() {
        LocalDate firstOn = AS_OF.minusDays(20);
        LocalDate lastOn = AS_OF.minusDays(10);
        BigDecimal firstKg = BigDecimal.valueOf(20);
        BigDecimal lastKg = BigDecimal.valueOf(25);
        BigDecimal expectedAdg = LivestockMath.averageDailyGain(firstKg, firstOn, lastKg, lastOn);

        TargetWeightPlanDto plan = LivestockCurvesMath.projectSaleDate(
                GROUP_ID, "GOAT-2", "goat", firstOn, firstKg, lastOn, lastKg,
                BigDecimal.valueOf(30), AS_OF);

        assertEquals("on_track", plan.status());
        assertEquals(expectedAdg, plan.adgKgDay());
        assertEquals(10, plan.daysToTarget());
        assertEquals(lastOn.plusDays(10), plan.projectedSaleDate());
    }

    @Test
    void paddockRestStatus_distinguishesReadyRestingOccupiedAndMissing() {
        PaddockRestDto ready = LivestockCurvesMath.computePaddockRest(
                UUID.randomUUID(), "P-01", "North", AS_OF.minusDays(28), 21,
                new BigDecimal("1850.50"), false, AS_OF);
        PaddockRestDto resting = LivestockCurvesMath.computePaddockRest(
                UUID.randomUUID(), "P-02", "South", AS_OF.minusDays(10), 21,
                null, false, AS_OF);
        PaddockRestDto occupied = LivestockCurvesMath.computePaddockRest(
                UUID.randomUUID(), "P-03", "East", AS_OF.minusDays(30), 21,
                null, true, AS_OF);
        PaddockRestDto noHistory = LivestockCurvesMath.computePaddockRest(
                UUID.randomUUID(), "P-04", "West", null, 21,
                null, false, AS_OF);

        assertEquals("READY", ready.status());
        assertEquals(28, ready.daysRested());
        assertEquals(new BigDecimal("1850.50"), ready.residualForageKgDmHa());

        assertEquals("RESTING", resting.status());
        assertEquals(10, resting.daysRested());
        assertNull(resting.residualForageKgDmHa());

        assertEquals("RESTING", occupied.status());
        assertEquals(0, occupied.daysRested());
        assertTrue(occupied.occupied());

        assertEquals("NO_HISTORY", noHistory.status());
        assertNull(noHistory.daysRested());
    }
}
