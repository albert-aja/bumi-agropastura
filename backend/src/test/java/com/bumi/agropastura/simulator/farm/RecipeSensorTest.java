package com.bumi.agropastura.simulator.farm;

import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class RecipeSensorTest {
    static final ZoneId ZONE = ZoneId.of("Asia/Jakarta");
    static final Instant START = LocalDate.of(2026, 3, 1).atStartOfDay(ZONE).toInstant();
    static final World WORLD = new World(7, ZONE, 0.3);
    static final List<String> RECIPE_TYPES = List.of("WATER_QUALITY", "WATER_METER", "SILO_SENSOR", "PEN_CLIMATE",
            "ANIMAL_SCALE", "FUEL_TANK", "EGG_COUNTER");

    static DeviceType type(Map<String, Object> recipe, double min, double max) {
        return new DeviceType("T", 3600, Map.of("v", new DeviceType.Channel("u", min, max, recipe)));
    }

    static double at(Sensor s, int hour) {
        return s.sample(START.plus(Duration.ofHours(hour)), WORLD).get("v");
    }

    @Test
    void staysInsideLimits() {
        for (String code : RECIPE_TYPES) {
            DeviceType t = DeviceType.load(code).orElseThrow();
            Sensor s = new RecipeSensor(t, 3, ZONE);
            for (Instant ts = START; ts.isBefore(START.plus(Duration.ofDays(7))); ts = ts.plusSeconds(t.intervalS())) {
                Map<String, Double> v = s.sample(ts, WORLD);
                assertEquals(t.channels().keySet(), v.keySet(), code);
                v.forEach((ch, x) -> assertTrue(x >= t.channels().get(ch).min() && x <= t.channels().get(ch).max(),
                        code + " " + ch + " = " + x));
            }
        }
    }

    @Test
    void peaksAtPeakHour() {
        Sensor s = new RecipeSensor(type(Map.of("base", 10, "daily_swing", 5, "peak_hour", 14), 0, 100), 1, ZONE);
        assertEquals(15, at(s, 14), 1e-9);
        assertEquals(5, at(s, 26), 1e-9);
    }

    @Test
    void driftResets() {
        Sensor s = new RecipeSensor(type(Map.of("base", 50, "drift_per_hour", -10, "reset_at", 20, "reset_to", 90), 0, 100), 1, ZONE);
        assertEquals(50, at(s, 0), 1e-9);
        assertEquals(40, at(s, 1), 1e-9);
        assertEquals(30, at(s, 2), 1e-9);
        assertEquals(90, at(s, 3), 1e-9);
    }

    @Test
    void onWindowOnlyInsideHours() {
        Sensor s = new RecipeSensor(type(Map.of("base", 1, "from_hour", 6, "to_hour", 8, "on_value", 9), 0, 100), 1, ZONE);
        assertEquals(1, at(s, 5), 1e-9);
        assertEquals(9, at(s, 6), 1e-9);
        assertEquals(1, at(s, 8), 1e-9);
    }

    @Test
    void sameSeedSameSeries() {
        DeviceType t = DeviceType.load("PEN_CLIMATE").orElseThrow();
        Sensor a = new RecipeSensor(t, 9, ZONE), b = new RecipeSensor(t, 9, ZONE);
        for (int i = 0; i < 50; i++) {
            Instant ts = START.plusSeconds(300L * i);
            assertEquals(a.sample(ts, WORLD), b.sample(ts, WORLD));
        }
    }

    @Test
    void unknownTypeHasNoFile() {
        assertTrue(DeviceType.load("TANK_LEVL").isEmpty());
        assertTrue(DeviceType.load("../scenarios/normal_week").isEmpty());
    }
}
