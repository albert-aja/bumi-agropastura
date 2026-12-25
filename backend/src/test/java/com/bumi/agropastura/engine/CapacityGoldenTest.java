package com.bumi.agropastura.engine;

import com.bumi.agropastura.engine.modules.hydraulics.CapacityModule;
import com.bumi.agropastura.engine.modules.hydraulics.CapacityModule.*;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Hand-calculated golden cases for hydraulics.capacity@1. */
class CapacityGoldenTest {

    static final UUID Z1 = new UUID(0, 1), Z2 = new UUID(0, 2), Z3 = new UUID(0, 3);
    static final Supply GEN = new Supply("GEN", 10_000.0);
    static final Pump P1 = new Pump("P-1", 600.0, 7500.0, GEN), P2 = new Pump("P-2", 300.0, 4000.0, GEN);

    record Run(TelemetryResult result, CalculationContext ctx) {
        List<String> codes() {
            return ctx.alerts().stream().map(AlertDraft::code).toList();
        }
        AlertDraft alert(String code) {
            return ctx.alerts().stream().filter(a -> a.code().equals(code)).findFirst().orElseThrow();
        }
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows(String key) {
            return (List<Map<String, Object>>) result.outputs().get(key);
        }
    }

    static Run run(boolean powerTracked, Plan... plans) {
        CapacityModule m = new CapacityModule(new CapacityInput(List.of(plans), powerTracked));
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        TelemetryResult r = m.resultOf(ctx);
        TelemetryModulesGoldenTest.assertAllFinite(r, ctx);
        return new Run(r, ctx);
    }

    static Line line(String code, double flow, Pump... pumps) {
        return new Line(code, flow, Set.of(Z1, Z2), List.of(pumps));
    }

    static Plan plan(UUID zone, Line line, double start, double minutes) {
        return new Plan("plan", zone, start, minutes, line);
    }

    @Test
    void onePumpPerLine_overlapExceeds_onlyWhileBothRun() {
        // A 400 at 06:00-08:00, B 250 at 07:00-09:00, pump 600: 400, 650, 250
        Run r = run(false, plan(Z1, line("A", 400, P1), 360, 120), plan(Z3, line("B", 250, P1), 420, 120));
        assertEquals(List.of("PUMP_CAPACITY_EXCEEDED"), r.codes());
        assertEquals(List.of(0.667, 1.083, 0.417), r.rows("flowChecks").stream().map(x -> x.get("ratio")).toList());
        assertEquals("Planned irrigation needs 650 L/min from P-1 at 07:00-08:00; the rated flow is 600 L/min.",
                r.alert("PUMP_CAPACITY_EXCEEDED").message());
    }

    @Test
    void exactlyAtCapacity_andBackToBack_fit() {
        Run r = run(false, plan(Z1, line("A", 400, P1), 360, 60), plan(Z3, line("B", 200, P1), 360, 60),
                plan(Z3, line("C", 600, P1), 420, 60));
        assertEquals(List.of(), r.codes());
        assertTrue(r.result().evaluatedCodes().contains("PUMP_CAPACITY_EXCEEDED"));
    }

    @Test
    void sharedPumps_areCheckedAsAGroup() {
        Pump big = new Pump("P-1", 600.0, null, null), small = new Pump("P-2", 300.0, null, null);
        // B can use P-1 or P-2 (900 together). A 500 on P-1 only, B 350: P-1 alone 500/600, both 850/900 -> fits
        assertEquals(List.of(), run(false, plan(Z1, line("A", 500, big), 0, 60), plan(Z3, line("B", 350, big, small), 0, 60)).codes());
        // B 450: 950/900 although each line alone fits
        Run r = run(false, plan(Z1, line("A", 500, big), 0, 60), plan(Z3, line("B", 450, big, small), 0, 60));
        assertEquals("P-1+P-2", ((Map<?, ?>) ((List<?>) r.alert("PUMP_CAPACITY_EXCEEDED").details().get("exceeded")).get(0)).get("pumps"));
        // A 650 on P-1 only: P-2 cannot help, although 650 < 900
        assertEquals(List.of("PUMP_CAPACITY_EXCEEDED"),
                run(false, plan(Z1, line("A", 650, big), 0, 60), plan(Z3, line("B", 100, big, small), 0, 60)).codes());
    }

    @Test
    void independentPumps_areCheckedOneByOne_howeverMany() {
        List<Plan> plans = new java.util.ArrayList<>();
        for (int i = 0; i < 13; i++) plans.add(plan(Z1, line("L" + i, 100, new Pump("P" + i, 120.0, null, null)), 0, 60));
        Run r = run(false, plans.toArray(Plan[]::new));
        assertEquals(13, r.rows("flowChecks").size());
        assertEquals(List.of(), r.codes());
        assertTrue(r.result().evaluatedCodes().contains("PUMP_CAPACITY_EXCEEDED"));
    }

    @Test
    void zonesOnOneLine_needTheFullFlow_togetherAndAlone() {
        Line a = line("A", 100, P1);
        // zone 1 alone 100, both together 100, zone 2 alone 100
        Run r = run(false, plan(Z1, a, 360, 60), plan(Z2, a, 390, 60));
        assertEquals(List.of(100.0, 100.0, 100.0), r.rows("flowChecks").stream().map(x -> x.get("need")).toList());
    }

    @Test
    void twoOfThreeZones_stillNeedTheFullLineFlow() {
        // shares 0.4/0.3/0.3 on a 100 L/min line, zones 2 and 3 together: 100, not 60 ; the pump gives 80
        Line a = new Line("A", 100, Set.of(Z1, Z2, Z3), List.of(new Pump("P-1", 80.0, null, null)));
        Run r = run(false, plan(Z2, a, 360, 60), plan(Z3, a, 360, 60));
        assertEquals(List.of("PUMP_CAPACITY_EXCEEDED"), r.codes());
        assertEquals(List.of(100.0), r.rows("flowChecks").stream().map(x -> x.get("need")).toList());
    }

    @Test
    void power_countsEveryPumpThatCanFeedARunningLine() {
        // 7500 + 4000 = 11500 > 10000
        Run r = run(true, plan(Z3, line("B", 100, P1, P2), 360, 60));
        assertEquals(List.of("POWER_CAP_EXCEEDED"), r.codes());
        assertEquals("Planned irrigation needs 11500 W from supply GEN at 06:00-07:00; the limit is 10000 W.",
                r.alert("POWER_CAP_EXCEEDED").message());
        assertEquals(List.of(), run(true, plan(Z1, line("A", 100, P1), 360, 60)).codes());
    }

    @Test
    void noStartTime_noLine_noPump_noRating_areUnchecked_neverAssumedToFit() {
        Pump unrated = new Pump("P-3", null, null, null);
        for (Plan p : List.of(new Plan("plan", Z1, null, null, line("A", 100, P1)), new Plan("plan", Z1, 0.0, 60.0, null),
                plan(Z1, line("A", 100), 0, 60), plan(Z1, line("A", 100, unrated), 0, 60))) {
            Run r = run(false, p);
            assertEquals(List.of("CAPACITY_UNCHECKED"), r.codes());
            assertEquals("INFO", r.ctx().alerts().get(0).severity());
            assertEquals(Set.of("CAPACITY_UNCHECKED"), r.result().evaluatedCodes());
        }
        assertEquals("Planned irrigation could not be fully checked: plan: no start time.",
                run(false, new Plan("plan", Z1, null, null, line("A", 100, P1))).ctx().alerts().get(0).message());
    }

    @Test
    void anUnscheduledPlan_doesNotHideAnExcess() {
        Run r = run(false, plan(Z1, line("A", 700, P1), 0, 60), new Plan("plan", Z3, null, null, null));
        assertEquals(List.of("PUMP_CAPACITY_EXCEEDED", "CAPACITY_UNCHECKED"), r.codes());
        assertTrue(r.result().evaluatedCodes().contains("PUMP_CAPACITY_EXCEEDED"));
    }

    @Test
    void unknownPower_alertsOnlyWhenTheFarmTracksPower() {
        Plan p = plan(Z1, line("A", 100, new Pump("P-3", 600.0, null, null)), 0, 60);
        Run quiet = run(false, p);
        assertEquals(List.of(), quiet.codes());
        assertFalse(quiet.result().evaluatedCodes().contains("POWER_CAP_EXCEEDED"));
        assertEquals(List.of("pump P-3: no rated power on a supply"), quiet.result().completeness().get("optionalMissing"));
        assertEquals(List.of("CAPACITY_UNCHECKED"), run(true, p).codes());
        assertEquals(List.of("CAPACITY_UNCHECKED"), run(true, plan(Z1, line("A", 100,
                new Pump("P-3", 600.0, 5000.0, new Supply("S", null))), 0, 60)).codes());
    }

    @Test
    void midnight_isCut_andNoPlanIsAccepted() {
        // 23:00 the day before, 120 min: only 00:00-01:00 counts here
        Run r = run(false, plan(Z1, line("A", 700, P1), -60, 120));
        assertEquals("00:00-01:00", r.rows("flowChecks").get(0).get("window"));
        assertEquals("23:00-24:00", run(false, plan(Z1, line("A", 700, P1), 1380, 120)).rows("flowChecks").get(0).get("window"));
        Run none = run(true);
        assertEquals("accepted", none.result().acceptance());
        assertEquals(Set.of("PUMP_CAPACITY_EXCEEDED", "POWER_CAP_EXCEEDED", "CAPACITY_UNCHECKED"), none.result().evaluatedCodes());
    }
}
