package com.bumi.agropastura.simulator.farm;

import com.bumi.agropastura.simulator.generators.GenContext;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * A sensor described by its type file. Per channel: base, daily_swing around peak_hour, noise, drift_per_hour with
 * reset_at/reset_to, from_hour/to_hour/on_value window, follows_outside (share of the outside temperature), integer.
 */
public final class RecipeSensor implements Sensor {
    private final DeviceType type;
    private final ZoneId zone;
    private final SplittableRandom random;
    private final Map<String, Double> drifted = new HashMap<>();
    private Instant last;

    public RecipeSensor(DeviceType type, long seed, ZoneId zone) {
        this.type = type;
        this.zone = zone;
        this.random = new SplittableRandom(seed);
    }

    @Override
    public Map<String, Double> sample(Instant ts, World world) {
        LocalTime local = ts.atZone(zone).toLocalTime();
        double hour = local.toSecondOfDay() / 3600.0;
        double elapsedH = last == null ? 0 : Duration.between(last, ts).toSeconds() / 3600.0;
        last = ts;
        Map<String, Double> out = new LinkedHashMap<>();
        type.channels().forEach((name, ch) -> {
            Map<String, Object> r = ch.recipe();
            double v = GenContext.num(r, "base", 0);
            double drift = GenContext.num(r, "drift_per_hour", 0);
            if (drift != 0) {
                double level = drifted.getOrDefault(name, v) + drift * elapsedH;
                double limit = GenContext.num(r, "reset_at", drift < 0 ? ch.min() : ch.max());
                if (drift < 0 ? level <= limit : level >= limit) level = GenContext.num(r, "reset_to", v);
                drifted.put(name, level);
                v = level;
            }
            if (r.containsKey("on_value") && hour >= GenContext.num(r, "from_hour", 0)
                    && hour < GenContext.num(r, "to_hour", 24)) {
                v = GenContext.num(r, "on_value", v);
            }
            v += GenContext.num(r, "daily_swing", 0)
                    * Math.cos(2 * Math.PI * (hour - GenContext.num(r, "peak_hour", 14)) / 24);
            double follows = GenContext.num(r, "follows_outside", 0);
            if (follows != 0) v += follows * (world.weather(ts).tempC() - 27);
            double noise = GenContext.num(r, "noise", 0);
            if (noise > 0) v += noise * random.nextGaussian();
            v = ch.clamp(v);
            out.put(name, Boolean.TRUE.equals(r.get("integer")) ? Math.rint(v) : Math.round(v * 1000) / 1000.0);
        });
        return out;
    }

    @Override
    public Map<String, Object> snapshotState() {
        Map<String, Object> s = new LinkedHashMap<>();
        if (!drifted.isEmpty()) s.put("drifted", new LinkedHashMap<>(drifted));
        if (last != null) s.put("last", last.toString());
        return s;
    }

    @Override
    public void restoreState(Map<String, Object> state) {
        if (state == null) return;
        Object d = state.get("drifted");
        if (d instanceof Map<?, ?> map) {
            map.forEach((k, v) -> {
                if (k instanceof String key && v instanceof Number n && Double.isFinite(n.doubleValue())) {
                    drifted.put(key, n.doubleValue());
                }
            });
        }
        Object ts = state.get("last");
        if (ts instanceof String str && !str.isBlank()) {
            last = Instant.parse(str);
        }
    }
}
