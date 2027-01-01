package com.bumi.agropastura.engine.fauna;

import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.CalculationEngine;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.DayInput;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.Heat;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.Item;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.RationInput;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationV2Module.Fed;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationV2Module.NutrientInput;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationV2Module.Tolerances;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationV3Module;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationV3Module.Stage;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FaunaRationV3ModuleTest {

    /** The @2 input of {@link FaunaRationV2ModuleTest} with a stage factor on every day. */
    private static TelemetryResult run(long heads, Stage stage) {
        List<DayInput> window = FaunaRationGoldenTest.days(Heat.NORMAL, null, null, null, null, 20.0).stream()
                .map(d -> new DayInput(d.date(), d.headCount(), d.kgPerHead(), d.heat(), d.actualKg(), d.note(),
                        stage.factor()))
                .toList();
        RationInput ration = new RationInput("cattle", heads, true, window, List.of(new Item("i1", "FEED", 2.0)),
                null, "not a current-day run", null, FaunaRationGoldenTest.config());
        FaunaRationV3Module m = new FaunaRationV3Module(ration,
                new NutrientInput(Map.of("i1", FaunaRationV2ModuleTest.SPEC), List.of(new Fed("i1", "FEED", 20)), false,
                        new Tolerances(10, 10, 10)), stage);
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        return m.resultOf(ctx);
    }

    @Test
    void factorIsTheHeadWeightedAverage() {
        assertEquals(1.19, FaunaRationV3Module.herdStageFactor(10, 2, 3, 1.2, 1.5), 1e-9);
    }

    @Test
    void unsetFactorsAndEmptyHerdsChangeNothing() {
        assertEquals(1.0, FaunaRationV3Module.herdStageFactor(10, 2, 3, null, null));
        assertEquals(1.0, FaunaRationV3Module.herdStageFactor(0, 2, 3, 1.2, 1.5));
    }

    @Test
    void bothFactorsNullGiveTheSameResultAsVersion2() {
        TelemetryResult v3 = run(10, new Stage(10, 2, 3, null, null));
        TelemetryResult v2 = FaunaRationV2ModuleTest.fed(20, FaunaRationV2ModuleTest.SPEC);
        for (String key : List.of("expectedFeedKg", "targetDmiKg", "targetCpKg", "targetMeMj", "activeCodes")) {
            assertEquals(v2.outputs().get(key), v3.outputs().get(key), key);
        }
    }

    @Test
    void theFactorRaisesThePlannedAmountAndIsReported() {
        TelemetryResult r = run(10, new Stage(10, 2, 3, 1.2, 1.5));
        assertEquals(11.9, r.outputs().get("targetDmiKg"));
        assertEquals("v3", r.outputs().get("rationModel"));
        assertEquals(1.19, r.outputs().get("stageFactor"));
        assertEquals(2, r.outputs().get("latePregnantHeads"));
        assertEquals(3, r.outputs().get("lactatingHeads"));
    }
}
