package com.bumi.agropastura.engine;

import com.bumi.agropastura.engine.modules.harvest.BlockModule;
import com.bumi.agropastura.engine.modules.harvest.BlockModule.Input;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

/** Hand-calculated golden cases for harvest.block@1, all as of 10 January with uncollected_days 2. */
class HarvestBlockGoldenTest {

    static final Map<String, Object> CONFIG = Map.of("uncollected_days", 2);
    static final String NOT_COLLECTED = "HARVEST_NOT_COLLECTED";
    static final String OVERLOADED = "HARVEST_OVERLOADED";

    record Run(TelemetryResult result, CalculationContext ctx) {
        double out(String k) {
            assertNotNull(result.outputs().get(k), k);
            return ((Number) result.outputs().get(k)).doubleValue();
        }

        Object oldest() {
            assertTrue(result.outputs().containsKey("oldestWaitingDate"));
            return result.outputs().get("oldestWaitingDate");
        }

        List<String> codes() {
            return ctx.alerts().stream().map(AlertDraft::code).toList();
        }
    }

    static LocalDate jan(int day) {
        return LocalDate.of(2026, 1, day);
    }

    /** Pairs of (day of January, bunches). */
    static SortedMap<LocalDate, Double> days(int... pairs) {
        SortedMap<LocalDate, Double> m = new TreeMap<>();
        for (int i = 0; i < pairs.length; i += 2) m.put(jan(pairs[i]), (double) pairs[i + 1]);
        return m;
    }

    static Input input(SortedMap<LocalDate, Double> harvested, SortedMap<LocalDate, Double> loaded) {
        return new Input(jan(10), harvested, loaded, days(), Set.of(), CONFIG);
    }

    static Run run(Input in) {
        BlockModule m = new BlockModule(in);
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        TelemetryResult r = m.resultOf(ctx);
        TelemetryModulesGoldenTest.assertAllFinite(r, ctx);
        assertEquals("accepted", r.acceptance());
        assertEquals(Set.of(NOT_COLLECTED, OVERLOADED), r.evaluatedCodes());
        return new Run(r, ctx);
    }

    @Test
    void oldestFruitGoesFirst() {
        Run r = run(input(days(7, 100, 9, 50), days(9, 120)));
        assertEquals(150, r.out("harvested"), 0);
        assertEquals(120, r.out("loaded"), 0);
        assertEquals(0, r.out("writtenOff"), 0);
        assertEquals(30, r.out("waiting"), 0);
        assertEquals(0, r.out("overdueBunches"), 0);
        assertEquals("2026-01-09", r.oldest());
        assertEquals(Map.of(), r.result().outputs().get("surplus"));
        assertEquals(List.of(), r.codes());
    }

    @Test
    void twoDaysOldIsNotOverdue() {
        Run recent = run(input(days(8, 10), days()));
        assertEquals(List.of(), recent.codes());
        assertEquals(0, recent.out("overdueBunches"), 0);

        Input in = input(days(7, 10), days());
        Run old = run(in);
        assertEquals(List.of(NOT_COLLECTED), old.codes());
        assertEquals("WARNING", old.ctx().alerts().get(0).severity());
        assertEquals(10, old.out("overdueBunches"), 0);
        assertEquals(List.of(), old.ctx().alerts().get(0).details().get("signature"));
        assertEquals(Set.of(), BlockModule.signature(NOT_COLLECTED, in));
    }

    @Test
    void surplusIsNotCarriedForward() {
        Input in = input(days(5, 30, 6, 20), days(5, 40));
        Run r = run(in);
        assertEquals(Map.of("2026-01-05", 10.0), r.result().outputs().get("surplus"));
        assertEquals(20, r.out("waiting"), 0);
        assertTrue(r.codes().contains(OVERLOADED));
        AlertDraft a = r.ctx().alerts().stream().filter(x -> x.code().equals(OVERLOADED)).findFirst().orElseThrow();
        assertEquals("WARNING", a.severity());
        assertEquals(List.of("2026-01-05=10"), a.details().get("signature"));
        assertEquals(Set.of("2026-01-05=10"), BlockModule.signature(OVERLOADED, in));
    }

    @Test
    void todaysSurplusWaits() {
        Input in = input(days(), days(10, 5));
        Run r = run(in);
        assertEquals(List.of(), r.codes());
        assertEquals(Map.of(), r.result().outputs().get("surplus"));
        assertNull(r.oldest());
        assertEquals(Set.of(), BlockModule.signature(OVERLOADED, in));
    }

    @Test
    void loadCannotTakeLaterFruit() {
        Run r = run(input(days(6, 10), days(5, 10)));
        assertEquals(Map.of("2026-01-05", 10.0), r.result().outputs().get("surplus"));
        assertEquals(10, r.out("waiting"), 0);
    }

    @Test
    void otherUnits_skipOverload() {
        Input in = new Input(jan(10), days(), days(5, 10), days(), Set.of(jan(5)), CONFIG);
        Run r = run(in);
        assertEquals(List.of(), r.codes());
        assertEquals(List.of("2026-01-05"), r.result().outputs().get("notComparedDays"));
        assertEquals(Set.of(), BlockModule.signature(OVERLOADED, in));
    }

    @Test
    void writeOffRemovesOldest() {
        Run r = run(new Input(jan(10), days(5, 30), days(), days(9, 30), Set.of(), CONFIG));
        assertEquals(30, r.out("writtenOff"), 0);
        assertEquals(0, r.out("waiting"), 0);
        assertNull(r.oldest());
        assertEquals(List.of(), r.codes());
    }

    @Test
    void writeOffIsNeverSurplus() {
        Run r = run(new Input(jan(10), days(5, 10), days(), days(9, 30), Set.of(), CONFIG));
        assertEquals(Map.of(), r.result().outputs().get("surplus"));
        assertEquals(0, r.out("waiting"), 0);
        assertEquals(List.of(), r.codes());
    }

    @Test
    void daysAfterAsOfAreIgnored() {
        Run r = run(input(days(10, 5, 11, 40), days(11, 90)));
        assertEquals(5, r.out("harvested"), 0);
        assertEquals(0, r.out("loaded"), 0);
        assertEquals(5, r.out("waiting"), 0);
    }

    /** Bunches on consecutive days from 5 January. */
    static SortedMap<LocalDate, Double> fromFifth(double... bunches) {
        SortedMap<LocalDate, Double> m = new TreeMap<>();
        for (int i = 0; i < bunches.length; i++) m.put(jan(5 + i), bunches[i]);
        return m;
    }

    @Test
    void decimalResidue_leavesNothingWaiting() {
        Run r = run(input(fromFifth(1.1, 2.2, 0.7), days(7, 4)));
        assertEquals(List.of(), r.codes());
        assertEquals(0, r.out("waiting"), 0);
        assertEquals(0, r.out("overdueBunches"), 0);
        assertNull(r.oldest());
    }

    @Test
    void decimalResidue_isNoSurplus() {
        Input in = input(fromFifth(0.7, 0.2, 0.1), days(7, 1));
        Run r = run(in);
        assertEquals(List.of(), r.codes());
        assertEquals(0, r.out("waiting"), 0);
        assertEquals(Map.of(), r.result().outputs().get("surplus"));
        assertEquals(Set.of(), BlockModule.signature(OVERLOADED, in));
    }

    @Test
    void messages_writeWholeNumbersPlain() {
        Run r = run(input(days(5, 30, 6, 20), days(5, 40)));
        assertEquals(List.of("20 bunches not collected more than 2 days after harvest.",
                "10 more bunches loaded than harvested."),
                r.ctx().alerts().stream().map(AlertDraft::message).toList());
    }

    @Test
    void badNumber_isRefused() {
        for (double bad : new double[] {Double.NaN, Double.POSITIVE_INFINITY, -1}) {
            SortedMap<LocalDate, Double> m = days();
            m.put(jan(5), bad);
            IllegalStateException e = assertThrows(IllegalStateException.class, () -> run(input(days(), m)), "" + bad);
            assertTrue(e.getMessage().contains("2026-01-05"), e.getMessage());
        }
    }
}
