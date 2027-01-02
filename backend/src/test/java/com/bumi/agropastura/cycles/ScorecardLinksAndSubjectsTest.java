package com.bumi.agropastura.cycles;

import com.bumi.agropastura.cycles.CycleDtos.CycleTargets;
import com.bumi.agropastura.cycles.CycleDtos.Metric;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ScorecardLinksAndSubjectsTest {

    @Test
    void cycleTypeSupportsAllSixSubjectsWithProperScopes() {
        assertEquals(CycleType.HORT_CYCLE, CycleType.fromDb("hort_cycle"));
        assertEquals("crop", CycleType.HORT_CYCLE.scope());
        assertEquals("horticulture_hydroponics", CycleType.HORT_CYCLE.moduleKey());

        assertEquals(CycleType.BIOCONVERSION_BATCH, CycleType.fromDb("bioconversion_batch"));
        assertEquals("bioconversion", CycleType.BIOCONVERSION_BATCH.scope());
        assertEquals("bioconversion_substrate", CycleType.BIOCONVERSION_BATCH.moduleKey());

        assertEquals(CycleType.PALM_BLOCK, CycleType.fromDb("palm_block"));
        assertEquals("crop", CycleType.PALM_BLOCK.scope());
        assertEquals("crop_plantation", CycleType.PALM_BLOCK.moduleKey());
    }

    @Test
    void newScorecardTypesOmitIrrelevantFcrAndSurvivalAndPreserveNulls() {
        LocalDate start = LocalDate.of(2027, 1, 1);
        LocalDate end = LocalDate.of(2027, 1, 10);
        CycleFacts facts = new CycleFacts("HC-1", null, null, null, start, end, null, null, null,
                Set.of("no_harvest_weight"), Set.of());

        for (CycleType type : List.of(CycleType.HORT_CYCLE, CycleType.BIOCONVERSION_BATCH, CycleType.PALM_BLOCK)) {
            List<Metric> metrics = ScorecardMath.metrics(type, facts, CycleTargets.NONE, null, List.of("no_cost", "no_output"));
            assertEquals(List.of("duration_days", "yield_kg", "unit_cost_idr"),
                    metrics.stream().map(Metric::key).toList());
            assertEquals(BigDecimal.TEN, metrics.get(0).actual());
            assertNull(metrics.get(1).actual());
            assertNull(metrics.get(2).actual());
        }
    }
}
