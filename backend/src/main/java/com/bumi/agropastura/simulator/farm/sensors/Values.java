package com.bumi.agropastura.simulator.farm.sensors;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

final class Values {
    private Values() {
    }

    /** name, value, name, value... rounded to 3 decimals, in order. */
    static Map<String, Double> of(Object... pairs) {
        Map<String, Double> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            out.put((String) pairs[i], Math.round(((Number) pairs[i + 1]).doubleValue() * 1000) / 1000.0);
        }
        return out;
    }

    static double clamp(double v, double min, double max) {
        return Math.min(max, Math.max(min, v));
    }

    /** Calls step for every whole minute in (from, to], at most the last 7 days; nothing on the first sample. */
    static void minutes(Instant from, Instant to, Consumer<Instant> step) {
        if (from == null) return;
        Instant t = from.isBefore(to.minus(Duration.ofDays(7))) ? to.minus(Duration.ofDays(7)) : from;
        for (t = t.plusSeconds(60); !t.isAfter(to); t = t.plusSeconds(60)) step.accept(t);
    }
}
