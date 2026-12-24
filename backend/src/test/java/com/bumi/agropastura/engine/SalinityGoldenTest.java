package com.bumi.agropastura.engine;

import com.bumi.agropastura.engine.modules.flora.SalinityModule;
import com.bumi.agropastura.engine.modules.flora.SalinityModule.SalinityInput;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Hand-calculated golden cases for flora.salinity@1. Corn threshold EC_e = 1.7 dS/m. */
class SalinityGoldenTest {

    record Run(TelemetryResult result, CalculationContext ctx) {
        double out(String k) {
            assertNotNull(result.outputs().get(k), k);
            return ((Number) result.outputs().get(k)).doubleValue();
        }

        List<String> codes() {
            return ctx.alerts().stream().map(AlertDraft::code).toList();
        }
    }

    static Run run(Double ecW, Double ecE, Double threshold) {
        SalinityModule m = new SalinityModule(new SalinityInput(ecW, "L-A", ecE, ecE == null ? null : "measured", threshold));
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        TelemetryResult r = m.resultOf(ctx);
        TelemetryModulesGoldenTest.assertAllFinite(r, ctx);
        return new Run(r, ctx);
    }

    @Test
    void leachingRequirement_andSaltySoil() {
        // LR = 1.2 / (5*1.7 - 1.2) = 1.2 / 7.3 = 0.16438 ; soil 2.5 - 1.7 = 0.8 above the threshold
        Run r = run(1.2, 2.5, 1.7);
        assertEquals("accepted", r.result().acceptance());
        assertEquals(0.164, r.out("leachingRequirement"), 1e-9);
        assertEquals(0.8, r.out("soilEcExcessDsM"), 1e-9);
        assertEquals(List.of("SALINITY_LEACHING_REQUIRED"), r.codes());
        assertEquals(Set.of("SALINITY_LEACHING_REQUIRED"), r.result().evaluatedCodes());
    }

    @Test
    void soilAtTheThreshold_needsNoLeaching() {
        Run r = run(1.2, 1.7, 1.7);
        assertEquals(List.of(), r.codes());
        assertEquals(0.0, r.out("soilEcExcessDsM"), 1e-9);
        assertEquals(Set.of("SALINITY_LEACHING_REQUIRED"), r.result().evaluatedCodes());
    }

    @Test
    void noSoilTest_skipsTheCheck_andDecidesNothing() {
        Run r = run(1.2, null, 1.7);
        assertEquals("accepted", r.result().acceptance());
        assertEquals(0.164, r.out("leachingRequirement"), 1e-9);
        assertFalse(r.result().outputs().containsKey("soilEcExcessDsM"));
        assertEquals(Set.of(), r.result().evaluatedCodes());
        assertTrue(r.ctx().traceV2().stream().anyMatch(t -> t.step().equals("soil_salinity") && t.outputValue() == null
                && t.note().startsWith("skipped:")));
    }

    @Test
    void noWaterTest_stillJudgesTheSoil() {
        Run r = run(null, 2.5, 1.7);
        assertEquals("accepted", r.result().acceptance());
        assertFalse(r.result().outputs().containsKey("leachingRequirement"), "unknown, never 0");
        assertEquals(List.of("SALINITY_LEACHING_REQUIRED"), r.codes());
        assertFalse(r.ctx().alerts().get(0).details().containsKey("leachingRequirement"));
    }

    @Test
    void waterTooSaline_hasNoLeachingRequirement() {
        // LR >= 1 when EC_w >= 5*1.7/2 = 4.25 ; at 8.5 the denominator is 0
        for (double ecW : new double[] {4.25, 8.5, 20}) {
            Run r = run(ecW, 2.5, 1.7);
            assertFalse(r.result().outputs().containsKey("leachingRequirement"), "EC_w " + ecW);
            assertEquals(true, r.result().flags().get("leachingNotPossible"));
        }
        // 4.24 / (8.5 - 4.24) = 0.9953
        assertEquals(0.995, run(4.24, 2.5, 1.7).out("leachingRequirement"), 1e-9);
    }

    @Test
    void missingRequired_isIncomplete() {
        Run r = run(1.2, 2.5, null);
        assertEquals("incomplete", r.result().acceptance());
        assertEquals(List.of("ec_e_threshold"), r.result().completeness().get("missing"));
        assertEquals(List.of(), r.codes());
        assertEquals(Set.of(), r.result().evaluatedCodes());
        assertEquals("incomplete", run(null, null, 1.7).result().acceptance());
    }
}
