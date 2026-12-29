package com.bumi.agropastura.engine.fauna;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.CalculationEngine;
import com.bumi.agropastura.engine.modules.fauna.FaunaHeatIndexHelper;
import com.bumi.agropastura.engine.modules.fauna.FaunaHeatIndexHelper.ForecastInput;
import com.bumi.agropastura.engine.modules.fauna.FaunaHeatIndexHelper.ForecastOutcome;
import com.bumi.agropastura.engine.modules.fauna.FaunaThiModule;
import com.bumi.agropastura.engine.modules.fauna.FaunaThiModule.HourSample;
import com.bumi.agropastura.engine.modules.fauna.FaunaThiModule.ThiConfig;
import com.bumi.agropastura.engine.modules.fauna.FaunaThiModule.ThiInput;
import com.bumi.agropastura.engine.modules.fauna.FaunaThiModule.Thresholds;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class PoultrySwineHeatIndexUnitTest {

    private static ThiConfig baseConfig() {
        return ThiConfig.from(Map.of(
                "min_valid_hours_raise", 1,
                "min_valid_hours_resolve", 12,
                "species", Map.of(
                        "cattle", Map.of("mild_thi", 72, "critical_thi", 80),
                        "goat", Map.of("mild_thi", 75, "critical_thi", 83),
                        "poultry", Map.of("mild_thi", 72, "critical_thi", 78),
                        "pig", Map.of("mild_thi", 74, "critical_thi", 82))));
    }

    private static List<HourSample> hours(int n, Double t, Double rh) {
        List<HourSample> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(new HourSample(Instant.parse("2026-06-03T00:00:00Z").plusSeconds(3600L * i), t, rh));
        }
        return out;
    }

    private static TelemetryResult run(FaunaThiModule m, CalculationContext[] holder) {
        CalculationContext ctx = new CalculationEngine().run(m, m.newContext());
        if (holder != null) holder[0] = ctx;
        return m.resultOf(ctx);
    }

    @Test
    void poultryProfileUsesPlaceholderThresholdsAndLogsHeatIndexTrace() {
        CalculationContext[] holder = new CalculationContext[1];
        // 27 C, 65 % RH -> THI ~ 76.29 (>= POULTRY_BROILER critical 76.0, < broad poultry critical 78.0)
        FaunaThiModule m = new FaunaThiModule(new ThiInput(
                hours(12, 27.0, 65.0), Set.of(), true, baseConfig(),
                Map.of("POULTRY_BROILER", "poultry"), true));
        TelemetryResult r = run(m, holder);

        assertEquals("accepted", r.acceptance());
        assertEquals("poultry_hi", r.outputs().get("formulaVariant"));
        assertEquals(true, r.outputs().get("isPlaceholder"));
        assertEquals("POULTRY_BROILER", r.outputs().get("thresholdKey"));
        assertEquals(70.0, r.outputs().get("mildThi"));
        assertEquals(76.0, r.outputs().get("criticalThi"));

        Set<String> codes = holder[0].alerts().stream().map(AlertDraft::code).collect(java.util.stream.Collectors.toSet());
        assertEquals(Set.of(FaunaThiModule.MILD, FaunaThiModule.CRITICAL), codes);
        assertTrue(holder[0].traceV2().stream().anyMatch(s -> s.step().startsWith("heat_index[")));
        assertTrue(holder[0].traceV2().stream()
                .anyMatch(s -> s.inputs().containsKey("isPlaceholder")));
    }

    @Test
    void swineProfileUsesSwineVariantAndPlaceholderProvenance() {
        CalculationContext[] holder = new CalculationContext[1];
        // 26 C, 60 % RH -> THI ~ 74.52 (>= PIG placeholder mild 72, < critical 80)
        FaunaThiModule m = new FaunaThiModule(new ThiInput(
                hours(12, 26.0, 60.0), Set.of(), true, baseConfig(),
                Map.of("PIG", "pig"), true));
        TelemetryResult r = run(m, holder);

        assertEquals("accepted", r.acceptance());
        assertEquals("swine_thi", r.outputs().get("formulaVariant"));
        assertEquals(true, r.outputs().get("isPlaceholder"));
        assertEquals("PIG", r.outputs().get("thresholdKey"));
        assertEquals(Set.of(FaunaThiModule.MILD),
                holder[0].alerts().stream().map(AlertDraft::code).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void orgConfigOverrideTakesPrecedenceOverPlaceholder() {
        ThiConfig custom = ThiConfig.from(Map.of(
                "min_valid_hours_raise", 1,
                "min_valid_hours_resolve", 12,
                "species", Map.of(
                        "POULTRY_BROILER", Map.of("mild_thi", 78, "critical_thi", 84),
                        "poultry", Map.of("mild_thi", 72, "critical_thi", 78))));
        var res = FaunaHeatIndexHelper.resolveThresholds(Set.of(), Map.of("POULTRY_BROILER", "poultry"), custom);
        assertNotNull(res.thresholds());
        assertEquals(78.0, res.thresholds().mild());
        assertEquals(84.0, res.thresholds().critical());
        assertFalse(res.isPlaceholder());
    }

    @Test
    void detachedClimateSensorSkipsStaleReadingsAndNeverResolvesAlerts() {
        CalculationContext[] holder = new CalculationContext[1];
        FaunaThiModule m = new FaunaThiModule(new ThiInput(
                hours(24, 38.0, 85.0), Set.of(), true, baseConfig(),
                Map.of("POULTRY_LAYER", "poultry"), false));
        TelemetryResult r = run(m, holder);

        assertEquals("incomplete", r.acceptance());
        assertEquals(false, r.outputs().get("sensorAttached"));
        assertNull(r.outputs().get("maxThi"));
        assertEquals(0, r.outputs().get("validHours"));
        assertTrue(holder[0].alerts().isEmpty());
        assertTrue(r.evaluatedCodes().isEmpty());
        assertTrue(holder[0].traceV2().stream().anyMatch(s -> s.step().equals("sensor_attached")));
    }

    @Test
    void heatIndexReturnsNullOnMissingOrInvalidInputsNeverZero() {
        assertNull(FaunaHeatIndexHelper.heatIndexC(null, 70.0));
        assertNull(FaunaHeatIndexHelper.heatIndexC(30.0, null));
        assertNull(FaunaHeatIndexHelper.heatIndexC(30.0, -1.0));
        assertNull(FaunaHeatIndexHelper.heatIndexC(30.0, 105.0));
        Double hi = FaunaHeatIndexHelper.heatIndexC(32.0, 75.0);
        assertNotNull(hi);
        assertTrue(hi > 32.0, "high humidity tropical apparent temp should exceed dry-bulb temp");
    }

    @Test
    void forecastWarningTriggersForHotDayAndSkipsStaleOrMissingOrBlockedPorcine() {
        Instant now = Instant.parse("2026-06-03T06:00:00Z");
        OffsetDateTime fresh = now.minus(Duration.ofHours(2)).atOffset(ZoneOffset.UTC);
        OffsetDateTime stale = now.minus(Duration.ofHours(48)).atOffset(ZoneOffset.UTC);
        LocalDate tomorrow = LocalDate.of(2026, 6, 4);
        Thresholds broiler = new Thresholds(70.0, 76.0);

        // Hot tomorrow triggers CRITICAL warning
        ForecastOutcome hot = FaunaHeatIndexHelper.evaluateForecast(new ForecastInput(
                tomorrow, 33.0, 75.0, 0.0, fresh, now, Duration.ofHours(36),
                broiler, Set.of("POULTRY_BROILER"), true, false));
        assertNotNull(hot.warning());
        assertEquals(FaunaHeatIndexHelper.FORECAST_WARN_CODE, hot.warning().code());
        assertEquals("CRITICAL", hot.warning().severity());
        assertTrue(hot.warning().isPlaceholder());
        assertNotNull(hot.warning().heatIndexC());

        // Missing rhMeanPct -> no warning, never coerced to 0
        ForecastOutcome missing = FaunaHeatIndexHelper.evaluateForecast(new ForecastInput(
                tomorrow, 33.0, null, 0.0, fresh, now, Duration.ofHours(36),
                broiler, Set.of("POULTRY_BROILER"), true, false));
        assertNull(missing.warning());
        assertEquals(List.of("rh_mean_pct"), missing.missing());

        // Stale forecast -> clean no-op
        ForecastOutcome old = FaunaHeatIndexHelper.evaluateForecast(new ForecastInput(
                tomorrow, 33.0, 75.0, 0.0, stale, now, Duration.ofHours(36),
                broiler, Set.of("POULTRY_BROILER"), true, false));
        assertNull(old.warning());
        assertEquals("forecast is stale", old.skippedReason());

        // Porcine blocked when allowPorcine == false
        ForecastOutcome pigBlocked = FaunaHeatIndexHelper.evaluateForecast(new ForecastInput(
                tomorrow, 33.0, 75.0, 0.0, fresh, now, Duration.ofHours(36),
                new Thresholds(72.0, 80.0), Set.of("PIG"), true, false));
        assertNull(pigBlocked.warning());
        assertNotNull(pigBlocked.skippedReason());

        // Porcine allowed when allowPorcine == true
        ForecastOutcome pigAllowed = FaunaHeatIndexHelper.evaluateForecast(new ForecastInput(
                tomorrow, 33.0, 75.0, 0.0, fresh, now, Duration.ofHours(36),
                new Thresholds(72.0, 80.0), Set.of("PIG"), true, true));
        assertNotNull(pigAllowed.warning());
        assertEquals("CRITICAL", pigAllowed.warning().severity());
    }
}
