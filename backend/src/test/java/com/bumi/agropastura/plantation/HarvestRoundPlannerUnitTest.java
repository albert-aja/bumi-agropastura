package com.bumi.agropastura.plantation;

import com.bumi.agropastura.plantation.HarvestRoundPlannerMath.BlockPlanInput;
import com.bumi.agropastura.plantation.HarvestRoundPlannerMath.PlannerConfig;
import com.bumi.agropastura.plantation.PlantationDtos.HarvestPlanBlockDto;
import com.bumi.agropastura.plantation.PlantationDtos.HarvestPlanDto;
import com.bumi.agropastura.plantation.PlantationDtos.HarvestPlanStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class HarvestRoundPlannerUnitTest {

    private static final LocalDate AS_OF = LocalDate.of(2026, 12, 29);
    private static final PlannerConfig DEFAULT_CONFIG = new PlannerConfig(
            10,
            BigDecimal.valueOf(1500),
            BigDecimal.valueOf(8000),
            "global_default",
            true);

    @Test
    void ordersBlocksByUrgency_overdueThenDueSoonThenNoHistoryThenOnTrack() {
        List<BlockPlanInput> inputs = List.of(
                new BlockPlanInput(UUID.randomUUID(), "B-ON", "On Track", AS_OF.minusDays(4), 10,
                        BigDecimal.valueOf(10), 1400, BigDecimal.valueOf(200), null),
                new BlockPlanInput(UUID.randomUUID(), "B-NONE", "Never Harvested", null, null,
                        BigDecimal.valueOf(10), 1400, null, null),
                new BlockPlanInput(UUID.randomUUID(), "B-SOON-0", "Due Today", AS_OF.minusDays(10), 10,
                        BigDecimal.valueOf(10), 1400, BigDecimal.valueOf(150), null),
                new BlockPlanInput(UUID.randomUUID(), "B-SOON-2", "Due In 2 Days", AS_OF.minusDays(8), 10,
                        BigDecimal.valueOf(10), 1400, BigDecimal.valueOf(150), null),
                new BlockPlanInput(UUID.randomUUID(), "B-OVER-2", "Overdue 2d", AS_OF.minusDays(12), 10,
                        BigDecimal.valueOf(10), 1400, BigDecimal.valueOf(200), null),
                new BlockPlanInput(UUID.randomUUID(), "B-OVER-7", "Overdue 7d", AS_OF.minusDays(17), 10,
                        BigDecimal.valueOf(10), 1400, BigDecimal.valueOf(200), null)
        );

        HarvestPlanDto plan = HarvestRoundPlannerMath.plan(AS_OF, inputs, DEFAULT_CONFIG);
        List<String> codes = plan.blocks().stream().map(HarvestPlanBlockDto::blockCode).toList();

        assertEquals(List.of("B-OVER-7", "B-OVER-2", "B-SOON-0", "B-SOON-2", "B-NONE", "B-ON"), codes);
        assertEquals("B-OVER-7", plan.blocks().get(0).blockCode());
        assertEquals(AS_OF.minusDays(7), plan.blocks().get(0).nextHarvestDate());
        assertEquals(AS_OF.plusDays(2), plan.blocks().get(3).nextHarvestDate());
        assertNull(plan.blocks().get(4).nextHarvestDate());
        assertEquals(AS_OF.plusDays(6), plan.blocks().get(5).nextHarvestDate());
        assertEquals(2, plan.totals().overdueCount());
        assertEquals(2, plan.totals().dueSoonCount());
        assertEquals(1, plan.totals().noHistoryCount());
        assertEquals(1, plan.totals().onTrackCount());
        assertTrue(plan.isPlaceholder());
        assertEquals("global_default", plan.configSource());
    }

    @Test
    void missingYieldBasis_returnsNullEstimatesNeverZero() {
        BlockPlanInput noYield = new BlockPlanInput(
                UUID.randomUUID(), "B-NOYIELD", "No Yield", AS_OF.minusDays(11), 10,
                BigDecimal.valueOf(5), 700, null, null);

        HarvestPlanDto plan = HarvestRoundPlannerMath.plan(AS_OF, List.of(noYield), DEFAULT_CONFIG);
        HarvestPlanBlockDto b = plan.blocks().get(0);

        assertEquals(HarvestPlanStatus.OVERDUE, b.status());
        assertNull(b.yieldBasis());
        assertNull(b.estimatedFfbKg());
        assertNull(b.suggestedCrewCount());
        assertNull(b.suggestedTruckTrips());
        assertNull(plan.totals().totalEstimatedFfbKg());
        assertNull(plan.totals().totalSuggestedCrewCount());
        assertNull(plan.totals().totalSuggestedTruckTrips());
    }

    @Test
    void neverHarvestedBlock_returnsNoHistoryAndNullDaysSince() {
        BlockPlanInput never = new BlockPlanInput(
                UUID.randomUUID(), "B-NEW", "New Block", null, null,
                BigDecimal.valueOf(8), null, null, null);

        HarvestPlanDto plan = HarvestRoundPlannerMath.plan(AS_OF, List.of(never), DEFAULT_CONFIG);
        HarvestPlanBlockDto b = plan.blocks().get(0);

        assertEquals(HarvestPlanStatus.NO_HISTORY, b.status());
        assertNull(b.lastHarvestDate());
        assertNull(b.nextHarvestDate());
        assertNull(b.daysSinceLastHarvest());
        assertNull(b.overdueDays());
        assertEquals(10, b.targetRotationDays());
    }

    @Test
    void ceilRounding_handlesExactMultiplesAndTinyPositiveVolumes() {
        assertEquals(1, HarvestRoundPlannerMath.ceilDivide(new BigDecimal("0.1"), BigDecimal.valueOf(1500)));
        assertEquals(1, HarvestRoundPlannerMath.ceilDivide(new BigDecimal("1500"), BigDecimal.valueOf(1500)));
        assertEquals(2, HarvestRoundPlannerMath.ceilDivide(new BigDecimal("1500.1"), BigDecimal.valueOf(1500)));
        assertEquals(1, HarvestRoundPlannerMath.ceilDivide(new BigDecimal("8000"), BigDecimal.valueOf(8000)));
        assertEquals(2, HarvestRoundPlannerMath.ceilDivide(new BigDecimal("8000.01"), BigDecimal.valueOf(8000)));
        assertNull(HarvestRoundPlannerMath.ceilDivide(BigDecimal.ZERO, BigDecimal.valueOf(1500)));
        assertNull(HarvestRoundPlannerMath.ceilDivide(null, BigDecimal.valueOf(1500)));
        assertNull(HarvestRoundPlannerMath.ceilDivide(BigDecimal.TEN, BigDecimal.ZERO));
    }

    @Test
    void yieldPerPalmFallback_estimatesAndSumsOnlyNonNullTotals() {
        BlockPlanInput byPalm = new BlockPlanInput(
                UUID.randomUUID(), "B-PALM", "By Palm", AS_OF.minusDays(9), 10,
                null, 1000, null, new BigDecimal("8.0001"));
        BlockPlanInput missing = new BlockPlanInput(
                UUID.randomUUID(), "B-MISS", "Missing", AS_OF.minusDays(12), 10,
                BigDecimal.valueOf(10), null, null, null);

        HarvestPlanDto plan = HarvestRoundPlannerMath.plan(AS_OF, List.of(byPalm, missing), DEFAULT_CONFIG);
        HarvestPlanBlockDto palmOut = plan.blocks().stream()
                .filter(b -> b.blockCode().equals("B-PALM")).findFirst().orElseThrow();

        assertEquals("yield_per_palm", palmOut.yieldBasis());
        assertEquals(new BigDecimal("8000.1"), palmOut.estimatedFfbKg());
        assertEquals(6, palmOut.suggestedCrewCount());
        assertEquals(2, palmOut.suggestedTruckTrips());

        assertEquals(new BigDecimal("8000.1"), plan.totals().totalEstimatedFfbKg());
        assertEquals(6, plan.totals().totalSuggestedCrewCount());
        assertEquals(2, plan.totals().totalSuggestedTruckTrips());
    }
}
