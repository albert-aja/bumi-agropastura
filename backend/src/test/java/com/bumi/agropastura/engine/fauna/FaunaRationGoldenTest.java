package com.bumi.agropastura.engine.fauna;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.CalculationEngine;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.*;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class FaunaRationGoldenTest {

    static final LocalDate D = LocalDate.of(2027, 1, 30);
    static final String APPETITE = "APPETITE_DROP_ALERT", STOCK = "FEED_INVENTORY_LOW", FCR = "FCR_DEGRADED";
    static final Set<String> ALL = Set.of(APPETITE, STOCK, FCR);

    static RationConfig config() {
        return RationConfig.from(Map.of("appetite_window_days", 5, "appetite_consecutive_days", 3,
                "appetite_drop_ratio", 0.80, "thi_mild_intake_factor", 0.90, "thi_critical_intake_factor", 0.75,
                "feed_runway_warn_days", 7, "feed_runway_critical_days", 3, "fcr_window_days", 30,
                "fcr_min_span_days", 14, "species_max_fcr", Map.of("cattle", 8.5, "pig", 3.5)));
    }

    /** 10 head on 2 kg each = 20 kg expected a day; low is below 16 kg. Oldest first, last value is day D. */
    static List<DayInput> days(Heat heat, Double... actual) {
        List<DayInput> out = new ArrayList<>();
        for (int i = 0; i < actual.length; i++) {
            out.add(new DayInput(D.minusDays(actual.length - 1 - i), 10, 2.0, heat, actual[i], null));
        }
        return out;
    }

    static final class Builder {
        String species = "cattle";
        long heads = 10;
        boolean closed = true;
        List<DayInput> window = days(Heat.NORMAL, null, null, null, null, 20.0);
        List<Item> items = List.of(new Item("i1", "FEED", 2.0));
        List<Stock> stock = null;
        Gain gain = null;

        Run run() {
            FaunaRationModule m = new FaunaRationModule(new RationInput(species, heads, closed, window, items, stock,
                    stock == null ? "not a current-day run" : null, gain, config()));
            CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
            Map<String, AlertDraft> alerts = new HashMap<>();
            for (AlertDraft a : ctx.alerts()) alerts.put(a.code(), a);
            return new Run(m.resultOf(ctx), alerts);
        }
    }

    record Run(TelemetryResult result, Map<String, AlertDraft> alerts) {
        Object out(String k) {
            return result.outputs().get(k);
        }

        boolean evaluated(String code) {
            return result.evaluatedCodes().contains(code);
        }
    }

    @Test
    void expectedIntakeIsHeadCountTimesRationTimesHeatFactor() {
        Builder b = new Builder();
        assertEquals(20.0, b.run().out("expectedFeedKg"));
        b.window = days(Heat.MILD, 20.0);
        assertEquals(18.0, b.run().out("expectedFeedKg"));
        b.window = days(Heat.CRITICAL, 20.0);
        assertEquals(15.0, b.run().out("expectedFeedKg"));
        assertEquals(0.75, b.run().out("heatFactor"));
    }

    @Test
    void threeLowLoggedDaysInTheWindowRaiseAppetiteDropAcrossAGap() {
        Builder b = new Builder();
        b.window = days(Heat.NORMAL, 10.0, null, 10.0, null, 10.0);
        Run r = b.run();
        assertEquals("WARNING", r.alerts().get(APPETITE).severity());
        assertTrue(r.evaluated(APPETITE));
    }

    @Test
    void twoLoggedDaysNeitherRaiseNorClose() {
        Builder b = new Builder();
        b.window = days(Heat.NORMAL, null, null, null, 1.0, 1.0);
        Run r = b.run();
        assertFalse(r.alerts().containsKey(APPETITE));
        assertFalse(r.evaluated(APPETITE));
    }

    @Test
    void unloggedDayStaysNullAndNeverClosesAppetiteDrop() {
        Builder b = new Builder();
        b.window = days(Heat.NORMAL, 10.0, 10.0, 10.0, 10.0, null);
        Run r = b.run();
        assertNull(r.out("actualFeedKg"));
        assertFalse(r.alerts().containsKey(APPETITE));
        assertFalse(r.evaluated(APPETITE));
    }

    @Test
    void aNormalDayClosesAppetiteDropAndOneLowDayAfterItDoesNot() {
        Builder b = new Builder();
        b.window = days(Heat.NORMAL, 10.0, 10.0, 20.0);
        assertTrue(b.run().evaluated(APPETITE));
        b.window = days(Heat.NORMAL, 20.0, 20.0, 10.0);
        Run r = b.run();
        assertFalse(r.alerts().containsKey(APPETITE));
        assertFalse(r.evaluated(APPETITE));
    }

    @Test
    void anUnfinishedDaySkipsAppetiteAndFcr() {
        Builder b = new Builder();
        b.closed = false;
        b.window = days(Heat.NORMAL, 1.0, 1.0, 1.0);
        b.gain = new Gain(D.minusDays(20), D, 100.0, 101.0, 10.0, 900.0, true);
        Run r = b.run();
        assertTrue(r.alerts().isEmpty());
        assertFalse(r.evaluated(APPETITE));
        assertFalse(r.evaluated(FCR));
    }

    @Test
    void runwayIsAvailableOverFarmNeedAndOneAlertCarriesEveryLowItem() {
        Builder b = new Builder();
        b.stock = List.of(new Stock("i1", "HAY", 100, 20), new Stock("i2", "MASH", 20, 10),
                new Stock("i3", "SALT", 100, 1));
        Run r = b.run();
        AlertDraft a = r.alerts().get(STOCK);
        assertEquals("CRITICAL", a.severity());
        assertEquals("MASH", a.details().get("itemCode"));
        assertEquals(2.0, a.details().get("runwayDays"));
        assertEquals(2, ((List<?>) a.details().get("items")).size());
        assertEquals(2.0, r.out("runwayDays"));
        assertTrue(r.evaluated(STOCK));
    }

    @Test
    void runwayBetweenCriticalAndWarnIsAWarningAndEnoughStockClears() {
        Builder b = new Builder();
        b.stock = List.of(new Stock("i1", "HAY", 100, 20));
        assertEquals("WARNING", b.run().alerts().get(STOCK).severity());
        b.stock = List.of(new Stock("i1", "HAY", 1000, 20));
        Run r = b.run();
        assertTrue(r.alerts().isEmpty());
        assertTrue(r.evaluated(STOCK));
    }

    @Test
    void aRunThatMayNotCheckStockLeavesTheStockAlertAlone() {
        Run r = new Builder().run();
        assertFalse(r.evaluated(STOCK));
        assertNull(r.out("runwayDays"));
    }

    @Test
    void fcrOverTheSpeciesLimitRaisesEvenWithFeedGaps() {
        Builder b = new Builder();
        b.gain = new Gain(D.minusDays(20), D, 100.0, 110.0, 10.0, 900.0, false); // 900 / 100 = 9.0
        Run r = b.run();
        assertEquals(9.0, r.out("fcr"));
        assertEquals("WARNING", r.alerts().get(FCR).severity());
    }

    @Test
    void goodFcrClearsOnlyWhenEveryDayOfTheSpanIsLogged() {
        Builder b = new Builder();
        b.gain = new Gain(D.minusDays(20), D, 100.0, 110.0, 10.0, 500.0, false);
        assertFalse(b.run().evaluated(FCR));
        b.gain = new Gain(D.minusDays(20), D, 100.0, 110.0, 10.0, 500.0, true);
        assertTrue(b.run().evaluated(FCR));
    }

    @Test
    void shortSpanNoGainOrNoFeedLeavesFcrMissing() {
        Gain[] bad = {
                null,
                new Gain(D.minusDays(13), D, 100.0, 110.0, 10.0, 500.0, true),
                new Gain(D.minusDays(20), D, 110.0, 100.0, 10.0, 500.0, true),
                new Gain(D.minusDays(20), D, 100.0, 110.0, 10.0, null, true),
                new Gain(D.minusDays(20), D, 100.0, 110.0, 0.0, 500.0, true)};
        for (Gain g : bad) {
            Builder b = new Builder();
            b.gain = g;
            Run r = b.run();
            assertNull(r.out("fcr"), String.valueOf(g));
            assertFalse(r.evaluated(FCR), String.valueOf(g));
        }
    }

    @Test
    void anEmptiedHerdExpectsNothingAndClosesEveryAlert() {
        Builder b = new Builder();
        b.heads = 0;
        b.items = List.of();
        b.species = "fish";
        Run r = b.run();
        assertEquals(0L, r.out("headCount"));
        assertEquals(0.0, r.out("expectedFeedKg"));
        assertTrue(r.alerts().isEmpty());
        assertTrue(r.result().accepted());
        assertEquals(ALL, r.result().evaluatedCodes());
    }

    @Test
    void unconfiguredSpeciesOrNoPlanIsIncompleteAndEvaluatesNothing() {
        for (String species : List.of("fish", "other")) {
            Builder b = new Builder();
            b.species = species;
            Run r = b.run();
            assertFalse(r.result().accepted());
            assertEquals("DATA_INCOMPLETE", r.result().flags().get("status"));
            assertTrue(r.result().evaluatedCodes().isEmpty());
        }
        Builder b = new Builder();
        b.items = List.of();
        Run r = b.run();
        assertFalse(r.result().accepted());
        assertTrue(r.result().evaluatedCodes().isEmpty());
        assertNull(r.out("expectedFeedKg"));
    }

    @Test
    void noOutputIsEverNaNOrInfinite() {
        Builder b = new Builder();
        b.stock = List.of(new Stock("i1", "HAY", 5, 0));
        b.gain = new Gain(D.minusDays(20), D, 100.0, 100.0, 10.0, 500.0, true);
        Run r = b.run();
        assertNoNonFinite(r.result().outputs());
        assertNull(r.out("runwayDays"));
    }

    private static void assertNoNonFinite(Object o) {
        if (o instanceof Map<?, ?> m) m.values().forEach(FaunaRationGoldenTest::assertNoNonFinite);
        else if (o instanceof List<?> l) l.forEach(FaunaRationGoldenTest::assertNoNonFinite);
        else if (o instanceof Double d) assertTrue(Double.isFinite(d));
    }
}
