package com.bumi.agropastura.engine;

import com.bumi.agropastura.engine.modules.hydraulics.LineModule;
import com.bumi.agropastura.engine.modules.hydraulics.LineModule.LineConfig;
import com.bumi.agropastura.engine.modules.hydraulics.LineModule.LineInput;
import com.bumi.agropastura.engine.modules.hydraulics.LineModule.Window;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Hand-calculated golden cases for hydraulics.line@1. Line flow 100 L/min, nominal pressure 250 kPa. */
class LineGoldenTest {

    static final LineConfig CFG = new LineConfig(0.8, 1.2, 0.8, 1.2, 10, 0.05, 0.8, 0.05);
    static final Set<String> ALL = Set.of("CLOGGED_LINE", "PIPE_BURST_LEAK", "SUSPECT_CLOG_OR_LEAK");

    record Run(TelemetryResult result, CalculationContext ctx) {
        List<String> codes() {
            return ctx.alerts().stream().map(AlertDraft::code).toList();
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> window(int i) {
            return ((List<Map<String, Object>>) result.outputs().get("windows")).get(i);
        }
    }

    static Run run(Double nominal, Window... windows) {
        LineModule m = new LineModule(new LineInput(100, nominal, List.of(windows), false, CFG));
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        TelemetryResult r = m.resultOf(ctx);
        TelemetryModulesGoldenTest.assertAllFinite(r, ctx);
        return new Run(r, ctx);
    }

    /** 60 minutes with one zone running. */
    static Window hour(double flow, Double pressure) {
        return new Window("06:00-07:00", 60, 60, flow, 60, pressure, null);
    }

    static Window broken() {
        return new Window("17:00-17:45", 45, 45, null, 45, null, "flow data covers less than 80%");
    }

    @Test
    void normalFlow_raisesNothing_andDecidesEveryCode() {
        // 98 * 60 / (100 * 60) = 0.98 ; 245 / 250 = 0.98
        Run r = run(250.0, hour(98, 245.0));
        assertEquals(List.of(), r.codes());
        assertEquals(0.98, (double) r.window(0).get("qRatio"), 1e-9);
        assertEquals(0.98, (double) r.window(0).get("pRatio"), 1e-9);
        assertEquals(ALL, r.result().evaluatedCodes());
    }

    @Test
    void lowFlowHighPressure_isAClog() {
        // 60*60/6000 = 0.6 ; 350/250 = 1.4
        Run r = run(250.0, hour(60, 350.0));
        assertEquals(List.of("CLOGGED_LINE"), r.codes());
        assertEquals("WARNING", r.ctx().alerts().get(0).severity());
        assertEquals("Flow is 60% of expected and pressure is 140% of nominal: suspect a clogged line.",
                r.ctx().alerts().get(0).message());
    }

    @Test
    void highFlowLowPressure_isABurst_andCritical() {
        Run r = run(250.0, hour(150, 125.0));
        assertEquals(List.of("PIPE_BURST_LEAK"), r.codes());
        assertEquals("CRITICAL", r.ctx().alerts().get(0).severity());
    }

    @Test
    void flowOutsideTheBand_withoutAMatchingPressure_isASuspicion_neverSilence() {
        assertEquals(List.of("SUSPECT_CLOG_OR_LEAK"), run(250.0, hour(60, 250.0)).codes());
        assertEquals(List.of("SUSPECT_CLOG_OR_LEAK"), run(250.0, hour(150, 250.0)).codes());
        assertEquals(List.of("SUSPECT_CLOG_OR_LEAK"), run(250.0, hour(60, null)).codes());
        assertEquals(List.of("SUSPECT_CLOG_OR_LEAK"), run(null, hour(150, 100.0)).codes());
        assertEquals(List.of("SUSPECT_CLOG_OR_LEAK"), run(250.0, hour(0, 0.0)).codes());
    }

    @Test
    void severalZones_expectTheRunningShares() {
        // zones with shares 0.3 and 0.4 run together for 60 min: 60 * 0.7 = 42 share-minutes ; 4200 L ; metered 70 * 60
        Run r = run(250.0, new Window("06:00-07:00", 60, 42, 70.0, 60, 250.0, null));
        assertEquals(4200, (double) r.window(0).get("expectedL"), 1e-9);
        assertEquals(1.0, (double) r.window(0).get("qRatio"), 1e-9);
        assertEquals(List.of(), r.codes());
    }

    @Test
    void wholeDayMeter_comparesTheVolume() {
        // no start time: mean 5 L/min over 1440 min = 7200 L against 105 min * 100 = 10500 L -> 0.686
        Run r = run(250.0, new Window("day", 105, 105, 5.0, 1440, 340.0, null));
        assertEquals(0.686, (double) r.window(0).get("qRatio"), 1e-9);
        assertEquals(List.of("CLOGGED_LINE"), r.codes());
    }

    @Test
    void bandEdges_areNormal() {
        assertEquals(List.of(), run(250.0, hour(80, 350.0)).codes());
        assertEquals(List.of(), run(250.0, hour(120, 100.0)).codes());
    }

    @Test
    void worstWindowWins() {
        Run r = run(250.0, hour(60, 350.0), new Window("17:00-18:00", 60, 60, 150.0, 60, 125.0, null));
        assertEquals(List.of("PIPE_BURST_LEAK"), r.codes());
        assertEquals(2, ((List<?>) r.ctx().alerts().get(0).details().get("windows")).size());
    }

    @Test
    void oneUnusableWindow_doesNotProveTheLineIsFine() {
        Run fine = run(250.0, hour(100, 250.0), broken());
        assertEquals("accepted", fine.result().acceptance());
        assertEquals(Set.of(), fine.result().evaluatedCodes());
        Run clog = run(250.0, hour(60, 350.0), broken());
        assertEquals(List.of("CLOGGED_LINE"), clog.codes());
        assertEquals(Set.of("CLOGGED_LINE", "SUSPECT_CLOG_OR_LEAK"), clog.result().evaluatedCodes(),
                "the window without data may still be a burst");
    }

    @Test
    void noUsableWindow_orNoLog_isIncomplete() {
        Run r = run(250.0, broken());
        assertEquals("incomplete", r.result().acceptance());
        assertEquals(List.of("line_flow"), r.result().completeness().get("missing"));
        assertEquals(Set.of(), r.result().evaluatedCodes());
        assertTrue(r.ctx().traceV2().stream().anyMatch(t -> t.outputValue() == null
                && t.note().equals("skipped: flow data covers less than 80%")));
        assertEquals(List.of("irrigation_log"), run(250.0).result().completeness().get("missing"));
    }
}
