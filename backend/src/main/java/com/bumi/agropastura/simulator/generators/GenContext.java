package com.bumi.agropastura.simulator.generators;

import com.bumi.agropastura.simulator.ScenarioSpec;

import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/** Shared helpers for generators: time grid, event windows, params, battery. */
public final class GenContext {
    public final ScenarioSpec spec;
    public final ZoneId zone;
    public final Instant start;
    public final Instant end;

    public GenContext(ScenarioSpec spec) {
        this.spec = spec;
        this.zone = ZoneId.of(spec.timezone());
        this.start = spec.start().atStartOfDay(zone).toInstant();
        this.end = spec.start().plusDays(spec.days()).atStartOfDay(zone).toInstant();
    }

    public record Window(Instant from, Instant to, double magnitude) {
        public boolean contains(Instant t) {
            return !t.isBefore(from) && t.isBefore(to);
        }
    }

    public List<Window> windows(String device, String type) {
        List<Window> out = new ArrayList<>();
        for (ScenarioSpec.EventSpec e : spec.events()) {
            if (e.device().equals(device) && e.type().equals(type)) {
                out.add(new Window(LocalDateTime.parse(e.from()).atZone(zone).toInstant(),
                        LocalDateTime.parse(e.to()).atZone(zone).toInstant(), e.magnitude()));
            }
        }
        return out;
    }

    public static double sum(List<Window> ws, Instant t) {
        double s = 0;
        for (Window w : ws) if (w.contains(t)) s += w.magnitude();
        return s;
    }

    public static boolean inAny(List<Window> ws, Instant t) {
        for (Window w : ws) if (w.contains(t)) return true;
        return false;
    }

    public double hourOfDay(Instant t) {
        LocalTime lt = t.atZone(zone).toLocalTime();
        return lt.toSecondOfDay() / 3600.0;
    }

    public static double num(Map<String, Object> p, String k, double def) {
        Object v = p.get(k);
        return v instanceof Number n ? n.doubleValue() : def;
    }

    /** Per-device RNG derived only from the scenario seed and serial: independent of device order. */
    public SplittableRandom rng(String serial) {
        return new SplittableRandom(spec.seed() ^ (serial.hashCode() * 0x9E3779B97F4A7C15L));
    }

    /** battery_v sample interval; must equal the channel's interval_s in the device-type seed (003_iot.sql). */
    public static final int BATTERY_INTERVAL_S = 3600;

    /** Hourly battery readings: 4.2 V losing 0.002 V/h, loss multiplied by battery_drain magnitude inside windows. */
    public void battery(String serial, List<com.bumi.agropastura.simulator.SimReading> out) {
        List<Window> drain = windows(serial, "battery_drain");
        double v = 4.2;
        int hours = spec.days() * 24 * 3600 / BATTERY_INTERVAL_S;
        for (int h = 0; h < hours; h++) {
            Instant ts = start.plusSeconds((long) BATTERY_INTERVAL_S * h);
            out.add(new com.bumi.agropastura.simulator.SimReading(serial, "battery_v", ts, Math.max(0, v), "V", 0, ts));
            double mult = 1.0;
            for (Window w : drain) if (w.contains(ts)) mult = w.magnitude();
            v -= 0.002 * mult;
        }
    }
}
