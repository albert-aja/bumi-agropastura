package com.bumi.agropastura.engine;

import com.bumi.agropastura.engine.modules.flora.FloraNpkModule;
import com.bumi.agropastura.engine.modules.flora.FloraNpkModule.Anchor;
import com.bumi.agropastura.engine.modules.flora.FloraNpkModule.NpkInput;
import com.bumi.agropastura.engine.modules.flora.FloraNpkModule.OrganicCredit;
import com.bumi.agropastura.engine.modules.flora.FloraNpkModule.Pools;
import com.bumi.agropastura.engine.modules.flora.FloraNpkModule.PurchasedInput;
import com.bumi.agropastura.engine.modules.flora.NutrientUnitConverter;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** flora.npk@1 with the seeded placeholder numbers (043_flora_npk_balance.sql) and ledger N loss rates. */
class FloraNpkGoldenTest {

    static final LocalDate D = LocalDate.of(2027, 1, 10);

    static final Map<String, Object> CONFIG = Map.ofEntries(
            Map.entry("organic_n_release_rate", 0.005),
            Map.entry("organic_p_availability", 0.80), Map.entry("organic_k_availability", 0.90),
            Map.entry("k_leach", 0.30), Map.entry("leach_warn_kg_ha", 5.0),
            Map.entry("min_n_kg_ha", 20.0), Map.entry("min_p_kg_ha", 10.0), Map.entry("min_k_kg_ha", 30.0),
            Map.entry("daily_uptake_kg_ha", Map.of(
                    "CORN", Map.of("growing", Map.of("n", 2.5, "p", 0.45, "k", 2.0)),
                    "DEFAULT", Map.of("n", 1.0, "p", 0.15, "k", 1.0))));

    /** A run with a prior day of 100/50/200 kg/ha, growing corn, no inputs and no drainage. */
    static class In {
        Pools prior = new Pools(100.0, 50.0, 200.0, null);
        LocalDate priorDate = D.minusDays(1);
        Anchor n, p, k, org;
        List<OrganicCredit> credits = new ArrayList<>();
        List<PurchasedInput> purchased = new ArrayList<>();
        String crop = "CORN", stage = "growing";
        Double drainage = 0.0, water = 100.0;

        NpkInput build() {
            return new NpkInput(D, prior, priorDate, n, p, k, org, credits, purchased, crop, stage,
                    drainage, water, CONFIG);
        }

        TelemetryResult run() {
            FloraNpkModule m = new FloraNpkModule(build());
            return m.resultOf(new CalculationEngine().run(m, m.newContext()));
        }
    }

    static double num(TelemetryResult r, String key) {
        assertNotNull(r.outputs().get(key), key + " in " + r.outputs());
        return ((Number) r.outputs().get(key)).doubleValue();
    }

    static List<?> codes(TelemetryResult r) {
        return (List<?>) r.flags().get("alertCodes");
    }

    @Test
    void oxideAndMgPerKgConversions() {
        assertEquals(43.64, NutrientUnitConverter.elementalP(100, "oxide"), 1e-9);
        assertEquals(83.01, NutrientUnitConverter.elementalK(100, "oxide"), 1e-9);
        assertEquals(100, NutrientUnitConverter.elementalP(100, "elemental"), 1e-9);
        assertEquals(100, NutrientUnitConverter.elementalP(100, "element"), 1e-9);
        assertEquals(100, NutrientUnitConverter.elementalK(100, "element"), 1e-9);
        // 10 mg/kg over 20 cm at 1.3 g/cm3 = 26 kg/ha
        assertEquals(26.0, NutrientUnitConverter.mgKgToKgHa(10, 20.0, 1.3), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> NutrientUnitConverter.mgKgToKgHa(10, null, 1.3));
        assertThrows(IllegalArgumentException.class, () -> NutrientUnitConverter.mgKgToKgHa(10, 20.0, null));
        assertThrows(IllegalArgumentException.class, () -> NutrientUnitConverter.elementalP(1, "p2o5"));
        assertThrows(IllegalArgumentException.class, () -> NutrientUnitConverter.elementalK(1, null));
    }

    @Test
    void uptakeAndShortfallAreSeparate() {
        In in = new In();
        in.prior = new Pools(1.0, 50.0, 200.0, null);
        TelemetryResult r = in.run();
        assertEquals(TelemetryResult.ACCEPTED, r.acceptance());
        assertEquals(1.0, num(r, "actualUptakeNKgHa"), 1e-9);
        assertEquals(1.5, num(r, "shortfallNKgHa"), 1e-9);
        assertEquals(0.0, num(r, "nCloseKgHa"), 1e-9);
        assertEquals(0.45, num(r, "actualUptakePKgHa"), 1e-9);
        assertEquals(49.55, num(r, "pCloseKgHa"), 1e-9);
        assertTrue(codes(r).contains(FloraNpkModule.DEFICIT));
    }

    @Test
    void circularCreditsUseLedgerNLossRates_solidAndLiquidAndCustom() {
        // Solid default: 30% loss -> 70 kg/ha enters organic N pool, 0.35 released
        In solid = new In();
        solid.credits.add(new OrganicCredit(10, 1, 1, 1.0, "solid", "element", 0.30, 100, 10, 10));
        TelemetryResult rs = solid.run();
        assertEquals(69.65, num(rs, "nOrgCloseKgHa"), 1e-9);
        assertEquals(0.35, num(rs, "nReleasedKgHa"), 1e-9);
        assertEquals(100 + 0.35 - 2.5, num(rs, "nCloseKgHa"), 1e-9);
        assertEquals(50 + 8 - 0.45, num(rs, "pCloseKgHa"), 1e-9);
        assertEquals(200 + 9 - 2.0, num(rs, "kCloseKgHa"), 1e-9);

        // Liquid default: 15% loss -> 85 kg/ha enters organic N pool, 0.425 released
        In liquid = new In();
        liquid.credits.add(new OrganicCredit(10, 0, 0, 1.0, "liquid", "element", 0.15, 100, 0, 0));
        TelemetryResult rl = liquid.run();
        assertEquals(84.575, num(rl, "nOrgCloseKgHa"), 1e-9);
        assertEquals(0.425, num(rl, "nReleasedKgHa"), 1e-9);
        assertEquals(100 + 0.425 - 2.5, num(rl, "nCloseKgHa"), 1e-9);

        // Custom org policy loss: 10%
        In custom = new In();
        custom.credits.add(new OrganicCredit(10, 0, 0, 1.0, "solid", "oxide", 0.10, 100, 0, 0));
        TelemetryResult rc = custom.run();
        assertEquals(89.55, num(rc, "nOrgCloseKgHa"), 1e-9);
        assertEquals(0.45, num(rc, "nReleasedKgHa"), 1e-9);
    }

    @Test
    void nullPkUnit_keepsNitrogenButExcludesPKAndFlagsRows() {
        In in = new In();
        in.credits.add(new OrganicCredit(10, 5, 5, 1.0, "solid", null, 0.30, 10, 0, 0));
        in.purchased.add(new PurchasedInput(20, 8, 12, 1.0, null, 20, 0, 0));
        TelemetryResult r = in.run();
        assertEquals(2, r.flags().get("unconfirmedPkRows"));
        assertEquals(10, num(r, "creditNKgHa"), 1e-9);
        assertEquals(0, num(r, "creditPKgHa"), 1e-9);
        assertEquals(0, num(r, "creditKKgHa"), 1e-9);
        assertEquals(20, num(r, "appliedNKgHa"), 1e-9);
        assertEquals(0, num(r, "appliedPKgHa"), 1e-9);
        assertEquals(0, num(r, "appliedKKgHa"), 1e-9);
        // N still applied (20) and released (7 * 0.005 = 0.035)
        assertEquals(100 + 20 + 0.035 - 2.5, num(r, "nCloseKgHa"), 1e-9);
        assertEquals(50 - 0.45, num(r, "pCloseKgHa"), 1e-9);
        assertEquals(200 - 2.0, num(r, "kCloseKgHa"), 1e-9);
    }

    @Test
    void purchasedInputsAreAddedBeforeUptake() {
        In in = new In();
        in.purchased.add(new PurchasedInput(3, 0.5, 1.0, 1.0, "element", 30, 5, 10));
        TelemetryResult r = in.run();
        assertEquals(127.5, num(r, "nCloseKgHa"), 1e-9);
        assertEquals(54.55, num(r, "pCloseKgHa"), 1e-9);
        assertEquals(208.0, num(r, "kCloseKgHa"), 1e-9);
        assertEquals(30.0, num(r, "appliedNKgHa"), 1e-9);
        assertEquals(5.0, num(r, "appliedPKgHa"), 1e-9);
        assertEquals(10.0, num(r, "appliedKKgHa"), 1e-9);
    }

    @Test
    void unknownOrganicPoolStaysNull() {
        TelemetryResult r = new In().run();
        assertNull(r.outputs().get("nOrgCloseKgHa"));
        assertEquals(0.0, num(r, "nReleasedKgHa"), 1e-9);
    }

    @Test
    void leachingIsBoundedByDrainageShare() {
        In in = new In();
        in.drainage = 25.0;
        in.water = 75.0;
        TelemetryResult r = in.run();
        // 0.30 * 25 / 100 = 7.5 % of 100 kg
        assertEquals(7.5, num(r, "nLeachedKgHa"), 1e-9);
        assertEquals(100 - 7.5 - 2.5, num(r, "nCloseKgHa"), 1e-9);
        assertTrue(codes(r).contains(FloraNpkModule.LEACH_LOSS));
        assertEquals(Set.of(FloraNpkModule.DEFICIT, FloraNpkModule.LEACH_LOSS), r.evaluatedCodes());

        in.drainage = 0.0;
        in.water = 0.0;
        assertEquals(0.0, num(in.run(), "nLeachedKgHa"), 1e-9);
    }

    @Test
    void missingDrainage_skipsLeaching_andNeverClosesADeficit() {
        In in = new In();
        in.drainage = null;
        TelemetryResult r = in.run();
        assertEquals(TelemetryResult.ACCEPTED, r.acceptance());
        assertNull(r.outputs().get("nLeachedKgHa"));
        assertEquals(97.5, num(r, "nCloseKgHa"), 1e-9);
        assertEquals(Set.of(), r.evaluatedCodes());

        in.prior = new Pools(1.0, 50.0, 200.0, null);
        TelemetryResult deficit = in.run();
        assertTrue(codes(deficit).contains(FloraNpkModule.DEFICIT));
        assertEquals(Set.of(FloraNpkModule.DEFICIT), deficit.evaluatedCodes());
    }

    @Test
    void partialSoilTest_reanchorsOnlyWhatItMeasured() {
        In in = new In();
        in.prior = new Pools(100.0, 50.0, 200.0, 40.0);
        in.n = new Anchor(60.0, D, "measured", null);
        in.p = new Anchor(999.0, D.minusDays(30), "measured", null); // older than the prior day: ignored
        TelemetryResult r = in.run();
        assertEquals(60.0, num(r, "nOpenKgHa"), 1e-9);
        assertEquals(50.0, num(r, "pOpenKgHa"), 1e-9);
        assertEquals(200.0, num(r, "kOpenKgHa"), 1e-9);
        assertEquals(40.0, num(r, "nOrgOpenKgHa"), 1e-9);
    }

    @Test
    void missingBaseline_isIncomplete_andEvaluatesNoAlerts() {
        In in = new In();
        in.prior = null;
        in.n = new Anchor(60.0, D, "measured", null);
        TelemetryResult r = in.run();
        assertEquals(TelemetryResult.INCOMPLETE, r.acceptance());
        assertEquals(Set.of(), r.evaluatedCodes());
        assertEquals(List.of("P", "K"), r.flags().get("missingInputs"));
    }

    @Test
    void fallowZoneHasZeroDemand_andOutputsAreFinite() {
        In in = new In();
        in.crop = null;
        in.stage = null;
        in.drainage = 500.0;
        in.water = 0.0;
        TelemetryResult r = in.run();
        assertEquals(0.0, num(r, "demandNKgHa"), 1e-9);
        assertEquals(30.0, num(r, "nLeachedKgHa"), 1e-9);
        r.outputs().values().forEach(v -> {
            if (v instanceof Number x) assertTrue(Double.isFinite(x.doubleValue()), "non-finite " + v);
        });
    }
}
