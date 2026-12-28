package com.bumi.agropastura.engine;

import static org.junit.jupiter.api.Assertions.*;

import com.bumi.agropastura.engine.modules.meat.MeatCarcassModule;
import com.bumi.agropastura.engine.modules.meat.MeatCarcassModule.CarcassInput;
import org.junit.jupiter.api.Test;

/** Golden tests for Slice 4A (meat.carcass@1). */
class MeatCarcassGoldenTest {

    @Test
    void shrunkLw_toHcw_toCcw_andPredictedLines_balanceCleanly() {
        // LW=500, shrink=0.04 -> 480; dressing=0.56 -> 268.8; cooler=0.02 -> 263.424
        var out = MeatCarcassModule.compute(new CarcassInput(
                500.0, 0.04, 0.56, 0.02, 0.70, 0.20, 0.10, 0.12, 0.5,
                null, null, null, null, null, null,
                10000000.0, true));
        assertFalse(out.incomplete());
        assertEquals(480.0, out.shrunkLwKg().doubleValue(), 0.01);
        assertEquals(268.8, out.predictedHcwKg().doubleValue(), 0.01);
        assertEquals(263.424, out.predictedCcwKg().doubleValue(), 0.01);
        assertEquals(184.397, out.predictedSaleableKg().doubleValue(), 0.01);
        assertEquals(0.0, out.massBalanceDeltaKg().doubleValue(), 0.01);
        assertTrue(out.flags().isEmpty());
        assertNotNull(out.costPerKgHcw());
        assertNotNull(out.costPerKgCcw());
    }

    @Test
    void actualCutBreakdownMismatch_emitsMassBalanceFlag_andIncompleteCostStaysNull() {
        var out = MeatCarcassModule.compute(new CarcassInput(
                500.0, 0.04, 0.56, 0.02, 0.70, 0.20, 0.10, 0.12, 0.5,
                268.0, 260.0, 175.0, 50.0, 20.0, 240.0,
                null, false));
        assertTrue(out.flags().contains(MeatCarcassModule.FLAG_MASS_MISMATCH));
        assertEquals(15.0, out.massBalanceDeltaKg().doubleValue(), 0.01);
        assertNull(out.costPerKgHcw());
        assertNull(out.costPerKgCcw());
    }

    @Test
    void missingLiveWeight_isIncomplete() {
        var out = MeatCarcassModule.compute(new CarcassInput(
                null, 0.04, 0.56, 0.02, 0.70, 0.20, 0.10, 0.12, 0.5,
                null, null, null, null, null, null, null, false));
        assertTrue(out.incomplete());
        assertTrue(out.missing().contains("live_weight_kg"));
    }
}
