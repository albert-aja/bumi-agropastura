package com.bumi.agropastura.simulator.farm;

import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class SensorsTest {
    static final ZoneId ZONE = ZoneId.of("Asia/Jakarta");
    static final Instant START = LocalDate.of(2026, 3, 1).atStartOfDay(ZONE).toInstant();
    static final List<String> ALL = List.of("WEATHER_STATION", "SOIL_PROBE", "FLOW_METER", "RAIN_GAUGE",
            "WATER_QUALITY", "PUMP_MONITOR", "TANK_LEVEL", "WATER_METER", "COLD_ROOM_SENSOR", "SILO_SENSOR",
            "PEN_CLIMATE", "ANIMAL_SCALE", "WIND_SENSOR", "SUNLIGHT_SENSOR", "FUEL_TANK", "EGG_COUNTER");

    static DeviceType type(String code) {
        return DeviceType.load(code).orElseThrow();
    }

    /** Samples at the type's interval from START for the given time; key = seconds since START. */
    static NavigableMap<Long, Map<String, Double>> series(String code, World w, Duration length) {
        DeviceType t = type(code);
        Sensor s = Sensors.create(t, Map.of(), 5, ZONE);
        NavigableMap<Long, Map<String, Double>> out = new TreeMap<>();
        for (long sec = 0; sec < length.toSeconds(); sec += t.intervalS()) out.put(sec, s.sample(START.plusSeconds(sec), w));
        return out;
    }

    static long hm(int hour, int minute) {
        return hour * 3600L + minute * 60L;
    }

    @Test
    void everySensorInsideLimits() {
        World w = new World(5, ZONE, 0.6);
        for (String code : ALL) {
            DeviceType t = type(code);
            series(code, w, Duration.ofDays(3)).values().forEach(v -> {
                assertEquals(t.channels().keySet(), v.keySet(), code);
                v.forEach((ch, x) -> assertTrue(x >= t.channels().get(ch).min() && x <= t.channels().get(ch).max(),
                        code + " " + ch + " = " + x));
            });
        }
    }

    @Test
    void rainRaisesTankLevel() {
        double wet = series("TANK_LEVEL", new World(5, ZONE, 1.0), Duration.ofDays(1)).lastEntry().getValue().get("level_pct");
        double dry = series("TANK_LEVEL", new World(5, ZONE, 0), Duration.ofDays(1)).lastEntry().getValue().get("level_pct");
        assertTrue(wet > dry, wet + " vs " + dry);
    }

    @Test
    void pumpLowersTankLevel() {
        var s = series("TANK_LEVEL", new World(5, ZONE, 0), Duration.ofHours(8));
        assertTrue(s.get(hm(7, 0)).get("level_pct") < s.get(hm(6, 0)).get("level_pct") - 5);
    }

    @Test
    void rainRaisesSoilMoisture() {
        double wet = series("SOIL_PROBE", new World(5, ZONE, 1.0), Duration.ofDays(1)).lastEntry().getValue().get("soil_moisture_mm");
        double dry = series("SOIL_PROBE", new World(5, ZONE, 0), Duration.ofDays(1)).lastEntry().getValue().get("soil_moisture_mm");
        assertTrue(wet > dry, wet + " vs " + dry);
    }

    @Test
    void pumpRaisesFlowAndPower() {
        World w = new World(5, ZONE, 0);
        var flow = series("FLOW_METER", w, Duration.ofHours(13));
        var pump = series("PUMP_MONITOR", w, Duration.ofHours(13));
        assertTrue(flow.get(hm(6, 30)).get("flow_l_min") > 0);
        assertEquals(0, flow.get(hm(12, 0)).get("flow_l_min"));
        assertTrue(pump.get(hm(6, 30)).get("power_kw") > 0);
        assertEquals(1, pump.get(hm(6, 30)).get("running"));
        assertEquals(0, pump.get(hm(12, 0)).get("power_kw"));
        assertEquals(0, pump.get(hm(12, 0)).get("running"));
    }

    @Test
    void rainGaugeMatchesWorld() {
        World w = new World(5, ZONE, 1.0);
        series("RAIN_GAUGE", w, Duration.ofDays(1)).forEach((sec, v) ->
                assertEquals(w.weather(START.plusSeconds(sec)).rainMm(), v.get("gauge_rain_mm"), 0.001));
    }

    @Test
    void openDoorWarmsColdRoom() {
        var s = series("COLD_ROOM_SENSOR", new World(5, ZONE, 0), Duration.ofDays(7)).values();
        double open = s.stream().filter(v -> v.get("door_open") == 1).mapToDouble(v -> v.get("temp_c")).average().orElseThrow();
        double shut = s.stream().filter(v -> v.get("door_open") == 0).mapToDouble(v -> v.get("temp_c")).average().orElseThrow();
        assertTrue(open > shut + 0.5, open + " vs " + shut);
    }

    @Test
    void penFollowsOutsideHeat() {
        var s = series("PEN_CLIMATE", new World(5, ZONE, 0), Duration.ofDays(1));
        assertTrue(s.get(hm(14, 0)).get("temp_c") > s.get(hm(5, 0)).get("temp_c") + 3);
    }
}
