package com.bumi.agropastura.iot;

import org.junit.jupiter.api.Test;

import static com.bumi.agropastura.iot.SensorLimits.Level.*;
import static com.bumi.agropastura.iot.SensorLimits.level;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SensorLimitsTest {

    /** Limits are strict: a value on the limit is still on the good side of it. */
    private static void below(String type, String channel, double warn, double crit) {
        assertEquals(OK, level(type, channel, warn), channel);
        assertEquals(WARNING, level(type, channel, warn - 0.1), channel);
        assertEquals(WARNING, level(type, channel, crit), channel);
        assertEquals(CRITICAL, level(type, channel, crit - 0.1), channel);
    }

    private static void above(String type, String channel, double warn, double crit) {
        assertEquals(OK, level(type, channel, warn), channel);
        assertEquals(WARNING, level(type, channel, warn + 0.1), channel);
        assertEquals(WARNING, level(type, channel, crit), channel);
        assertEquals(CRITICAL, level(type, channel, crit + 0.1), channel);
    }

    private static void warnAbove(String type, String channel, double warn) {
        assertEquals(OK, level(type, channel, warn), channel);
        assertEquals(WARNING, level(type, channel, warn + 0.1), channel);
    }

    @Test
    void everyRowOfTheTable() {
        below("tank", "level_pct", 30, 15);
        below("tank", "fuel_level_pct", 30, 15);
        above("cold_room", "temp_c", 6, 8);
        assertEquals(WARNING, level("cold_room", "door_open", 1));
        assertEquals(OK, level("cold_room", "door_open", 0));
        above("herd_pen", "temp_c", 30, 33);
        above("herd_pen", "nh3_ppm", 20, 25);
        warnAbove("herd_pen", "co2_ppm", 3000);
        warnAbove("warehouse", "temp_c", 35);
        warnAbove("warehouse", "rh_pct", 75);
        assertEquals(OK, level("warehouse", "fill_pct", 15));
        assertEquals(WARNING, level("warehouse", "fill_pct", 14.9));
        above("pump", "vibration_mm_s", 4.5, 7);
        above("pump", "motor_temp_c", 75, 90);
    }

    @Test
    void everythingElseHasNoColour() {
        assertEquals(NONE, level("zone", "temp_c", 50));
        assertEquals(NONE, level("irrigation_line", "flow_l_min", 0));
        assertEquals(NONE, level("tank", "temp_c", 50));
    }
}
