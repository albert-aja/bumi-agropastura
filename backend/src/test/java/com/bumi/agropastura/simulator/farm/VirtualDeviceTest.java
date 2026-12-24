package com.bumi.agropastura.simulator.farm;

import com.bumi.agropastura.simulator.ScenarioSpec;
import com.bumi.agropastura.simulator.SimReading;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class VirtualDeviceTest {
    static final ZoneId ZONE = ZoneId.of("Asia/Jakarta");
    static final Instant START = LocalDate.of(2026, 3, 1).atStartOfDay(ZONE).toInstant();
    static final World WORLD = new World(1, ZONE, 0);
    static final DeviceType TYPE = new DeviceType("T", 3600,
            Map.of("v", new DeviceType.Channel("u", 0, 100, Map.of())));

    static ScenarioSpec.EventSpec event(String type, int fromHour, int toHour, double magnitude) {
        return new ScenarioSpec.EventSpec(type, "D1", "2026-03-01T%02d:00".formatted(fromHour),
                "2026-03-01T%02d:00".formatted(toHour), magnitude);
    }

    /** A sensor whose value counts the samples: 10, 11, 12... */
    static VirtualDevice device(Map<String, Object> params, double faultRate, ScenarioSpec.EventSpec... events) {
        int[] n = {10};
        Sensor counter = (ts, w) -> Map.of("v", (double) n[0]++);
        return new VirtualDevice(new ScenarioSpec.DeviceSpec("D1", "k", "T", params), TYPE, counter,
                List.of(events), ZONE, faultRate, 1);
    }

    static List<SimReading> run(VirtualDevice d, int hours, String channel) {
        List<SimReading> out = new ArrayList<>();
        for (int h = 0; h < hours; h++) {
            d.tick(START.plusSeconds(3600L * h), WORLD).stream().filter(r -> r.channel().equals(channel)).forEach(out::add);
        }
        return out;
    }

    static List<Double> values(List<SimReading> rs) {
        return rs.stream().map(SimReading::value).toList();
    }

    @Test
    void batteryDrains() {
        var b = run(device(Map.of(), 0), 48, "battery_v");
        assertEquals(48, b.size());
        assertEquals(4.2, b.get(0).value(), 1e-9);
        assertTrue(b.get(47).value() < b.get(0).value());
        assertEquals("V", b.get(0).unit());
    }

    @Test
    void deadBatterySendsNothing() {
        VirtualDevice d = device(Map.of("battery_v0", 3.3015, "drain_v_per_h", 0.001), 0);
        assertEquals(2, run(d, 10, "v").size());
    }

    @Test
    void offlineKeepsTimestampAndDelaysDelivery() {
        var r = run(device(Map.of(), 0, event("offline", 2, 4, 1)), 6, "v");
        assertEquals(6, r.size());
        assertEquals(START.plusSeconds(7200), r.get(2).ts());
        assertEquals(START.plusSeconds(4 * 3600), r.get(2).deliverAt());
        assertEquals(r.get(5).ts(), r.get(5).deliverAt());
    }

    @Test
    void silenceDropsReadings() {
        assertEquals(4, run(device(Map.of(), 0, event("silence", 2, 4, 1)), 6, "v").size());
    }

    @Test
    void stuckRepeats() {
        assertEquals(List.of(10.0, 11.0, 11.0, 11.0, 14.0),
                values(run(device(Map.of(), 0, event("stuck", 1, 4, 1)), 5, "v")));
    }

    @Test
    void spikeClampedToMax() {
        assertEquals(List.of(10.0, 100.0, 12.0), values(run(device(Map.of(), 0, event("spike", 1, 2, 500)), 3, "v")));
    }

    @Test
    void driftGrows() {
        assertEquals(List.of(10.0, 11.0, 14.0, 17.0), values(run(device(Map.of(), 0, event("drift", 1, 4, 2)), 4, "v")));
    }

    @Test
    void faultsNeverTouchBattery() {
        var b = run(device(Map.of(), 0, event("spike", 0, 3, 500)), 3, "battery_v");
        assertEquals(4.2, b.get(0).value(), 1e-9);
    }

    @Test
    void emptyBatteryIsReplacedAfterADay() {
        VirtualDevice d = device(Map.of("battery_v0", 3.3015, "drain_v_per_h", 0.001), 0);
        var r = run(d, 30, "battery_v");
        assertEquals(6, r.size());                                  // hours 0,1, then 26..29
        assertEquals(START.plusSeconds(26 * 3600), r.get(2).ts());
        assertEquals(4.2, r.get(2).value(), 1e-9);
    }

    @Test
    void randomSpikeIsOneModestSampleAndNeverAFlag() {
        for (String unit : List.of("u", "flag")) {
            DeviceType type = new DeviceType("T", 3600, Map.of("v", new DeviceType.Channel(unit, 0, 1_000_000, Map.of())));
            VirtualDevice d = new VirtualDevice(new ScenarioSpec.DeviceSpec("D1", "k", "T", Map.of("drain_v_per_h", 0.0)),
                    type, (ts, w) -> Map.of("v", 10.0), List.of(), ZONE, 1.0, 1);
            Map<LocalDate, Integer> spikes = new HashMap<>();
            for (SimReading r : run(d, 200 * 24, "v")) {
                if (r.value() != 10.0 && r.deliverAt().equals(r.ts())) {
                    assertEquals("u", unit, "flag channels do not spike");
                    assertTrue(r.value() <= 20, "spike " + r.value());
                    spikes.merge(r.ts().atZone(ZONE).toLocalDate(), 1, Integer::sum);
                }
            }
            if (unit.equals("u")) assertFalse(spikes.isEmpty());
            assertTrue(spikes.values().stream().allMatch(n -> n == 1), spikes.toString());
        }
    }

    @Test
    void zeroFaultRateNeverFaults() {
        var r = run(device(Map.of("drain_v_per_h", 0.0), 0), 30 * 24, "v");
        assertEquals(720, r.size());
        for (int i = 0; i < r.size(); i++) {
            assertEquals(Math.min(100, 10 + i), r.get(i).value());
            assertEquals(r.get(i).ts(), r.get(i).deliverAt());
        }
    }

    @Test
    void randomFaultsHappen() {
        var r = run(device(Map.of("drain_v_per_h", 0.0), 1.0), 90 * 24, "v");
        assertTrue(r.stream().anyMatch(x -> !x.deliverAt().equals(x.ts()))
                || new HashSet<>(values(r)).size() < 91);
    }
}
