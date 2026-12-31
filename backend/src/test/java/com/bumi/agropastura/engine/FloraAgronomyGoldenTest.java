package com.bumi.agropastura.engine;

import static org.junit.jupiter.api.Assertions.*;

import com.bumi.agropastura.engine.modules.flora.FloraDiseaseModule;
import com.bumi.agropastura.engine.modules.flora.FloraDiseaseModule.DiseaseInput;
import com.bumi.agropastura.engine.modules.flora.FloraDiseaseModule.DiseaseProfile;
import com.bumi.agropastura.engine.modules.flora.FloraDiseaseModule.WetHourSample;
import com.bumi.agropastura.engine.modules.flora.FloraGddModule;
import com.bumi.agropastura.engine.modules.flora.FloraGddModule.GddInput;
import com.bumi.agropastura.engine.modules.flora.FloraVpdModule;
import com.bumi.agropastura.engine.modules.flora.FloraVpdModule.VpdInput;
import com.bumi.agropastura.engine.modules.flora.FloraYieldModule;
import com.bumi.agropastura.engine.modules.flora.FloraYieldModule.StageTranspiration;
import com.bumi.agropastura.engine.modules.flora.FloraYieldModule.YieldInput;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** Golden tests for Slice 3A (flora.gdd@1, flora.vpd@1, flora.disease@1, flora.yield@1). */
class FloraAgronomyGoldenTest {

    @Test
    void gdd_cappedMax_cumulatesAndSkipsWhenOmitted() {
        // T_max=34 capped at 30, T_min=18, T_base=10 => (30+18)/2 - 10 = 14.0
        var out = FloraGddModule.compute(new GddInput(
                true, 10.0, 30.0, Map.of("seedling", 150.0, "growing", 750.0), 1150.0,
                "seedling", 34.0, 18.0, false, 140.0));
        assertFalse(out.incomplete());
        assertEquals(14.0, out.gddDay().doubleValue(), 0.01);
        assertEquals(154.0, out.gddCum().doubleValue(), 0.01);
        assertEquals(1150.0, out.targetGdd().doubleValue(), 0.01);
        assertEquals(996.0, out.remainingGdd().doubleValue(), 0.01);
        assertTrue(out.flags().contains(FloraGddModule.FLAG_STAGE_DUE));

        // OIL_PALM omits GDD -> skipped, never incomplete.
        var oilPalm = FloraGddModule.compute(new GddInput(
                false, null, null, null, null, "mature", 32.0, 24.0, true, null));
        assertTrue(oilPalm.skipped());
        assertFalse(oilPalm.incomplete());

        // Missing prior GDD on non-start day -> incomplete.
        var missingPrior = FloraGddModule.compute(new GddInput(
                true, 10.0, 30.0, null, null, "growing", 28.0, 18.0, false, null));
        assertTrue(missingPrior.incomplete());
        assertTrue(missingPrior.missing().contains("prior_gdd_cum"));
    }

    @Test
    void vpd_eq17MeasuredVsEq19EstimatedFallback() {
        var measured = FloraVpdModule.compute(new VpdInput(30.0, 20.0, 90.0, 50.0, null, 2.0, 0.35, 88.0));
        assertFalse(measured.incomplete());
        assertEquals("measured", measured.resultQuality());
        assertFalse(measured.flags().contains(FloraVpdModule.FLAG_FALLBACK));
        assertTrue(measured.vpdKpa().doubleValue() > 0.5 && measured.vpdKpa().doubleValue() < 2.0);

        var fallback = FloraVpdModule.compute(new VpdInput(30.0, 20.0, null, null, 70.0, 2.0, 0.35, 88.0));
        assertFalse(fallback.incomplete());
        assertEquals("estimated", fallback.resultQuality());
        assertTrue(fallback.flags().contains(FloraVpdModule.FLAG_FALLBACK));

        var missing = FloraVpdModule.compute(new VpdInput(30.0, null, null, null, 70.0, 2.0, 0.35, 88.0));
        assertTrue(missing.incomplete());
        assertTrue(missing.missing().contains("temp_min_c"));
    }

    @Test
    void disease_triangularWetHourRiskIndex_isNonDiagnosticAndChecksCompleteness() {
        var profile = new DiseaseProfile("BLIGHT", 12.0, 22.0, 30.0, 24, 12.0, 20.0);
        // 24 hours all wet at T_opt=22 => w=1.0 each => risk=24.0
        List<WetHourSample> wet24 = IntStream.range(0, 24).mapToObj(i -> new WetHourSample(22.0, true)).toList();
        var mod = new FloraDiseaseModule(new DiseaseInput(profile, wet24, 0.80));
        var res = mod.resultOf(new CalculationEngine().run(mod, mod.newContext()));
        assertEquals("accepted", res.acceptance());
        assertEquals(true, res.outputs().get("nonDiagnostic"));
        var out = FloraDiseaseModule.compute(new DiseaseInput(profile, wet24, 0.80));
        assertEquals(24.0, out.riskIndex().doubleValue(), 0.001);
        assertTrue(out.flags().contains(FloraDiseaseModule.FLAG_HIGH_RISK));

        // Too few valid hours => incomplete.
        var sparse = IntStream.range(0, 10).mapToObj(i -> new WetHourSample(22.0, true)).toList();
        assertTrue(FloraDiseaseModule.compute(new DiseaseInput(profile, sparse, 0.80)).incomplete());
    }

    @Test
    void yield_strictlyRequiresWaterBalanceV2_noSingleEtFallback() {
        var noV2 = FloraYieldModule.compute(new YieldInput(
                9000.0, 2.0, false, List.of(), 0, 0.5, 25.0, 0.85));
        assertTrue(noV2.incomplete());
        assertTrue(noV2.missing().contains(FloraYieldModule.MISSING_WB_V2));
        assertNull(noV2.forecastYieldKgHa());

        // With v2 transpiration: stage1 (100/100 => 1.0), stage2 (80/100, Ky=1.25 => 0.75), 4 heat days * 0.5% = 2% penalty
        var v2 = FloraYieldModule.compute(new YieldInput(
                9000.0, 2.0, true,
                List.of(new StageTranspiration("seedling", 100, 100, 0.4),
                        new StageTranspiration("growing", 80, 100, 1.25)),
                4, 0.5, 25.0, 0.85));
        assertFalse(v2.incomplete());
        assertEquals(0.735, v2.relativeYieldRatio().doubleValue(), 0.001);
        assertEquals(6615.0, v2.forecastYieldKgHa().doubleValue(), 1.0);
        assertEquals(13230.0, v2.forecastTotalYieldKg().doubleValue(), 2.0);
        assertTrue(v2.flags().contains(FloraYieldModule.FLAG_YIELD_DROP));
    }
}
