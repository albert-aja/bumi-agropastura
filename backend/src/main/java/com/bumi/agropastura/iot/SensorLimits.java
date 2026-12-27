package com.bumi.agropastura.iot;

import java.util.Map;

/**
 * Fixed warning limits for the sensor screens, kept here so web and phone always agree. They colour cards only: no
 * alert is stored. Limits are strict, so a value on a limit is still on the good side of it. Fields and water lines
 * have none: the irrigation features judge those.
 */
public final class SensorLimits {
    private SensorLimits() {}

    /** Declared from best to worst. */
    public enum Level {
        NONE, OK, WARNING, CRITICAL;

        public String wire() { return name().toLowerCase(java.util.Locale.ROOT); }
    }

    /** {@code low}: the value is bad when under the limit. A null critical limit means warning is the worst. */
    private record Limit(boolean low, double warning, Double critical) {}

    private static final Map<String, Limit> LIMITS = Map.ofEntries(
            low("tank/level_pct", 30, 15.0),
            low("tank/fuel_level_pct", 30, 15.0),
            high("cold_room/temp_c", 6, 8.0),
            high("cold_room/door_open", 0.5, null),
            high("herd_pen/temp_c", 30, 33.0),
            high("herd_pen/nh3_ppm", 20, 25.0),
            high("herd_pen/co2_ppm", 3000, null),
            high("warehouse/temp_c", 35, null),
            high("warehouse/rh_pct", 75, null),
            low("warehouse/fill_pct", 15, null),
            high("pump/vibration_mm_s", 4.5, 7.0),
            high("pump/motor_temp_c", 75, 90.0));

    private static Map.Entry<String, Limit> low(String key, double warning, Double critical) {
        return Map.entry(key, new Limit(true, warning, critical));
    }

    private static Map.Entry<String, Limit> high(String key, double warning, Double critical) {
        return Map.entry(key, new Limit(false, warning, critical));
    }

    public static boolean watched(String targetType, String channel) {
        return LIMITS.containsKey(targetType + "/" + channel);
    }

    public static Level level(String targetType, String channel, double value) {
        return evaluate(LIMITS.get(targetType + "/" + channel), value);
    }

    /** Evaluates using resolved calc_config_versions limits, falling back to built-in LIMITS per key. */
    public static Level level(String targetType, String channel, double value,
                              Map<String, com.bumi.agropastura.settings.RuntimeCalcConfig.SensorLimit> resolved) {
        String key = targetType + "/" + channel;
        if (resolved != null && resolved.containsKey(key)) {
            var r = resolved.get(key);
            return evaluate(new Limit(r.low(), r.warning(), r.critical()), value);
        }
        return evaluate(LIMITS.get(key), value);
    }

    public static Map<String, com.bumi.agropastura.settings.RuntimeCalcConfig.SensorLimit> defaultLimits() {
        Map<String, com.bumi.agropastura.settings.RuntimeCalcConfig.SensorLimit> out = new java.util.LinkedHashMap<>();
        LIMITS.forEach((k, v) -> out.put(k, new com.bumi.agropastura.settings.RuntimeCalcConfig.SensorLimit(v.low(), v.warning(), v.critical())));
        return out;
    }

    private static Level evaluate(Limit l, double value) {
        if (l == null) return Level.NONE;
        if (l.critical() != null && beyond(l.low(), value, l.critical())) return Level.CRITICAL;
        return beyond(l.low(), value, l.warning()) ? Level.WARNING : Level.OK;
    }

    private static boolean beyond(boolean low, double value, double limit) {
        return low ? value < limit : value > limit;
    }
}
