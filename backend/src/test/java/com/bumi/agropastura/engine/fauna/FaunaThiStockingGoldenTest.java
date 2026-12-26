package com.bumi.agropastura.engine.fauna;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.CalculationEngine;
import com.bumi.agropastura.engine.modules.fauna.FaunaStockingModule;
import com.bumi.agropastura.engine.modules.fauna.FaunaStockingModule.Group;
import com.bumi.agropastura.engine.modules.fauna.FaunaThiModule;
import com.bumi.agropastura.engine.modules.fauna.FaunaThiModule.HourSample;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class FaunaThiStockingGoldenTest {

    static final Set<String> HEAT = Set.of("FAUNA_HEAT_MILD", "FAUNA_HEAT_CRITICAL");
    static final Set<String> CROWD = Set.of("OVERCROWDING_WARN", "BATCH_SPLIT_DUE");

    static Map<String, Object> thiConfig() {
        return Map.of("min_valid_hours_raise", 1, "min_valid_hours_resolve", 12, "species", Map.of(
                "cattle", Map.of("mild_thi", 72, "critical_thi", 80),
                "goat", Map.of("mild_thi", 75, "critical_thi", 83)));
    }

    static Map<String, Object> stockingConfig() {
        return Map.of("warn_utilization", 0.90, "split_utilization", 1.05, "species", Map.of(
                "cattle", Map.of("unit", "head_per_m2", "max_density", 0.25),
                "poultry", Map.of("unit", "kg_per_m2", "max_density", 30.0)));
    }

    record Run(TelemetryResult result, Map<String, String> alerts, CalculationContext ctx) {
        Object out(String k) {
            return result.outputs().get(k);
        }
    }

    static Run run(TelemetryModule m) {
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        Map<String, String> alerts = new HashMap<>();
        for (AlertDraft a : ctx.alerts()) alerts.put(a.code(), a.severity());
        return new Run(m.resultOf(ctx), alerts, ctx);
    }

    static List<HourSample> hours(int n, Double t, Double rh) {
        List<HourSample> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(new HourSample(Instant.parse("2027-01-01T00:00:00Z").plusSeconds(3600L * i), t, rh));
        }
        return out;
    }

    static Run thi(List<HourSample> hours, boolean closed, String... species) {
        return run(new FaunaThiModule(new FaunaThiModule.ThiInput(hours, Set.of(species), closed,
                FaunaThiModule.ThiConfig.from(thiConfig()))));
    }

    static Run stocking(Double areaM2, Group... groups) {
        return run(new FaunaStockingModule(new FaunaStockingModule.StockingInput(areaM2, List.of(groups),
                FaunaStockingModule.StockingConfig.from(stockingConfig()))));
    }

    static Group group(String species, long heads, Double avgKg) {
        return new Group(UUID.randomUUID().toString(), species + "-1", species, heads, avgKg);
    }

    // ------------------------------------------------------------ THI

    @Test
    void referencePoint() {
        assertEquals(81.38, FaunaThiModule.thi(30, 70), 0.01);
        Run r = thi(hours(1, 30.0, 70.0), true, "cattle");
        assertEquals(81.38, (double) r.out("maxThi"), 0.01);
        assertEquals("accepted", r.result().acceptance());
        assertEquals(Map.of("FAUNA_HEAT_MILD", "WARNING", "FAUNA_HEAT_CRITICAL", "CRITICAL"), r.alerts());
    }

    @Test
    void theMostSensitiveSpeciesSetsTheBands() {
        // 27 °C at 60 % is about 75.8: mild for cattle (72), also for goats (75), below both critical lines
        assertEquals(Set.of("FAUNA_HEAT_MILD"), thi(hours(12, 27.0, 60.0), true, "goat", "cattle").alerts().keySet());
        // 26 °C at 60 % is about 74.5: heat for cattle only
        assertEquals(Set.of("FAUNA_HEAT_MILD"), thi(hours(12, 26.0, 60.0), true, "goat", "cattle").alerts().keySet());
        assertEquals(Set.of(), thi(hours(12, 26.0, 60.0), true, "goat").alerts().keySet());
    }

    @Test
    void aShortClosedDayRaisesButProvesNothingCleared() {
        assertEquals(HEAT, thi(hours(1, 30.0, 70.0), true, "cattle").result().evaluatedCodes());
        assertEquals(Set.of(), thi(hours(11, 20.0, 50.0), true, "cattle").result().evaluatedCodes());
        assertEquals(HEAT, thi(hours(12, 20.0, 50.0), true, "cattle").result().evaluatedCodes());
        // mild fired with little data: critical is not proven clear
        assertEquals(Set.of("FAUNA_HEAT_MILD"), thi(hours(3, 27.0, 60.0), true, "cattle").result().evaluatedCodes());
    }

    @Test
    void noValidHourIsIncompleteAndDecidesNothing() {
        Run r = thi(hours(5, 30.0, null), true, "cattle");
        assertEquals("incomplete", r.result().acceptance());
        assertNull(r.out("maxThi"));
        assertEquals(0, r.out("validHours"));
        assertTrue(r.alerts().isEmpty());
        assertTrue(r.result().evaluatedCodes().isEmpty());
        assertEquals("DATA_INCOMPLETE", r.result().flags().get("status"));
    }

    @Test
    void anEmptiedPenKeepsItsReadingsAndClearsOnAClosedDay() {
        Run r = thi(hours(2, 35.0, 80.0), true);
        assertEquals("accepted", r.result().acceptance());
        assertNotNull(r.out("maxThi"));
        assertTrue(r.alerts().isEmpty());
        assertEquals(HEAT, r.result().evaluatedCodes());
    }

    @Test
    void anUnconfiguredSpeciesIsIncomplete() {
        Run r = thi(hours(12, 35.0, 80.0), true, "cattle", "fish");
        assertEquals("incomplete", r.result().acceptance());
        assertTrue(r.alerts().isEmpty());
        assertTrue(r.result().evaluatedCodes().isEmpty());
    }

    // ------------------------------------------------------------ stocking

    @Test
    void groupsOfAPenAddUp() {
        // 60 m2: 6 cattle of 15 allowed (0.4) + 500 birds x 1.8 kg = 900 kg of 1800 (0.5)
        Run r = stocking(60.0, group("cattle", 6, null), group("poultry", 500, 1.8));
        assertEquals("accepted", r.result().acceptance());
        assertEquals(0.9, (double) r.out("utilizationRatio"), 0.0001);
        assertEquals(506L, r.out("totalHeads"));
        assertNull(r.out("totalBiomassKg"), "cattle were never weighed");
        assertNull(r.out("kgPerM2"));
        assertEquals(506.0 / 60, (double) r.out("headPerM2"), 0.001);
        assertEquals(Map.of("OVERCROWDING_WARN", "WARNING"), r.alerts());
        assertEquals(CROWD, r.result().evaluatedCodes());
    }

    @Test
    void splitRaisesBothCodes() {
        Run r = stocking(40.0, group("cattle", 11, 400.0));
        assertEquals(1.1, (double) r.out("utilizationRatio"), 0.0001);
        assertEquals(4400.0, (double) r.out("totalBiomassKg"), 0.001);
        assertEquals(Map.of("BATCH_SPLIT_DUE", "CRITICAL", "OVERCROWDING_WARN", "WARNING"), r.alerts());
    }

    @Test
    void missingInputsStayNull() {
        for (Run r : List.of(stocking(null, group("cattle", 5, null)),
                stocking(40.0, group("poultry", 100, null)),
                stocking(40.0, group("other", 3, 20.0)))) {
            assertEquals("incomplete", r.result().acceptance());
            assertNull(r.out("utilizationRatio"));
            assertTrue(r.alerts().isEmpty());
            assertTrue(r.result().evaluatedCodes().isEmpty());
            for (Object v : r.result().outputs().values()) {
                if (v instanceof Double d) assertTrue(Double.isFinite(d));
            }
        }
    }

    @Test
    void anEmptiedPenIsZeroAndClearsBothCodes() {
        Run r = stocking(40.0);
        assertEquals("accepted", r.result().acceptance());
        assertEquals(0L, r.out("totalHeads"));
        assertEquals(0.0, (double) r.out("utilizationRatio"));
        assertTrue(r.alerts().isEmpty());
        assertEquals(CROWD, r.result().evaluatedCodes());
        assertFalse(r.ctx().traceV2().isEmpty());
    }
}
