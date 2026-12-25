package com.bumi.agropastura.simulator.farm;

import com.bumi.agropastura.simulator.ScenarioSpec;
import com.bumi.agropastura.simulator.SimPosition;
import com.bumi.agropastura.simulator.SimReading;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MoverTest {

    static final ZoneId ZONE = ZoneId.of("Asia/Jakarta");
    static final double LAT = -6.913443, LON = 107.607491, HALF = 50;
    static final Map<String, Object> COLLAR = Map.of("lat", LAT, "lon", LON, "half_m", HALF, "herd_seed", 7);
    static final Map<String, Object> TRACTOR = Map.of("shed_lat", -6.913362, "shed_lon", 107.605772,
            "field_lat", -6.913675, "field_lon", 107.606497, "width_m", 60, "height_m", 40);

    static Instant at(int day, int hour, int minute) {
        return ZonedDateTime.of(2026, 3, day, hour, minute, 0, 0, ZONE).toInstant();
    }

    static Mover collar(long seed) {
        return new com.bumi.agropastura.simulator.farm.sensors.CollarSensor(COLLAR, seed, ZONE);
    }

    static double east(SimPosition p, double lon) {
        return (p.lon() - lon) * 111_320 * Math.cos(Math.toRadians(LAT));
    }

    static double north(SimPosition p, double lat) {
        return (p.lat() - lat) * 111_320;
    }

    static double between(SimPosition a, SimPosition b) {
        return Math.hypot(east(a, b.lon()), north(a, b.lat()));
    }

    static boolean insideSquare(SimPosition p) {
        return Math.abs(east(p, LON)) <= HALF && Math.abs(north(p, LAT)) <= HALF;
    }

    @Test
    void sameSeedAndTimeGiveTheSameFix() {
        Mover a = collar(1), b = collar(1);
        a.position(at(1, 9, 0), null);
        assertEquals(a.position(at(2, 9, 0), null), b.position(at(2, 9, 0), null));
        assertTrue(between(a.position(at(2, 9, 0), null), collar(2).position(at(2, 9, 0), null)) > 0);
    }

    @Test
    void cowStaysInThePaddockAndMovesInSmallSteps() {
        Mover cow = collar(3);
        SimPosition last = null;
        for (Instant t = at(1, 0, 0); t.isBefore(at(8, 0, 0)); t = t.plusSeconds(60)) {
            SimPosition p = cow.position(t, null);
            assertTrue(insideSquare(p), "outside at " + t);
            assertTrue(p.accuracyM() >= 3 && p.accuracyM() <= 5);
            if (last != null) assertTrue(between(last, p) < 60, "jump at " + t);
            last = p;
        }
    }

    @Test
    void cowsMoveLessAtNight() {
        Mover cow = collar(4);
        double day = 0, night = 0;
        for (int i = 0; i < 24; i++) {   // ten-minute hops, four hours each, over several days
            Instant d = at(1 + i / 6, 9, 0).plusSeconds(600L * (i % 6)), n = at(1 + i / 6, 23, 0).plusSeconds(600L * (i % 6));
            day += between(cow.position(d, null), cow.position(d.plusSeconds(600), null));
            night += between(cow.position(n, null), cow.position(n.plusSeconds(600), null));
        }
        assertTrue(day > night * 2, day + " vs " + night);
    }

    @Test
    void anEscapeLeavesThePaddockAndComesBack() {
        Mover cow = collar(5);
        Mover.Escape e = new Mover.Escape(at(1, 9, 0), at(1, 9, 20));
        assertTrue(east(cow.position(at(1, 9, 10), e), LON) >= HALF + 30);
        assertTrue(insideSquare(cow.position(at(1, 9, 21), e)));
        for (Instant t = at(1, 8, 58); t.isBefore(at(1, 9, 25)); t = t.plusSeconds(60)) {
            assertTrue(between(cow.position(t, e), cow.position(t.plusSeconds(60), e)) < 60, "jump at " + t);
        }
    }

    @Test
    void tractorSleepsInTheShedAndWorksTheField() {
        Mover t = new com.bumi.agropastura.simulator.farm.sensors.TractorSensor(TRACTOR, 9, ZONE);
        SimPosition night = t.position(at(1, 3, 0), null);
        assertTrue(Math.hypot(east(night, 107.605772), north(night, -6.913362)) < 10);
        SimPosition work = t.position(at(1, 9, 0), null);
        assertTrue(Math.abs(east(work, 107.606497)) <= 35 && Math.abs(north(work, -6.913675)) <= 25);
        for (Instant x = at(1, 6, 50); x.isBefore(at(1, 11, 10)); x = x.plusSeconds(30)) {
            assertTrue(between(t.position(x, null), t.position(x.plusSeconds(30), null)) < 90, "jump at " + x);
        }
    }

    private static VirtualDevice device(String event) {
        var spec = new ScenarioSpec.DeviceSpec("SIM-COL-01", "k", "ANIMAL_COLLAR", COLLAR);
        List<ScenarioSpec.EventSpec> events = event == null ? List.of() : List.of(
                new ScenarioSpec.EventSpec(event, "SIM-COL-01", "2026-03-01T09:00", "2026-03-01T09:30", 1.0));
        DeviceType type = DeviceType.load("ANIMAL_COLLAR").orElseThrow();
        return new VirtualDevice(spec, type, Sensors.create(type, COLLAR, 1, ZONE), events, ZONE, 0, 1);
    }

    private static List<SimReading> positions(List<SimReading> readings) {
        return readings.stream().filter(r -> r.position() != null).toList();
    }

    @Test
    void theDeviceSendsOneFixPerTick() {
        List<SimReading> out = device(null).tick(at(1, 9, 10), new World(1, ZONE, 0.3));
        assertEquals(1, positions(out).size());
        assertEquals("position", positions(out).get(0).channel());
    }

    @Test
    void silenceSendsNoFixAndOfflineSendsItLater() {
        World w = new World(1, ZONE, 0.3);
        assertEquals(0, positions(device("silence").tick(at(1, 9, 10), w)).size());
        SimReading late = positions(device("offline").tick(at(1, 9, 10), w)).get(0);
        assertEquals(Duration.ofMinutes(20), Duration.between(late.ts(), late.deliverAt()));
    }

    @Test
    void anEscapeEventMovesTheCowOut() {
        SimPosition p = positions(device("escape").tick(at(1, 9, 15), new World(1, ZONE, 0.3))).get(0).position();
        assertTrue(east(p, LON) >= HALF + 30);
    }
}
