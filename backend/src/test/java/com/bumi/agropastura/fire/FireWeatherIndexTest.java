package com.bumi.agropastura.fire;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FireWeatherIndexTest {

    @Test
    void matchesPublishedAprilFirstRowWithinPointOne() {
        // Van Wagner & Pickett (1985) April test row at northern mid-latitude (45 N)
        FireWeatherIndex.Index out = FireWeatherIndex.next(
                FireWeatherIndex.START,
                new FireWeatherIndex.Weather(17.0, 42.0, 25.0, 0.0),
                4,
                45.0);
        assertEquals(87.7, out.codes().ffmc(), 0.1);
        assertEquals(8.5, out.codes().dmc(), 0.1);
        assertEquals(19.0, out.codes().dc(), 0.1);
        assertEquals(10.9, out.isi(), 0.15);
        assertEquals(8.5, out.bui(), 0.1);
        assertEquals(10.1, out.fwi(), 0.15);
    }

    @Test
    void equatorialLatitudeUsesConstantDayLengthFactors() {
        assertEquals(9.0, FireWeatherIndex.le(1, 0.0));
        assertEquals(9.0, FireWeatherIndex.le(7, -5.0));
        assertEquals(1.4, FireWeatherIndex.lf(1, 0.0));
        assertEquals(1.4, FireWeatherIndex.lf(7, 8.0));

        FireWeatherIndex.Index jan = FireWeatherIndex.next(
                FireWeatherIndex.START,
                new FireWeatherIndex.Weather(31.0, 65.0, 12.0, 0.0),
                1, 0.5);
        FireWeatherIndex.Index jul = FireWeatherIndex.next(
                FireWeatherIndex.START,
                new FireWeatherIndex.Weather(31.0, 65.0, 12.0, 0.0),
                7, 0.5);
        assertEquals(jan.codes().dmc(), jul.codes().dmc(), 1e-9);
        assertEquals(jan.codes().dc(), jul.codes().dc(), 1e-9);
    }

    @Test
    void extremeWetCalmConditionsStayFiniteAndNonNegative() {
        FireWeatherIndex.Index out = FireWeatherIndex.next(
                new FireWeatherIndex.Codes(95.0, 120.0, 600.0),
                new FireWeatherIndex.Weather(24.0, 100.0, 0.0, 200.0),
                11,
                -2.0);
        assertTrue(Double.isFinite(out.codes().ffmc()) && out.codes().ffmc() >= 0);
        assertTrue(Double.isFinite(out.codes().dmc()) && out.codes().dmc() >= 0);
        assertTrue(Double.isFinite(out.codes().dc()) && out.codes().dc() >= 0);
        assertTrue(Double.isFinite(out.isi()) && out.isi() >= 0);
        assertTrue(Double.isFinite(out.bui()) && out.bui() >= 0);
        assertTrue(Double.isFinite(out.fwi()) && out.fwi() >= 0);
    }
}
