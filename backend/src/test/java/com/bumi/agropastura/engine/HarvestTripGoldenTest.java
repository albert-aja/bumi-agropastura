package com.bumi.agropastura.engine;

import com.bumi.agropastura.engine.modules.harvest.TripModule;
import com.bumi.agropastura.engine.modules.harvest.TripModule.Input;
import com.bumi.agropastura.engine.modules.harvest.TripModule.Line;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Hand-calculated golden cases for harvest.trip@1. */
class HarvestTripGoldenTest {

    static final Map<String, Object> CONFIG =
            Map.of("gap_pct_limit", 3, "critical_pct", 10, "ticket_hours", 24, "independence_days", 2);
    static final String GAP = "HARVEST_WEIGHT_GAP";
    static final String TICKET = "HARVEST_TICKET_MISSING";
    static final String INDEPENDENT = "HARVEST_NOT_INDEPENDENT";

    record Run(TelemetryResult result, CalculationContext ctx) {
        double out(String k) {
            assertNotNull(result.outputs().get(k), k);
            return ((Number) result.outputs().get(k)).doubleValue();
        }

        List<String> codes() {
            return ctx.alerts().stream().map(AlertDraft::code).toList();
        }

        String severity() {
            assertEquals(1, ctx.alerts().size());
            return ctx.alerts().get(0).severity();
        }
    }

    static Line line(int bunches, Double avgKg) {
        return new Line(UUID.randomUUID(), "B-1", bunches, avgKg);
    }

    static Input input(boolean voided, List<Line> lines, Double netKg, double hours, boolean sameRecorder) {
        return new Input(UUID.randomUUID(), voided, lines, netKg, hours, sameRecorder, CONFIG);
    }

    static Run run(Input in) {
        TripModule m = new TripModule(in);
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        TelemetryResult r = m.resultOf(ctx);
        TelemetryModulesGoldenTest.assertAllFinite(r, ctx);
        assertEquals("accepted", r.acceptance());
        return new Run(r, ctx);
    }

    /** One line of 100 x 10 kg = 1000 kg expected. */
    static Run thousand(double netKg) {
        return run(input(false, List.of(line(100, 10.0)), netKg, 5, false));
    }

    @Test
    void gapBeyondLimit_warns() {
        Input in = input(false, List.of(line(410, 15.0)), 5720.0, 5, false);
        Run r = run(in);
        assertEquals("compared", r.result().outputs().get("comparison"));
        assertEquals(410, r.out("bunches"), 0);
        assertEquals(6150, r.out("expectedKg"), 1e-9);
        assertEquals(5720, r.out("netKg"), 1e-9);
        assertEquals(-430, r.out("gapKg"), 1e-9);
        assertEquals(-6.992, r.out("gapPct"), 1e-9);
        assertEquals(List.of(GAP), r.codes());
        assertEquals("WARNING", r.severity());
        Map<String, Object> d = r.ctx().alerts().get(0).details();
        assertEquals(-430.0, d.get("gapKg"));
        assertEquals(List.of("6150.0|5720.0"), d.get("signature"));
        assertEquals(Set.of("6150.0|5720.0"), TripModule.signature(GAP, in));
    }

    @Test
    void smallGap_isQuiet() {
        Run r = run(input(false, List.of(line(380, 15.0)), 5650.0, 5, false));
        assertEquals(-0.877, r.out("gapPct"), 1e-9);
        assertEquals(List.of(), r.codes());
        assertTrue(r.result().evaluatedCodes().contains(GAP));
    }

    @Test
    void limitIsExclusive() {
        assertEquals(List.of(), thousand(970).codes());
        assertEquals("WARNING", thousand(969).severity());
    }

    @Test
    void criticalIsExclusive() {
        assertEquals("WARNING", thousand(900).severity());
        assertEquals("CRITICAL", thousand(899).severity());
    }

    @Test
    void heavierThanExpected_alsoWarns() {
        Run r = thousand(1050);
        assertEquals(List.of(GAP), r.codes());
        assertEquals("WARNING", r.severity());
    }

    @Test
    void sumsBlocksWithOwnWeight() {
        Run r = run(input(false, List.of(line(100, 10.0), line(50, 20.0)), 2000.0, 5, false));
        assertEquals(150, r.out("bunches"), 0);
        assertEquals(2000, r.out("expectedKg"), 1e-9);
        assertEquals(0, r.out("gapPct"), 1e-9);
    }

    @Test
    void missingWeight_givesNoNumber() {
        Input in = input(false, List.of(line(100, null)), 1000.0, 5, false);
        Run r = run(in);
        assertEquals("no_bunch_weight", r.result().outputs().get("comparison"));
        assertEquals(100, r.out("bunches"), 0);
        for (String k : List.of("expectedKg", "netKg", "gapKg", "gapPct"))
            assertFalse(r.result().outputs().containsKey(k), k);
        assertFalse(r.result().evaluatedCodes().contains(GAP));
        assertTrue(r.result().evaluatedCodes().contains(TICKET));
        assertEquals(Set.of(), TripModule.signature(GAP, in));
    }

    @Test
    void noTicket_after24h() {
        Run onTime = run(input(false, List.of(line(100, 10.0)), null, 24.0, false));
        assertEquals("no_ticket", onTime.result().outputs().get("comparison"));
        assertEquals(List.of(), onTime.codes());

        Input in = input(false, List.of(line(100, 10.0)), null, 24.1, false);
        Run late = run(in);
        assertEquals(List.of(TICKET), late.codes());
        assertEquals("WARNING", late.severity());
        assertEquals(List.of("no_ticket"), late.ctx().alerts().get(0).details().get("signature"));
        assertEquals(Set.of("no_ticket"), TripModule.signature(TICKET, in));
        assertFalse(late.result().outputs().containsKey("expectedKg"));
        assertTrue(late.result().evaluatedCodes().contains(GAP));
    }

    @Test
    void sameRecorder_isInfo() {
        Input in = input(false, List.of(line(100, 10.0)), 1000.0, 5, true);
        Run r = run(in);
        assertEquals(List.of(INDEPENDENT), r.codes());
        assertEquals("INFO", r.severity());
        assertEquals(Set.of("same_recorder"), TripModule.signature(INDEPENDENT, in));
    }

    @Test
    void voided_clearsEverything() {
        Input in = input(true, List.of(line(100, 10.0)), 500.0, 48, true);
        Run r = run(in);
        assertEquals("voided", r.result().outputs().get("comparison"));
        assertEquals(List.of(), r.codes());
        assertEquals(Set.of(GAP, TICKET, INDEPENDENT), r.result().evaluatedCodes());
        for (String code : List.of(GAP, TICKET, INDEPENDENT)) assertEquals(Set.of(), TripModule.signature(code, in));
    }

    @Test
    void noTicketAndNoWeight_isNoTicket() {
        Run r = run(input(false, List.of(line(100, null)), null, 5, false));
        assertEquals("no_ticket", r.result().outputs().get("comparison"));
        for (String k : List.of("expectedKg", "netKg", "gapKg", "gapPct"))
            assertFalse(r.result().outputs().containsKey(k), k);
    }

    @Test
    void heavierThanExpected_canBeCritical() {
        assertEquals("CRITICAL", thousand(1101).severity());
    }

    @Test
    void nothingLoaded_isRefused() {
        for (List<Line> lines : List.of(List.<Line>of(), List.of(line(0, 10.0)), List.of(line(100, 0.0)))) {
            for (Double netKg : new Double[] {0.0, 500.0, null}) {
                IllegalStateException e = assertThrows(IllegalStateException.class,
                        () -> run(input(false, lines, netKg, 5, false)), lines + " net " + netKg);
                assertTrue(e.getMessage().contains("expected weight"), e.getMessage());
            }
        }
    }
}
