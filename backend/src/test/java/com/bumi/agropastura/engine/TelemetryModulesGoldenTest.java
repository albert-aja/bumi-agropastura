package com.bumi.agropastura.engine;

import com.bumi.agropastura.engine.modules.telemetry.DewPointModule;
import com.bumi.agropastura.engine.modules.telemetry.DewPointModule.DewPointConfig;
import com.bumi.agropastura.engine.modules.telemetry.DewPointModule.HourSample;
import com.bumi.agropastura.engine.modules.telemetry.SensorResidualModule;
import com.bumi.agropastura.engine.modules.telemetry.SensorResidualModule.DayPair;
import com.bumi.agropastura.engine.modules.telemetry.SensorResidualModule.ResidualConfig;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryHealthModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryHealthModule.BatteryPoint;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryHealthModule.HealthConfig;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.engine.trace.TraceStep;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Hand-calculated golden cases for telemetry.health@1, telemetry.dewpoint@1 and telemetry.residual@1. */
class TelemetryModulesGoldenTest {

    static final CalculationEngine ENGINE = new CalculationEngine();
    static final Instant T0 = Instant.parse("2026-03-01T00:00:00Z");
    static final HealthConfig HEALTH = new HealthConfig(24, 14.0);
    static final DewPointConfig DEW = new DewPointConfig(17.62, 243.12, 1.0, 1);
    static final ResidualConfig RES = new ResidualConfig(7, 5, 15.0, 3.0);

    // ------------------------------------------------------------------ helpers

    /** Every number in outputs, flags, completeness and trace is finite (no NaN / Infinity anywhere). */
    static void assertAllFinite(TelemetryResult r, CalculationContext ctx) {
        ObjectMapper om = new ObjectMapper();
        String text = om.valueToTree(Map.of("o", r.outputs(), "f", r.flags(), "c", r.completeness(),
                "t", ctx.traceV2())).toString();
        assertFalse(text.contains("NaN"), text);
        assertFalse(text.contains("Infinity"), text);
        for (TraceStep s : ctx.traceV2()) {
            if (s.outputValue() != null) assertTrue(Double.isFinite(s.outputValue()), s.step());
        }
    }

    static List<BatteryPoint> discharge(int n, double v0, double slopePerDay) {
        List<BatteryPoint> pts = new ArrayList<>();
        for (int i = 0; i < n; i++) pts.add(new BatteryPoint(T0.plus(Duration.ofHours(i)), v0 + slopePerDay * i / 24.0));
        return pts;
    }

    record Run(TelemetryResult result, CalculationContext ctx) {}

    static Run health(Instant evalAt, Instant lastSeen, Integer staleAfter, List<BatteryPoint> pts, Double vMin) {
        TelemetryHealthModule m = new TelemetryHealthModule(
                new TelemetryHealthModule.HealthInput(evalAt, lastSeen, staleAfter, pts, vMin, HEALTH));
        CalculationContext ctx = ENGINE.run(m, m.newContext());
        TelemetryResult r = m.resultOf(ctx);
        assertAllFinite(r, ctx);
        return new Run(r, ctx);
    }

    static Run dew(List<HourSample> hours) {
        DewPointModule m = new DewPointModule(new DewPointModule.DewPointInput(hours, DEW));
        CalculationContext ctx = ENGINE.run(m, m.newContext());
        TelemetryResult r = m.resultOf(ctx);
        assertAllFinite(r, ctx);
        return new Run(r, ctx);
    }

    static Run residual(List<DayPair> days) {
        SensorResidualModule m = new SensorResidualModule(new SensorResidualModule.ResidualInput(days, RES));
        CalculationContext ctx = ENGINE.run(m, m.newContext());
        TelemetryResult r = m.resultOf(ctx);
        assertAllFinite(r, ctx);
        return new Run(r, ctx);
    }

    static List<String> codes(Run r) {
        return r.ctx().alerts().stream().map(AlertDraft::code).toList();
    }

    static double num(Object o) {
        return ((Number) o).doubleValue();
    }

    // ------------------------------------------------------------------ module contract

    @Test
    void modules_useTraceV2() {
        assertEquals(2, new TelemetryHealthModule(new TelemetryHealthModule.HealthInput(T0, null, 30, List.of(), null, HEALTH)).traceVersion());
        assertEquals(2, new DewPointModule(new DewPointModule.DewPointInput(List.of(), DEW)).traceVersion());
        assertEquals(2, new SensorResidualModule(new SensorResidualModule.ResidualInput(List.of(), RES)).traceVersion());
        assertEquals("telemetry.health", new TelemetryHealthModule(new TelemetryHealthModule.HealthInput(T0, null, 30, List.of(), null, HEALTH)).name());
    }

    @Test
    void configs_requireEveryKey() {
        assertEquals(HEALTH, HealthConfig.from(Map.of("battery_window_days", 7, "battery_min_points", 24, "battery_service_days", 14)));
        assertThrows(IllegalStateException.class, () -> HealthConfig.from(Map.of("battery_min_points", 24)));
        assertThrows(IllegalStateException.class, () -> DewPointConfig.from(Map.of("magnus_b", 17.62)));
        assertThrows(IllegalStateException.class, () -> ResidualConfig.from(Map.of("window_days", 7)));
        assertThrows(IllegalStateException.class, () -> ResidualConfig.from(Map.of("window_days", 7, "min_days", 1,
                "bias_mm", 15, "persistence_k", 3)), "min_days < 2 has no sample stdev");
    }

    // ------------------------------------------------------------------ telemetry.health@1

    @Test
    void health_freshDevice_notStale() {
        Run r = health(T0.plus(Duration.ofMinutes(100)), T0.plus(Duration.ofMinutes(80)), 30, List.of(), 3.3);
        assertTrue(r.result().accepted());
        assertEquals(20.0, num(r.result().outputs().get("minutesSinceLastSeen")));
        assertEquals(false, r.result().outputs().get("stale"));
        assertFalse(codes(r).contains("TELEMETRY_STALE"));
        assertTrue(r.result().evaluatedCodes().contains("TELEMETRY_STALE"));
    }

    @Test
    void health_staleAfterThreshold() {
        Run r = health(T0.plus(Duration.ofMinutes(100)), T0.plus(Duration.ofMinutes(69)), 30, List.of(), 3.3);
        assertEquals(31.0, num(r.result().outputs().get("minutesSinceLastSeen")));
        assertEquals(true, r.result().outputs().get("stale"));
        assertEquals(List.of("TELEMETRY_STALE"), codes(r));
        // exactly at the threshold is not stale (strictly greater)
        Run edge = health(T0.plus(Duration.ofMinutes(100)), T0.plus(Duration.ofMinutes(70)), 30, List.of(), 3.3);
        assertEquals(false, edge.result().outputs().get("stale"));
    }

    @Test
    void health_neverSeen_isStale_minutesStayMissing() {
        Run r = health(T0, null, 30, List.of(), 3.3);
        assertTrue(r.result().accepted());
        assertNull(r.result().outputs().get("minutesSinceLastSeen"));
        assertEquals(true, r.result().outputs().get("stale"));
        assertEquals(true, r.result().flags().get("neverSeen"));
        assertEquals(List.of("TELEMETRY_STALE"), codes(r));
        TraceStep first = r.ctx().traceV2().get(0);
        assertEquals("minutes_since_last_seen", first.step());
        assertNull(first.outputValue());
        assertTrue(first.note().startsWith("skipped:"));
    }

    @Test
    void health_missingStaleThreshold_isIncomplete() {
        Run r = health(T0, T0, null, List.of(), 3.3);
        assertFalse(r.result().accepted());
        assertEquals("incomplete", r.result().acceptance());
        assertFalse(r.result().evaluatedCodes().contains("TELEMETRY_STALE"));
        assertTrue(codes(r).isEmpty());
    }

    @Test
    void health_linearDischarge_runwayAndServiceDue() {
        // 48 hourly points, V = 4.0 - 0.05 V/day * t. V_now = 4.0 - 0.05 * 47/24 = 3.902083
        // runway at the last point = (3.902083 - 3.3) / 0.05 = 12.042 d; the last point is 1 h before evaluation,
        // so the runway left at evaluation = 12.042 - 1/24 = 12.000 days < 14 -> BATTERY_SERVICE_DUE
        List<BatteryPoint> pts = discharge(48, 4.0, -0.05);
        Run r = health(T0.plus(Duration.ofHours(48)), T0.plus(Duration.ofHours(47)), 60, pts, 3.3);
        assertEquals(-0.05, num(r.result().outputs().get("batterySlopeVPerDay")), 1e-9);
        assertEquals(3.902, num(r.result().outputs().get("batteryNowV")), 1e-3);
        assertEquals(12.000, num(r.result().outputs().get("batteryRunwayDays")), 1e-3);
        assertEquals(48, num(r.result().outputs().get("batteryPoints")));
        assertEquals(List.of("BATTERY_SERVICE_DUE"), codes(r));
        assertTrue(r.result().evaluatedCodes().contains("BATTERY_SERVICE_DUE"));
    }

    @Test
    void health_slowDischarge_runwayAboveThreshold_noAlert() {
        // slope -0.02 V/day: V_now = 4.0 - 0.02*47/24 = 3.960833; runway = 0.660833/0.02 - 1/24 = 33.000
        Run r = health(T0.plus(Duration.ofHours(48)), T0.plus(Duration.ofHours(47)), 60, discharge(48, 4.0, -0.02), 3.3);
        assertEquals(33.000, num(r.result().outputs().get("batteryRunwayDays")), 1e-3);
        assertTrue(codes(r).isEmpty());
        assertTrue(r.result().evaluatedCodes().contains("BATTERY_SERVICE_DUE"));
    }

    @Test
    void health_chargingOrFlat_noRunway_butEvaluated() {
        for (double slope : new double[] {0.0, 0.03}) {
            Run r = health(T0.plus(Duration.ofHours(30)), T0.plus(Duration.ofHours(29)), 60, discharge(30, 3.9, slope), 3.3);
            assertNull(r.result().outputs().get("batteryRunwayDays"), "slope " + slope);
            assertNotNull(r.result().outputs().get("batterySlopeVPerDay"));
            assertTrue(codes(r).isEmpty());
            assertTrue(r.result().evaluatedCodes().contains("BATTERY_SERVICE_DUE"), "not discharging is a cleared state");
        }
    }

    @Test
    void health_fewerThanMinPoints_noSlopeNoRunway_notEvaluated() {
        Run r = health(T0.plus(Duration.ofHours(23)), T0.plus(Duration.ofHours(22)), 60, discharge(23, 3.5, -1.0), 3.3);
        assertTrue(r.result().accepted(), "stale was decidable");
        assertNull(r.result().outputs().get("batterySlopeVPerDay"));
        assertNull(r.result().outputs().get("batteryRunwayDays"));
        assertTrue(codes(r).isEmpty());
        assertFalse(r.result().evaluatedCodes().contains("BATTERY_SERVICE_DUE"));
        @SuppressWarnings("unchecked")
        List<String> optional = (List<String>) r.result().completeness().get("optionalMissing");
        assertTrue(optional.stream().anyMatch(s -> s.startsWith("battery_v")), optional.toString());
    }

    @Test
    void health_noVmin_runwayMissing() {
        Run r = health(T0.plus(Duration.ofHours(48)), T0.plus(Duration.ofHours(47)), 60, discharge(48, 4.0, -0.05), null);
        assertNotNull(r.result().outputs().get("batterySlopeVPerDay"));
        assertNull(r.result().outputs().get("batteryRunwayDays"));
        assertFalse(r.result().evaluatedCodes().contains("BATTERY_SERVICE_DUE"));
    }

    @Test
    void health_alreadyBelowVmin_runwayZero() {
        Run r = health(T0.plus(Duration.ofHours(48)), T0.plus(Duration.ofHours(47)), 60, discharge(48, 3.35, -0.05), 3.3);
        assertEquals(0.0, num(r.result().outputs().get("batteryRunwayDays")));
        assertEquals(List.of("BATTERY_SERVICE_DUE"), codes(r));
    }

    // ------------------------------------------------------------------ telemetry.dewpoint@1

    @Test
    void magnus_reference_20C_50pct() {
        assertEquals(9.26, DewPointModule.dewPoint(20.0, 50.0, 17.62, 243.12), 0.05);
        // saturated air: dew point equals air temperature
        assertEquals(15.0, DewPointModule.dewPoint(15.0, 100.0, 17.62, 243.12), 1e-9);
    }

    @Test
    void dewpoint_riskWithinMargin() {
        // hour 1: T=20, RH=50 -> Td 9.255; min T 19 -> depression 9.745 (no risk)
        // hour 2: T=15, RH=95 -> Td 14.206; min T 15.1 -> depression 0.894 <= 1.0 -> risk
        Run r = dew(List.of(
                new HourSample(T0, 20.0, 50.0, 19.0),
                new HourSample(T0.plus(Duration.ofHours(1)), 15.0, 95.0, 15.1)));
        assertTrue(r.result().accepted());
        assertEquals(2, num(r.result().outputs().get("validHours")));
        assertEquals(0, num(r.result().outputs().get("skippedHours")));
        assertEquals(1, num(r.result().outputs().get("riskHours")));
        assertEquals(0.894, num(r.result().outputs().get("minDepressionC")), 0.005);
        assertEquals(List.of("CONDENSATION_RISK"), codes(r));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> series = (List<Map<String, Object>>) r.result().outputs().get("hours");
        assertEquals(2, series.size());
        assertEquals(9.255, num(series.get(0).get("dewPointC")), 0.005);
        assertEquals(false, series.get(0).get("risk"));
        assertEquals(true, series.get(1).get("risk"));
    }

    @Test
    void dewpoint_marginIsInclusive() {
        double td = DewPointModule.dewPoint(15.0, 95.0, 17.62, 243.12);
        Run at = dew(List.of(new HourSample(T0, 15.0, 95.0, td + 0.999999)));
        assertEquals(1, num(at.result().outputs().get("riskHours")));
        Run above = dew(List.of(new HourSample(T0, 15.0, 95.0, td + 1.000001)));
        assertEquals(0, num(above.result().outputs().get("riskHours")));
    }

    @Test
    void dewpoint_missingHoursSkippedAndCounted_noRisk() {
        Run r = dew(List.of(
                new HourSample(T0, 25.0, 60.0, 24.0),
                new HourSample(T0.plus(Duration.ofHours(1)), null, 60.0, null),
                new HourSample(T0.plus(Duration.ofHours(2)), 25.0, null, 24.0),
                new HourSample(T0.plus(Duration.ofHours(3)), 25.0, 0.0, 24.0)));   // RH 0: ln(0) undefined
        assertTrue(r.result().accepted());
        assertEquals(1, num(r.result().outputs().get("validHours")));
        assertEquals(3, num(r.result().outputs().get("skippedHours")));
        assertEquals(0, num(r.result().outputs().get("riskHours")));
        assertTrue(codes(r).isEmpty());
        assertTrue(r.result().evaluatedCodes().contains("CONDENSATION_RISK"));
    }

    @Test
    void dewpoint_noValidHour_incomplete() {
        Run r = dew(List.of(new HourSample(T0, null, null, null)));
        assertFalse(r.result().accepted());
        assertNull(r.result().outputs().get("minDepressionC"));
        assertNull(r.result().outputs().get("riskHours"));
        assertFalse(r.result().evaluatedCodes().contains("CONDENSATION_RISK"));
        Run empty = dew(List.of());
        assertFalse(empty.result().accepted());
    }

    // ------------------------------------------------------------------ telemetry.residual@1

    static List<DayPair> pairs(double... residuals) {
        List<DayPair> out = new ArrayList<>();
        LocalDate d = LocalDate.of(2026, 3, 1);
        for (int i = 0; i < residuals.length; i++) out.add(new DayPair(d.plusDays(i), 100.0 + residuals[i], 100.0));
        return out;
    }

    @Test
    void residual_persistentBias_flagged() {
        // residuals 20,21,19,20,22,18,20: mean 20, sample sd = sqrt(10/6) = 1.291; 3*1.291/sqrt(7) = 1.464
        Run r = residual(pairs(20, 21, 19, 20, 22, 18, 20));
        assertTrue(r.result().accepted());
        assertEquals(7, num(r.result().outputs().get("pairedDays")));
        assertEquals(20.0, num(r.result().outputs().get("biasMm")), 1e-9);
        assertEquals(1.291, num(r.result().outputs().get("noiseMm")), 1e-3);
        assertEquals(1.464, num(r.result().outputs().get("persistenceThresholdMm")), 1e-3);
        assertEquals(List.of("SENSOR_BIAS_SUSPECT"), codes(r));
    }

    @Test
    void residual_noisyButUnbiased_notFlagged() {
        Run r = residual(pairs(30, -30, 25, -25, 20, -20, 0));
        assertEquals(0.0, num(r.result().outputs().get("biasMm")), 1e-9);
        assertTrue(codes(r).isEmpty());
        assertTrue(r.result().evaluatedCodes().contains("SENSOR_BIAS_SUSPECT"));
    }

    @Test
    void residual_largeMeanButNoisy_notPersistent() {
        // mean 17.143 > 15 but sd 41.52 -> 3*41.52/sqrt(7) = 47.08 > 17.143: not persistent
        Run r = residual(pairs(60, -30, 70, -20, 50, -10, 0));
        assertEquals(17.143, num(r.result().outputs().get("biasMm")), 1e-3);
        assertTrue(codes(r).isEmpty());
    }

    @Test
    void residual_smallConsistentBias_belowThreshold_notFlagged() {
        Run r = residual(pairs(10, 10, 10, 10, 10));
        assertEquals(0.0, num(r.result().outputs().get("noiseMm")), 1e-9);
        assertTrue(codes(r).isEmpty());
    }

    @Test
    void residual_fewerThanMinDays_incomplete() {
        List<DayPair> days = new ArrayList<>(pairs(20, 20, 20, 20));
        days.add(new DayPair(LocalDate.of(2026, 3, 5), null, 100.0));        // no measurement
        days.add(new DayPair(LocalDate.of(2026, 3, 6), 120.0, null));        // no accepted water closing
        Run r = residual(days);
        assertFalse(r.result().accepted());
        assertEquals(4, num(r.result().outputs().get("pairedDays")));
        assertNull(r.result().outputs().get("biasMm"));
        assertNull(r.result().outputs().get("noiseMm"));
        assertTrue(codes(r).isEmpty());
        assertFalse(r.result().evaluatedCodes().contains("SENSOR_BIAS_SUSPECT"));
        assertTrue(r.ctx().traceV2().stream().anyMatch(s -> s.note() != null && s.note().startsWith("skipped:")));
    }
}
