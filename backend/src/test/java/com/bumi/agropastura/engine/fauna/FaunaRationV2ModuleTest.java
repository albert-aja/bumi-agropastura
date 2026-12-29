package com.bumi.agropastura.engine.fauna;

import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.CalculationEngine;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.Heat;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.Item;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.RationInput;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationV2Module;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationV2Module.Fed;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationV2Module.NutrientInput;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationV2Module.NutrientSpec;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationV2Module.Tolerances;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 10 head on 2 kg each of a 50 % DM, 12 % CP, 10 MJ feed: the plan supplies 10 kg DM, 1.2 kg CP and 100 MJ. */
class FaunaRationV2ModuleTest {

    static final NutrientSpec SPEC = new NutrientSpec(50.0, 12.0, 10.0, null);

    static TelemetryResult run(long heads, boolean closed, Heat heat, Double actualKg, Map<String, NutrientSpec> specs,
                               List<Fed> fed, boolean unlinked) {
        RationInput ration = new RationInput("cattle", heads, closed,
                FaunaRationGoldenTest.days(heat, null, null, null, null, actualKg),
                List.of(new Item("i1", "FEED", 2.0)), null, "not a current-day run", null,
                FaunaRationGoldenTest.config());
        FaunaRationV2Module m = new FaunaRationV2Module(ration,
                new NutrientInput(specs, fed, unlinked, new Tolerances(10, 10, 10)));
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        return m.resultOf(ctx);
    }

    static TelemetryResult fed(double kg, NutrientSpec spec) {
        return run(10, true, Heat.NORMAL, kg, Map.of("i1", spec), List.of(new Fed("i1", "FEED", kg)), false);
    }

    @SuppressWarnings("unchecked")
    static List<String> alerts(TelemetryResult r) {
        return (List<String>) r.outputs().get("activeCodes");
    }

    @Test
    void wetKgBecomesDryMatterProteinAndEnergy() {
        TelemetryResult r = fed(20, SPEC);
        assertTrue(r.accepted());
        assertEquals("v2", r.outputs().get("rationModel"));
        assertEquals(10.0, r.outputs().get("dmiKg"));
        assertEquals(10.0, r.outputs().get("targetDmiKg"));
        assertEquals(1.2, r.outputs().get("cpKg"));
        assertEquals(12.0, r.outputs().get("cpPctDm"));
        assertEquals("ME", r.outputs().get("energyBasis"));
        assertEquals(100.0, r.outputs().get("meMj"));
        assertEquals(List.of(), alerts(r));
        assertTrue(r.evaluatedCodes().containsAll(List.of("DMI_DEFICIT", "PROTEIN_DEFICIT", "ENERGY_DEFICIT")));
    }

    @Test
    void shortFeedingRaisesTheThreeDeficits() {
        TelemetryResult r = fed(16, SPEC);
        assertTrue(alerts(r).containsAll(List.of("DMI_DEFICIT", "PROTEIN_DEFICIT", "ENERGY_DEFICIT")), alerts(r) + "");
    }

    @Test
    void heatLowersTheTarget() {
        TelemetryResult r = run(10, true, Heat.CRITICAL, 15.0, Map.of("i1", SPEC), List.of(new Fed("i1", "FEED", 15)),
                false);
        assertEquals(7.5, r.outputs().get("targetDmiKg"));
        assertEquals(List.of(), alerts(r));
    }

    @Test
    void missingDryMatterIsIncompleteNeverZero() {
        for (Map<String, NutrientSpec> specs : List.of(Map.<String, NutrientSpec>of(),
                Map.of("i1", new NutrientSpec(null, 12.0, 10.0, null)))) {
            TelemetryResult r = run(10, true, Heat.NORMAL, 20.0, specs, List.of(new Fed("i1", "FEED", 20)), false);
            assertFalse(r.accepted());
            assertNull(r.outputs().get("dmiKg"));
            assertTrue(r.completeness().get("missing").toString().contains("dry_matter_pct"));
            assertEquals(java.util.Set.of(), r.evaluatedCodes());
        }
    }

    @Test
    void unlinkedFeedingIsIncomplete() {
        assertFalse(run(10, true, Heat.NORMAL, 20.0, Map.of("i1", SPEC), List.of(), true).accepted());
    }

    @Test
    void aMissingNutrientIsNotJudged() {
        TelemetryResult r = fed(16, new NutrientSpec(50.0, null, null, 60.0));
        assertTrue(r.accepted());
        assertNull(r.outputs().get("cpKg"));
        assertFalse(r.evaluatedCodes().contains("PROTEIN_DEFICIT"));
        assertEquals("TDN", r.outputs().get("energyBasis"));
        assertEquals(4.8, r.outputs().get("tdnKg"));
    }

    @Test
    void anOpenDayOrNoLoggedFeedingDecidesNoDeficit() {
        TelemetryResult open = run(10, false, Heat.NORMAL, 1.0, Map.of("i1", SPEC), List.of(new Fed("i1", "FEED", 1)),
                false);
        assertFalse(open.evaluatedCodes().contains("DMI_DEFICIT"));
        TelemetryResult none = run(10, true, Heat.NORMAL, null, Map.of("i1", SPEC), List.of(), false);
        assertNull(none.outputs().get("dmiKg"));
        assertFalse(none.evaluatedCodes().contains("DMI_DEFICIT"));
    }

    @Test
    void emptyHerdIsFiniteAndClearsTheDeficits() {
        TelemetryResult r = run(0, true, Heat.NORMAL, null, Map.of(), List.of(), false);
        assertTrue(r.evaluatedCodes().contains("DMI_DEFICIT"));
        assertEquals(List.of(), alerts(r));
    }
}
