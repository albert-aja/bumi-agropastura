package com.bumi.agropastura.weather;

import com.bumi.agropastura.dto.ApiDtos.ReadingRequest;
import com.bumi.agropastura.entity.FieldReading;
import com.bumi.agropastura.weather.WeatherBackfillPlanner.DateRange;
import com.bumi.agropastura.weather.WeatherReadingMerger.Actuals;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure unit tests for rainfall gauge precedence, field-level temp_min / humidity merge,
 * late-arriving block gauge overrides, and multi-day outage backfill planning.
 */
class WeatherGaugeAndBackfillUnitTest {

    private static final UUID ZONE = UUID.randomUUID();
    private static final LocalDate DAY = LocalDate.of(2026, 5, 10);

    private static BigDecimal n(String v) { return v == null ? null : new BigDecimal(v); }

    private static FieldReading reading(String rain, String rainSrc, String rainQ,
                                        String tempMax, String tempMaxSrc, String tempMaxQ,
                                        String et0, String et0Src, String et0Q) {
        FieldReading r = new FieldReading();
        r.setRainfallMm(n(rain)); r.setRainfallSource(rainSrc); r.setRainfallQuality(rainQ);
        r.setTempMaxC(n(tempMax)); r.setTempMaxSource(tempMaxSrc); r.setTempMaxQuality(tempMaxQ);
        r.setEt0Mm(n(et0)); r.setEt0Source(et0Src); r.setEt0Quality(et0Q);
        return r;
    }

    // ---------------------------------------------------------------------
    // 1. Rainfall precedence matrix: manual > zone gauge > block gauge > API
    // ---------------------------------------------------------------------

    @Test
    void rainfallPrecedence_manualBeatsZoneBlockAndApi() {
        FieldReading manual = reading("14.5", "manual", "measured", null, "manual", "missing", null, "manual", "missing");
        Actuals api = new Actuals(n("3.0"), n("31.0"), n("4.2"), n("22.0"), n("78.0"));
        ReadingRequest out = WeatherReadingMerger.merge(ZONE, DAY, manual, api, n("10.0"), n("8.0")).orElseThrow();

        assertEquals(n("14.5"), out.rainfallMm());
        assertEquals("manual", out.rainfallSource());
        assertEquals("measured", out.rainfallQuality());
        // Other missing fields still filled from Open-Meteo.
        assertEquals(n("31.0"), out.tempMaxC());
        assertEquals(n("22.0"), out.tempMinC());
        assertEquals(n("78.0"), out.rhMeanPct());
        assertEquals(n("4.2"), out.et0Mm());
    }

    @Test
    void rainfallPrecedence_zoneGaugeBeatsBlockGaugeAndApi() {
        Actuals api = new Actuals(n("2.0"), n("30.0"), n("3.5"), n("21.0"), n("80.0"));
        ReadingRequest out = WeatherReadingMerger.merge(ZONE, DAY, null, api, n("11.2"), n("7.4")).orElseThrow();

        assertEquals(n("11.2"), out.rainfallMm());
        assertEquals("iot_sensor", out.rainfallSource());
        assertEquals("measured", out.rainfallQuality());
        assertEquals(n("30.0"), out.tempMaxC());
        assertEquals("weather_api", out.tempMaxSource());
    }

    @Test
    void rainfallPrecedence_blockGaugeBeatsApi_andTagsIotSensorMeasured() {
        FieldReading priorApi = reading("2.0", "weather_api", "imported", "30.0", "weather_api", "imported",
                "3.5", "weather_api", "imported");
        Actuals api = new Actuals(n("2.0"), n("30.0"), n("3.5"), n("21.5"), n("82.0"));
        ReadingRequest out = WeatherReadingMerger.merge(ZONE, DAY, priorApi, api, null, n("9.6")).orElseThrow();

        assertEquals(n("9.6"), out.rainfallMm());
        assertEquals("iot_sensor", out.rainfallSource());
        assertEquals("measured", out.rainfallQuality());
        assertEquals(n("21.5"), out.tempMinC());
        assertEquals("weather_api", out.tempMinSource());
        assertEquals("imported", out.tempMinQuality());
        assertEquals(n("82.0"), out.rhMeanPct());
    }

    @Test
    void rainfallPrecedence_existingZoneIotSensorIsNeverOverwrittenByBlockGaugeOrApi() {
        FieldReading zoneIot = reading("0", "iot_sensor", "measured", "29.0", "iot_sensor", "measured",
                "3.0", "manual", "measured");
        Actuals api = new Actuals(n("5.0"), n("32.0"), n("4.0"));
        assertTrue(WeatherReadingMerger.merge(ZONE, DAY, zoneIot, api, null, n("8.0")).isEmpty());
    }

    @Test
    void rainfallPrecedence_nullGaugesFallThroughToOpenMeteo() {
        Actuals api = new Actuals(n("4.5"), n("31.0"), n("3.8"));
        ReadingRequest out = WeatherReadingMerger.merge(ZONE, DAY, null, api, null, null).orElseThrow();

        assertEquals(n("4.5"), out.rainfallMm());
        assertEquals("weather_api", out.rainfallSource());
        assertEquals("imported", out.rainfallQuality());
    }

    @Test
    void multiGaugeBlockAveraging_meanOfValidIgnoringNulls() {
        assertEquals(n("10.00"), WeatherReadingMerger.meanOfValid(List.of(n("8.0"), n("12.0"))));
        assertEquals(n("7.50"), WeatherReadingMerger.meanOfValid(Arrays.asList(n("5.0"), null, n("10.0"))));
        assertNull(WeatherReadingMerger.meanOfValid(Arrays.asList(null, null)));
        assertNull(WeatherReadingMerger.meanOfValid(List.of()));
    }

    @Test
    void applyBlockGaugeRainfall_overridesWeatherApi_butNeverManualOrIotSensor() {
        FieldReading apiRow = reading("1.5", "weather_api", "imported", "30.0", "weather_api", "imported",
                "3.2", "weather_api", "imported");
        apiRow.setTempMinC(n("22.0")); apiRow.setTempMinSource("manual"); apiRow.setTempMinQuality("measured");
        ReadingRequest updated = WeatherReadingMerger.applyBlockGaugeRainfall(ZONE, DAY, apiRow, n("12.4")).orElseThrow();
        assertEquals(n("12.4"), updated.rainfallMm());
        assertEquals("iot_sensor", updated.rainfallSource());
        assertEquals("measured", updated.rainfallQuality());
        // Preserves unrelated fields.
        assertEquals(n("30.0"), updated.tempMaxC());
        assertEquals(n("22.0"), updated.tempMinC());
        assertEquals("manual", updated.tempMinSource());

        FieldReading manualRow = reading("6.0", "manual", "measured", "30.0", "weather_api", "imported",
                "3.2", "weather_api", "imported");
        assertTrue(WeatherReadingMerger.applyBlockGaugeRainfall(ZONE, DAY, manualRow, n("12.4")).isEmpty());

        FieldReading sensorRow = reading("6.0", "iot_sensor", "measured", "30.0", "weather_api", "imported",
                "3.2", "weather_api", "imported");
        assertTrue(WeatherReadingMerger.applyBlockGaugeRainfall(ZONE, DAY, sensorRow, n("12.4")).isEmpty());

        assertTrue(WeatherReadingMerger.applyBlockGaugeRainfall(ZONE, DAY, apiRow, null).isEmpty());
    }

    // ---------------------------------------------------------------------
    // 2. Field-level merge for temp_min_c & rh_mean_pct (humidity)
    // ---------------------------------------------------------------------

    @Test
    void fieldLevelMerge_fillsTempMinAndHumidityWhenNull_preservesManual_keepsProviderNullsNull() {
        FieldReading existing = reading("10.0", "manual", "measured", null, "manual", "missing",
                null, "manual", "missing");
        existing.setTempMinC(n("21.0"));
        existing.setTempMinSource("manual");
        existing.setTempMinQuality("measured");
        // rh_mean left null/never reported

        Actuals api = new Actuals(n("2.0"), n("31.5"), n("4.1"), n("18.0"), n("76.5"));
        ReadingRequest out = WeatherReadingMerger.merge(ZONE, DAY, existing, api).orElseThrow();

        // Manual temp_min preserved, null temp_max / et0 / rh_mean filled from API.
        assertEquals(n("21.0"), out.tempMinC());
        assertEquals("manual", out.tempMinSource());
        assertEquals("measured", out.tempMinQuality());
        assertEquals(n("31.5"), out.tempMaxC());
        assertEquals("weather_api", out.tempMaxSource());
        assertEquals(n("4.1"), out.et0Mm());
        assertEquals(n("76.5"), out.rhMeanPct());
        assertEquals("weather_api", out.rhMeanSource());
        assertEquals("imported", out.rhMeanQuality());

        // Provider nulls remain NULL (never coerced to 0).
        Actuals sparse = new Actuals(null, n("30.0"), null, null, null);
        ReadingRequest sparseOut = WeatherReadingMerger.merge(ZONE, DAY, null, sparse).orElseThrow();
        assertNull(sparseOut.rainfallMm());
        assertEquals("missing", sparseOut.rainfallQuality());
        assertNull(sparseOut.tempMinC());
        assertNull(sparseOut.tempMinQuality());
        assertNull(sparseOut.rhMeanPct());
        assertNull(sparseOut.rhMeanQuality());
    }

    @Test
    void fieldLevelMerge_preventsInvertedTempMinAboveTempMax() {
        FieldReading existing = reading(null, "manual", "missing", "25.0", "manual", "measured",
                null, "manual", "missing");
        Actuals api = new Actuals(null, null, null, n("26.5"), n("70.0"));
        ReadingRequest out = WeatherReadingMerger.merge(ZONE, DAY, existing, api).orElseThrow();

        assertNull(out.tempMinC(), "temp_min above stored temp_max must not be written");
        assertEquals(n("70.0"), out.rhMeanPct(), "humidity still filled");
    }

    // ---------------------------------------------------------------------
    // 3. Outage backfill date-range planner
    // ---------------------------------------------------------------------

    @Test
    void backfillPlanner_normalOneDaySync() {
        LocalDate today = LocalDate.of(2026, 5, 10);
        DateRange r = WeatherBackfillPlanner.plan(LocalDate.of(2026, 5, 8), today, 14).orElseThrow();
        assertEquals(LocalDate.of(2026, 5, 9), r.startDate());
        assertEquals(LocalDate.of(2026, 5, 9), r.endDate());
    }

    @Test
    void backfillPlanner_fourDayOutageRecovery() {
        LocalDate today = LocalDate.of(2026, 5, 10);
        // Last imported was May 5 -> missed May 6, 7, 8, 9 (4 days).
        DateRange r = WeatherBackfillPlanner.plan(LocalDate.of(2026, 5, 5), today, 14).orElseThrow();
        assertEquals(LocalDate.of(2026, 5, 6), r.startDate());
        assertEquals(LocalDate.of(2026, 5, 9), r.endDate());
    }

    @Test
    void backfillPlanner_clampsLookbackBeyondMaxDays() {
        LocalDate today = LocalDate.of(2026, 5, 20);
        // Offline for 30 days, capped at 14 days ending yesterday (May 19 -> May 6..May 19).
        DateRange r = WeatherBackfillPlanner.plan(LocalDate.of(2026, 4, 19), today, 14).orElseThrow();
        assertEquals(LocalDate.of(2026, 5, 6), r.startDate());
        assertEquals(LocalDate.of(2026, 5, 19), r.endDate());
    }

    @Test
    void backfillPlanner_brandNewFarmWithoutPriorSyncDate() {
        LocalDate today = LocalDate.of(2026, 5, 20);
        DateRange r = WeatherBackfillPlanner.plan(null, today, 14).orElseThrow();
        assertEquals(LocalDate.of(2026, 5, 6), r.startDate());
        assertEquals(LocalDate.of(2026, 5, 19), r.endDate());
    }

    @Test
    void backfillPlanner_alreadyCaughtUp_isIdempotentNoOp() {
        LocalDate today = LocalDate.of(2026, 5, 10);
        Optional<DateRange> exact = WeatherBackfillPlanner.plan(LocalDate.of(2026, 5, 9), today, 14);
        assertTrue(exact.isEmpty());
        Optional<DateRange> ahead = WeatherBackfillPlanner.plan(LocalDate.of(2026, 5, 10), today, 14);
        assertTrue(ahead.isEmpty());
    }

    @Test
    void backfillPlanner_disabledWhenMaxDaysIsOneOrLess() {
        LocalDate today = LocalDate.of(2026, 5, 10);
        DateRange r = WeatherBackfillPlanner.plan(LocalDate.of(2026, 5, 1), today, 1).orElseThrow();
        assertEquals(LocalDate.of(2026, 5, 9), r.startDate());
        assertEquals(LocalDate.of(2026, 5, 9), r.endDate());
    }
}
