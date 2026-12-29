package com.bumi.agropastura.weather;

import com.bumi.agropastura.dto.ApiDtos.ReadingRequest;
import com.bumi.agropastura.entity.FieldReading;
import com.bumi.agropastura.weather.WeatherReadingMerger.Actuals;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class WeatherReadingMergerTest {

    private static final UUID ZONE = UUID.randomUUID();
    private static final LocalDate DAY = LocalDate.of(2026, 3, 9);

    private static BigDecimal n(String v) { return v == null ? null : new BigDecimal(v); }

    private static Actuals api(String rain, String temp, String et0) { return new Actuals(n(rain), n(temp), n(et0)); }

    private static FieldReading row(String rain, String rainSrc, String temp, String tempSrc, String et0, String et0Src) {
        FieldReading r = new FieldReading();
        r.setRainfallMm(n(rain)); r.setRainfallSource(rainSrc); r.setRainfallQuality(quality(rain, rainSrc));
        r.setTempMaxC(n(temp)); r.setTempMaxSource(tempSrc); r.setTempMaxQuality(quality(temp, tempSrc));
        r.setEt0Mm(n(et0)); r.setEt0Source(et0Src); r.setEt0Quality(quality(et0, et0Src));
        return r;
    }

    private static String quality(String value, String source) {
        return value == null ? "missing" : source.equals("weather_api") ? "imported" : "measured";
    }

    private static ReadingRequest merge(FieldReading existing, Actuals a) {
        return WeatherReadingMerger.merge(ZONE, DAY, existing, a).orElseThrow();
    }

    @Test
    void noRow_createsImportedValues_andKeepsGapsMissing() {
        ReadingRequest r = merge(null, api("4.2", null, "3.1"));
        assertEquals(n("4.2"), r.rainfallMm());
        assertEquals("weather_api", r.rainfallSource());
        assertEquals("imported", r.rainfallQuality());
        assertNull(r.tempMaxC());
        assertEquals("missing", r.tempMaxQuality());
        assertEquals("imported", r.et0Quality());
        assertNull(r.soilMoistureMm());
        assertNull(r.tempMinQuality(), "omitted temp_min stays null");
        assertNull(r.rhMeanQuality(), "omitted rh_mean stays null");
        assertNull(r.et0ForecastQuality(), "a forecast never reaches field_readings");
    }

    @Test
    void noRow_andNothingFromTheApi_writesNothing() {
        assertTrue(WeatherReadingMerger.merge(ZONE, DAY, null, api(null, null, null)).isEmpty());
    }

    @Test
    void manualRainGauge_isKept_andOnlyMissingFieldsAreFilled() {
        FieldReading old = row("12", "manual", null, "manual", null, "manual");
        old.setSoilMoistureMm(n("55")); old.setSoilMoistureSource("iot_sensor"); old.setSoilMoistureQuality("measured");
        ReadingRequest r = merge(old, api("4.2", "31", "3.1"));
        assertEquals(n("12"), r.rainfallMm());
        assertEquals("manual", r.rainfallSource());
        assertEquals("measured", r.rainfallQuality());
        assertEquals(n("31"), r.tempMaxC());
        assertEquals("imported", r.tempMaxQuality());
        assertEquals(n("3.1"), r.et0Mm());
        assertEquals(n("55"), r.soilMoistureMm());
        assertEquals("iot_sensor", r.soilMoistureSource());
    }

    @Test
    void measuredSensorValues_areNeverOverwritten() {
        FieldReading old = row("0", "iot_sensor", "29", "iot_sensor", "2.0", "manual");
        assertTrue(WeatherReadingMerger.merge(ZONE, DAY, old, api("4.2", "31", "3.1")).isEmpty());
    }

    @Test
    void aZeroFromTheApi_isAValue() {
        ReadingRequest r = merge(null, api("0", null, null));
        assertEquals(n("0"), r.rainfallMm());
        assertEquals("imported", r.rainfallQuality());
    }

    @Test
    void missingApiValue_leavesTheFieldMissing() {
        FieldReading old = row("12", "manual", null, "manual", null, "manual");
        ReadingRequest r = merge(old, api(null, "31", null));
        assertNull(r.et0Mm());
        assertEquals("missing", r.et0Quality());
    }

    @Test
    void sameImportTwice_writesNothing_evenWithADifferentScale() {
        FieldReading old = row("4.20", "weather_api", "31.00", "weather_api", "3.10", "weather_api");
        assertTrue(WeatherReadingMerger.merge(ZONE, DAY, old, api("4.2", "31", "3.1")).isEmpty());
    }

    @Test
    void changedApiValue_refreshesAnEarlierImport_butALostOneStays() {
        FieldReading old = row("4.2", "weather_api", "31", "weather_api", "3.1", "weather_api");
        ReadingRequest r = merge(old, api("9.9", null, "3.1"));
        assertEquals(n("9.9"), r.rainfallMm());
        assertEquals(n("31"), r.tempMaxC());
        assertEquals("imported", r.tempMaxQuality());
    }

    @Test
    void estimatedValues_areLeftAlone() {
        FieldReading old = row("4", "manual", "31", "manual", "3", "manual");
        old.setRainfallQuality("estimated");
        assertTrue(WeatherReadingMerger.merge(ZONE, DAY, old, api("9", "33", "5")).isEmpty());
    }

    @Test
    void tempMaxBelowTheStoredTempMin_isNotFilled() {
        FieldReading old = row(null, "manual", null, "manual", null, "manual");
        old.setTempMinC(n("25"));
        ReadingRequest r = merge(old, api("1", "24", "3"));
        assertNull(r.tempMaxC());
        assertEquals("missing", r.tempMaxQuality());
    }
}
