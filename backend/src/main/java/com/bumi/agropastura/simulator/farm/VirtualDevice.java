package com.bumi.agropastura.simulator.farm;

import com.bumi.agropastura.simulator.ScenarioSpec;
import com.bumi.agropastura.simulator.SimPosition;
import com.bumi.agropastura.simulator.SimReading;
import com.bumi.agropastura.simulator.generators.GenContext;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/** One piece of hardware: sends its sensor's values, has a battery, loses connection and misbehaves. */
public final class VirtualDevice {
    private static final double DEAD_V = 3.3, FULL_V = 4.2;
    private static final Duration REPLACE_AFTER = Duration.ofHours(24);
    private static final List<String> RANDOM_FAULTS = List.of("offline", "stuck", "spike");
    private static final List<String> COLLAR_FAULTS = List.of("offline", "escape");   // a collar has nothing to stick or spike

    /** magnitude null: a random spike, sized from each channel's range. */
    private record Fault(String type, Instant from, Instant to, Double magnitude) {
        boolean contains(Instant t) {
            return !t.isBefore(from) && t.isBefore(to);
        }
    }

    private final ScenarioSpec.DeviceSpec spec;
    private final DeviceType type;
    private final Sensor sensor;
    private final ZoneId zone;
    private final double faultRatePerDay, drainVPerH;
    private final long seed;
    private final List<Fault> faults = new ArrayList<>();
    private final Map<String, Double> stuck = new HashMap<>();
    private Fault randomFault;
    private LocalDate faultDay;
    private double battery;
    private Instant last, emptySince;
    private SimulatorState.PositionState lastPosition;

    public VirtualDevice(ScenarioSpec.DeviceSpec spec, DeviceType type, Sensor sensor,
                         List<ScenarioSpec.EventSpec> events, ZoneId zone, double faultRatePerDay, long seed) {
        this.spec = spec;
        this.type = type;
        this.sensor = sensor;
        this.zone = zone;
        this.faultRatePerDay = faultRatePerDay;
        this.seed = seed ^ (spec.serial().hashCode() * 0x9E3779B97F4A7C15L);
        this.battery = GenContext.num(spec.params(), "battery_v0", FULL_V);
        this.drainVPerH = GenContext.num(spec.params(), "drain_v_per_h", 0.0002);
        for (ScenarioSpec.EventSpec e : events) {
            if (e.device().equals(spec.serial())) {
                faults.add(new Fault(e.type(), LocalDateTime.parse(e.from()).atZone(zone).toInstant(),
                        LocalDateTime.parse(e.to()).atZone(zone).toInstant(), e.magnitude()));
            }
        }
    }

    public String serial() {
        return spec.serial();
    }

    public String key() {
        return spec.key();
    }

    public int intervalS() {
        return type.intervalS();
    }

    /** Readings stamped ts; call in time order. Empty when the device is silent or its battery is empty. */
    public List<SimReading> tick(Instant ts, World world) {
        if (last != null) {
            double multiplier = 1;
            for (Fault f : faults) if (f.type().equals("battery_drain") && f.contains(last)) multiplier = f.magnitude();
            battery -= drainVPerH * multiplier * Duration.between(last, ts).toSeconds() / 3600.0;
        }
        last = ts;
        if (battery <= DEAD_V) {                                  // silent until someone changes the battery
            if (emptySince == null) emptySince = ts;
            if (Duration.between(emptySince, ts).compareTo(REPLACE_AFTER) < 0) return List.of();
            battery = FULL_V;
            emptySince = null;
        }
        Map<String, Double> values = sensor.sample(ts, world);   // sampled even when unsent: the farm goes on

        List<Fault> active = new ArrayList<>();
        for (Fault f : faults) if (f.contains(ts)) active.add(f);
        Fault random = randomFault(ts);
        if (random != null) active.add(random);

        Instant deliver = ts;
        for (Fault f : active) {
            switch (f.type()) {
                case "silence" -> {
                    return List.of();
                }
                case "offline", "late" -> {
                    if (f.to().isAfter(deliver)) deliver = f.to();
                }
                default -> { }
            }
        }
        List<SimReading> out = new ArrayList<>(values.size() + 1);
        for (Map.Entry<String, Double> e : values.entrySet()) {
            DeviceType.Channel ch = type.channels().get(e.getKey());
            double v = e.getValue();
            for (Fault f : active) {
                switch (f.type()) {
                    case "stuck" -> v = stuck.computeIfAbsent(e.getKey() + "|" + f.from(), k -> e.getValue());
                    case "spike" -> {
                        if (!"flag".equals(ch.unit())) v += f.magnitude() != null ? f.magnitude() : 0.5 * Math.abs(v);
                    }
                    case "drift" -> v += f.magnitude() * Duration.between(f.from(), ts).toSeconds() / 3600.0;
                    default -> { }
                }
            }
            out.add(new SimReading(serial(), e.getKey(), ts, ch.clamp(v), ch.unit(), 0, deliver));
        }
        if (sensor instanceof Mover mover) {
            Mover.Escape escape = active.stream().filter(f -> f.type().equals("escape")).findFirst()
                    .map(f -> new Mover.Escape(f.from(), f.to())).orElse(null);
            SimPosition pos = mover.position(ts, escape);
            lastPosition = new SimulatorState.PositionState(pos.lat(), pos.lon(), pos.accuracyM(), ts);
            out.add(new SimReading(serial(), "position", ts, null, null, 0, deliver, pos));
        }
        if (Math.floorMod(ts.getEpochSecond(), GenContext.BATTERY_INTERVAL_S) == 0) {
            out.add(new SimReading(serial(), "battery_v", ts, Math.round(battery * 10000) / 10000.0, "V", 0, deliver));
        }
        return out;
    }

    public SimulatorState.DeviceState snapshotState(Instant nextSlot) {
        return new SimulatorState.DeviceState(battery, last, emptySince, lastPosition, nextSlot, sensor.snapshotState());
    }

    public void restoreState(SimulatorState.DeviceState state) {
        if (state == null) return;
        if (state.batteryV() != null && Double.isFinite(state.batteryV())) {
            battery = state.batteryV();
        }
        if (state.lastTs() != null) last = state.lastTs();
        emptySince = state.emptySince();
        if (state.lastPosition() != null) lastPosition = state.lastPosition();
        sensor.restoreState(state.sensor());
    }

    public SimulatorState.PositionState lastPosition() {
        return lastPosition;
    }

    /** At most one random fault per local day, the same one whenever the day is replayed. */
    private Fault randomFault(Instant ts) {
        if (faultRatePerDay <= 0) return null;
        LocalDate day = ts.atZone(zone).toLocalDate();
        if (!day.equals(faultDay)) {
            faultDay = day;
            SplittableRandom r = new SplittableRandom(seed ^ (day.toEpochDay() * 0xC2B2AE3D27D4EB4FL));
            randomFault = null;
            if (r.nextDouble() < faultRatePerDay) {
                List<String> kinds = type.code().equals("ANIMAL_COLLAR") ? COLLAR_FAULTS : RANDOM_FAULTS;
                String kind = kinds.get(r.nextInt(kinds.size()));
                Instant from = day.atStartOfDay(zone).toInstant().plusSeconds(60L * r.nextInt(1320));
                long seconds = 60L * r.nextInt(15, 121);
                if (kind.equals("spike")) {               // one sample: sums (litres, eggs, rain) must stay believable
                    long step = type.intervalS();
                    from = Instant.ofEpochSecond(Math.floorDiv(from.getEpochSecond(), step) * step);
                    seconds = step;
                }
                randomFault = new Fault(kind, from, from.plusSeconds(seconds), null);
            }
        }
        return randomFault != null && randomFault.contains(ts) ? randomFault : null;
    }
}
