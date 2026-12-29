package com.bumi.agropastura.iot.ingest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class UnitNormalizerTest {

    @ParameterizedTest
    @CsvSource({
            "c, °C",
            "°c, °C",
            "degc, °C",
            "deg c, °C",
            "DEGC, °C",
            "'  °c  ', °C",
            "pct, %",
            "percent, %",
            "l/m, L/min",
            "lpm, L/min",
            "l/min, L/min",
            "m3, m³",
            "m^3, m³",
            "m3/h, m³/h",
            "ms/cm, mS/cm",
            "ds/m, dS/m",
            "ph, pH",
            "mg/l, mg/L",
            "kpa, kPa",
            "mm/h, mm/h",
            "mm/hr, mm/h",
            "km/h, km/h",
            "v, V",
            "w, W",
            "kw, kW",
            "w/m2, W/m²",
            "w/m^2, W/m²"
    })
    void normalizesCommonUnambiguousVariants(String raw, String expected) {
        assertEquals(expected, UnitNormalizer.normalize(raw));
        assertTrue(UnitNormalizer.isKnown(raw));
    }

    @Test
    void preservesUnrecognizedUnitsUntouched() {
        assertEquals("furlong/fortnight", UnitNormalizer.normalize("  furlong/fortnight  "));
        assertFalse(UnitNormalizer.isKnown("furlong/fortnight"));
        assertEquals("custom_unit_X", UnitNormalizer.normalize("custom_unit_X"));
    }

    @Test
    void handlesNullAndBlankSafely() {
        assertNull(UnitNormalizer.normalize(null));
        assertFalse(UnitNormalizer.isKnown(null));
        assertEquals("", UnitNormalizer.normalize(""));
        assertEquals("", UnitNormalizer.normalize("   "));
        assertFalse(UnitNormalizer.isKnown("   "));
    }

    @Test
    void ingestMissingReasonAcceptsCanonicalAliases() {
        Instant latest = Instant.parse("2026-03-02T00:00:00Z");
        IngestReading degC = new IngestReading(
                "SN", "temp", OffsetDateTime.parse("2026-03-01T00:00:00Z"),
                BigDecimal.valueOf(28.5), "deg c", 0);
        assertNull(IngestService.missingReason(degC, Map.of("unit", "°C"), latest));

        IngestReading flow = new IngestReading(
                "SN", "flow", OffsetDateTime.parse("2026-03-01T00:00:00Z"),
                BigDecimal.TEN, "lpm", 0);
        assertNull(IngestService.missingReason(flow, Map.of("unit", "L/min"), latest));

        IngestReading unknown = new IngestReading(
                "SN", "temp", OffsetDateTime.parse("2026-03-01T00:00:00Z"),
                BigDecimal.valueOf(28.5), "kelvin_ish", 0);
        assertEquals("unit_mismatch", IngestService.missingReason(unknown, Map.of("unit", "°C"), latest));
    }
}
