package com.bumi.agropastura.engine;

import static org.junit.jupiter.api.Assertions.*;

import com.bumi.agropastura.engine.modules.flora.FloraHydroSolutionModule;
import com.bumi.agropastura.engine.modules.flora.FloraHydroSolutionModule.HydroInput;
import org.junit.jupiter.api.Test;

/** Golden tests for Slice 3B (flora.hydro_solution@1). */
class FloraHydroSolutionGoldenTest {

    @Test
    void ecLow_calculatesStockABTopUp_andSkipsWhenVolumeMissing() {
        // target mid = (1.6 + 2.0)/2 = 1.8; EC=1.2; V=100 L; k=5 mL/L/mS·cm => (1.8-1.2)*100*5 = 300.0 mL each
        var out = FloraHydroSolutionModule.compute(new HydroInput(
                1.2, true, 0.02, 22.0, 5.8, 6.5, 100.0, 0.2,
                1.6, 2.0, 5.5, 6.2, 26.0, 5.0, 5.0, 3, 14));
        assertFalse(out.incomplete());
        assertTrue(out.flags().contains(FloraHydroSolutionModule.FLAG_EC_LOW));
        assertEquals(300.0, out.stockAMl().doubleValue(), 0.1);
        assertEquals(300.0, out.stockBMl().doubleValue(), 0.1);

        // Missing volume skips dosing while still flagging HYDRO_EC_LOW.
        var noVol = FloraHydroSolutionModule.compute(new HydroInput(
                1.2, true, 0.02, 22.0, 5.8, 6.5, null, 0.2,
                1.6, 2.0, 5.5, 6.2, 26.0, 5.0, 5.0, 3, 14));
        assertTrue(noVol.flags().contains(FloraHydroSolutionModule.FLAG_EC_LOW));
        assertNull(noVol.stockAMl());
    }

    @Test
    void ecHigh_drainAndReplaceAtConstantVolume_andGuardsHighSourceEc() {
        // EC=2.6, target mid=1.8, source=0.2, V=100 => 100 * (2.6 - 1.8) / (2.6 - 0.2) = 33.33 L
        var mod = new FloraHydroSolutionModule(new HydroInput(
                2.6, true, 0.02, 22.0, 5.8, 6.5, 100.0, 0.2,
                1.6, 2.0, 5.5, 6.2, 26.0, 5.0, 5.0, 3, 14));
        var ctx = new CalculationEngine().run(mod, mod.newContext());
        var out = FloraHydroSolutionModule.compute(new HydroInput(
                2.6, true, 0.02, 22.0, 5.8, 6.5, 100.0, 0.2,
                1.6, 2.0, 5.5, 6.2, 26.0, 5.0, 5.0, 3, 14));
        assertTrue(out.flags().contains(FloraHydroSolutionModule.FLAG_EC_HIGH));
        assertEquals(33.33, out.drainReplaceL().doubleValue(), 0.05);
        assertTrue(ctx.traceV2().get(1).note().contains("constant reservoir volume"));

        // Source EC >= target mid -> skip dilution and emit HYDRO_SOURCE_WATER_EC_TOO_HIGH.
        var badSource = FloraHydroSolutionModule.compute(new HydroInput(
                2.6, true, 0.02, 22.0, 5.8, 6.5, 100.0, 1.9,
                1.6, 2.0, 5.5, 6.2, 26.0, 5.0, 5.0, 3, 14));
        assertTrue(badSource.flags().contains(FloraHydroSolutionModule.FLAG_SOURCE_EC_HIGH));
        assertNull(badSource.drainReplaceL());

        // Unknown source EC -> skip dilution, never assume 0.
        var nullSource = FloraHydroSolutionModule.compute(new HydroInput(
                2.6, true, 0.02, 22.0, 5.8, 6.5, 100.0, null,
                1.6, 2.0, 5.5, 6.2, 26.0, 5.0, 5.0, 3, 14));
        assertTrue(nullSource.flags().contains(FloraHydroSolutionModule.FLAG_EC_HIGH));
        assertNull(nullSource.drainReplaceL());
    }

    @Test
    void phTempDoFlushAndUncompensatedEc25() {
        // EC_raw = 2.1 at 30°C with alpha=0.02 => 2.1 / (1 + 0.02 * 5) = 1.909 mS/cm
        var out = FloraHydroSolutionModule.compute(new HydroInput(
                2.1, false, 0.02, 30.0, 6.8, 4.2, 100.0, 0.2,
                1.6, 2.0, 5.5, 6.2, 26.0, 5.0, 5.0, 15, 14));
        assertEquals(1.909, out.ec25MsCm().doubleValue(), 0.002);
        assertEquals("ph_down", out.phDirection());
        assertTrue(out.flags().contains(FloraHydroSolutionModule.FLAG_PH_OUT));
        assertTrue(out.flags().contains(FloraHydroSolutionModule.FLAG_TEMP_WARM));
        assertTrue(out.flags().contains(FloraHydroSolutionModule.FLAG_DO_LOW));
        assertTrue(out.flags().contains(FloraHydroSolutionModule.FLAG_FLUSH_DUE));
    }
}
