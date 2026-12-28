package com.bumi.agropastura.engine;

import static org.junit.jupiter.api.Assertions.*;

import com.bumi.agropastura.engine.modules.aqua.AquaWaterQualityModule;
import com.bumi.agropastura.engine.modules.aqua.AquaWaterQualityModule.WaterLimits;
import com.bumi.agropastura.engine.modules.aqua.AquaWaterQualityModule.WqInput;
import com.bumi.agropastura.engine.modules.aqua.AquaWaterQualityModule.WqOutput;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Golden tests for aqua.water_quality@1 (Emerson 1975 unionized NH3-N on nitrogen basis). */
class AquaWaterQualityGoldenTest {

    @Test
    void emerson_28C_pH8_tan2_matchesReferenceAndTraceUnits() {
        // pKa = 0.09018 + 2729.92 / (28 + 273.15) = 9.15517...
        // f   = 1 / (10^(9.15517 - 8.0) + 1) = 0.06535...
        // NH3-N = 2.0 * 0.06535... = 0.1307 mg/L NH3-N
        var em = AquaWaterQualityModule.emerson(
                new BigDecimal("2.0"), new BigDecimal("28.0"), new BigDecimal("8.0"));
        assertNotNull(em);
        assertEquals(9.1552, em.pKa().doubleValue(), 0.001);
        assertEquals(0.06535, em.fraction().doubleValue(), 0.0005);
        assertEquals(0.1307, em.nh3NMgL().doubleValue(), 0.001);

        WqInput in = new WqInput(
                new BigDecimal("28.0"), new BigDecimal("3.5"), new BigDecimal("8.0"), new BigDecimal("15.0"),
                null, new BigDecimal("2.0"), new BigDecimal("28.0"), new BigDecimal("8.0"),
                new BigDecimal("120"), new BigDecimal("100"), 0.90,
                new WaterLimits(new BigDecimal("24"), new BigDecimal("32"), new BigDecimal("4.0"),
                        new BigDecimal("7.0"), new BigDecimal("8.5"),
                        new BigDecimal("10"), new BigDecimal("30"),
                        new BigDecimal("0.05"), "kg_per_m3", new BigDecimal("1.0")),
                true);

        AquaWaterQualityModule mod = new AquaWaterQualityModule(in);
        CalculationEngine engine = new CalculationEngine();
        CalculationContext ctx = engine.run(mod, mod.newContext());
        var res = mod.resultOf(ctx);

        assertEquals("accepted", res.acceptance());
        assertEquals("mg/L TAN", res.outputs().get("tanUnit"));
        assertEquals("mg/L NH3-N", res.outputs().get("nh3Unit"));
        assertEquals("emerson_tan", res.outputs().get("nh3Source"));

        WqOutput out = AquaWaterQualityModule.evaluate(in);
        assertTrue(out.flags().contains(AquaWaterQualityModule.FLAG_TOXIC_AMMONIA));
        assertTrue(out.flags().contains(AquaWaterQualityModule.FLAG_AERATOR_REQUIRED));
        assertTrue(out.flags().contains(AquaWaterQualityModule.FLAG_OVERCROWDING));

        // Trace v2 carries explicit N-basis units.
        var step0 = ctx.traceV2().get(0);
        assertEquals("emerson_nh3_n", step0.step());
        assertEquals("mg/L NH3-N", step0.unit());
        assertEquals("mg/L TAN", step0.inputs().get("TAN").unit());
        assertTrue(Double.isFinite(step0.outputValue()));
    }

    @Test
    void tanWithoutSimultaneousTempOrPh_isIncompleteAndNeverAssumesDefaults() {
        WqInput in = new WqInput(
                null, new BigDecimal("5.0"), null, null,
                null, new BigDecimal("1.5"), null, new BigDecimal("8.0"),
                null, null, 0.90,
                new WaterLimits(null, null, new BigDecimal("4.0"), null, null, null, null,
                        new BigDecimal("0.05"), null, null),
                true);
        AquaWaterQualityModule mod = new AquaWaterQualityModule(in);
        CalculationContext ctx = new CalculationEngine().run(mod, mod.newContext());
        var res = mod.resultOf(ctx);
        assertEquals("incomplete", res.acceptance());
        assertNull(res.outputs().get("computedNh3NMgL"));
        assertTrue(ctx.traceV2().get(0).note().startsWith("skipped:"));
    }

    @Test
    void valuesEqualToLimits_areOk() {
        WqInput in = new WqInput(
                new BigDecimal("25"), new BigDecimal("4.0"), new BigDecimal("7.0"), new BigDecimal("10"),
                new BigDecimal("0.05"), null, null, null,
                null, null, 0.90,
                new WaterLimits(new BigDecimal("25"), new BigDecimal("30"), new BigDecimal("4.0"),
                        new BigDecimal("7.0"), new BigDecimal("8.5"),
                        new BigDecimal("10"), new BigDecimal("30"),
                        new BigDecimal("0.05"), null, null),
                true);
        WqOutput out = AquaWaterQualityModule.evaluate(in);
        assertFalse(out.incomplete());
        assertTrue(out.flags().isEmpty());
    }
}
