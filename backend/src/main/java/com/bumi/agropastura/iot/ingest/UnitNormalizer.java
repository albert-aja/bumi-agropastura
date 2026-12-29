package com.bumi.agropastura.iot.ingest;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;

/**
 * Pure helper mapping unambiguous spelling/case/symbol variants of sensor units
 * to canonical platform representations. Unrecognized unit strings are trimmed
 * and Unicode-NFC normalized but otherwise returned untouched — never guessed or coerced.
 */
public final class UnitNormalizer {

    private static final Map<String, String> CANONICAL = Map.ofEntries(
            // Temperature
            Map.entry("c", "°C"),
            Map.entry("°c", "°C"),
            Map.entry("degc", "°C"),
            Map.entry("deg c", "°C"),
            Map.entry("celsius", "°C"),
            Map.entry("f", "°F"),
            Map.entry("°f", "°F"),
            Map.entry("degf", "°F"),
            Map.entry("deg f", "°F"),
            // Percentage
            Map.entry("%", "%"),
            Map.entry("pct", "%"),
            Map.entry("percent", "%"),
            // Flow rate
            Map.entry("l/min", "L/min"),
            Map.entry("l/m", "L/min"),
            Map.entry("lpm", "L/min"),
            Map.entry("l/h", "L/h"),
            Map.entry("l/s", "L/s"),
            Map.entry("m3/h", "m³/h"),
            Map.entry("m³/h", "m³/h"),
            Map.entry("m^3/h", "m³/h"),
            // Volume
            Map.entry("l", "L"),
            Map.entry("ml", "mL"),
            Map.entry("m3", "m³"),
            Map.entry("m^3", "m³"),
            Map.entry("m³", "m³"),
            // Conductivity
            Map.entry("ms/cm", "mS/cm"),
            Map.entry("ds/m", "dS/m"),
            Map.entry("us/cm", "µS/cm"),
            Map.entry("µs/cm", "µS/cm"),
            Map.entry("μs/cm", "µS/cm"),
            // pH
            Map.entry("ph", "pH"),
            // Concentration
            Map.entry("mg/l", "mg/L"),
            Map.entry("ppm", "ppm"),
            // Pressure
            Map.entry("kpa", "kPa"),
            Map.entry("pa", "Pa"),
            Map.entry("hpa", "hPa"),
            Map.entry("bar", "bar"),
            Map.entry("mbar", "mbar"),
            // Rate / speed / depth
            Map.entry("mm/h", "mm/h"),
            Map.entry("mm/hr", "mm/h"),
            Map.entry("km/h", "km/h"),
            Map.entry("kmh", "km/h"),
            Map.entry("m/s", "m/s"),
            Map.entry("mm", "mm"),
            Map.entry("cm", "cm"),
            Map.entry("m", "m"),
            // Electrical / power
            Map.entry("v", "V"),
            Map.entry("mv", "mV"),
            Map.entry("w", "W"),
            Map.entry("kw", "kW"),
            Map.entry("kwh", "kWh"),
            Map.entry("a", "A"),
            Map.entry("ma", "mA"),
            // Mass
            Map.entry("kg", "kg"),
            Map.entry("g", "g"),
            Map.entry("t", "t"),
            // Irradiance
            Map.entry("w/m2", "W/m²"),
            Map.entry("w/m^2", "W/m²"),
            Map.entry("w/m²", "W/m²")
    );

    private UnitNormalizer() {
    }

    /**
     * Trims whitespace, applies Unicode NFC, and maps unambiguous spelling/case/symbol variants
     * to canonical platform unit strings. Unknown strings are preserved unchanged (after trim/NFC).
     */
    public static String normalize(String raw) {
        if (raw == null) return null;
        String trimmed = Normalizer.normalize(raw.trim(), Normalizer.Form.NFC);
        if (trimmed.isEmpty()) return trimmed;
        String key = collapseSpaces(trimmed.toLowerCase(Locale.ROOT));
        String mapped = CANONICAL.get(key);
        return mapped != null ? mapped : trimmed;
    }

    /** Returns {@code true} if {@code raw} matches a known canonical unit or unambiguous alias. */
    public static boolean isKnown(String raw) {
        if (raw == null) return false;
        String trimmed = Normalizer.normalize(raw.trim(), Normalizer.Form.NFC);
        if (trimmed.isEmpty()) return false;
        return CANONICAL.containsKey(collapseSpaces(trimmed.toLowerCase(Locale.ROOT)));
    }

    private static String collapseSpaces(String s) {
        return s.replaceAll("\\s+", " ");
    }
}
