package com.bumi.agropastura.simulator.farm;

import com.bumi.agropastura.simulator.ScenarioSpec;
import com.bumi.agropastura.simulator.SimReading;
import com.bumi.agropastura.simulator.generators.GenContext;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Builds the world and devices of an {@code engine: farm} scenario. */
public final class FarmEngine {
    private FarmEngine() {
    }

    /** Rain frequency comes from the first weather station's rain_p. */
    public static World world(ScenarioSpec s) {
        double rainP = s.devices().stream().filter(d -> d.type().equals("WEATHER_STATION")).findFirst()
                .map(d -> GenContext.num(d.params(), "rain_p", 0.3)).orElse(0.3);
        return new World(s.seed(), ZoneId.of(s.timezone()), rainP);
    }

    public static List<VirtualDevice> devices(ScenarioSpec s, double faultRatePerDay) {
        ZoneId zone = ZoneId.of(s.timezone());
        return s.devices().stream().map(d -> {
            DeviceType type = DeviceType.load(d.type())
                    .orElseThrow(() -> new IllegalArgumentException("unknown device type " + d.type()));
            long seed = s.seed() ^ (d.serial().hashCode() * 0x9E3779B97F4A7C15L);
            return new VirtualDevice(d, type, Sensors.create(type, d.params(), seed, zone), s.events(), zone,
                    faultRatePerDay, s.seed());
        }).toList();
    }

    /** Every reading of [start, start + days), without random faults, ordered like Simulation.run. */
    public static List<SimReading> run(ScenarioSpec s) {
        ZoneId zone = ZoneId.of(s.timezone());
        Instant start = s.start().atStartOfDay(zone).toInstant();
        Instant end = s.start().plusDays(s.days()).atStartOfDay(zone).toInstant();
        World world = world(s);
        List<SimReading> all = new ArrayList<>();
        for (VirtualDevice d : devices(s, 0)) {
            for (Instant ts = start; ts.isBefore(end); ts = ts.plusSeconds(d.intervalS())) all.addAll(d.tick(ts, world));
        }
        all.sort(Comparator.comparing(SimReading::deliverAt).thenComparing(SimReading::deviceSerial)
                .thenComparing(SimReading::channel).thenComparing(SimReading::ts));
        return all;
    }
}
