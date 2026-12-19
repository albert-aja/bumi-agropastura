package com.bumi.agropastura.simulator.generators;

import com.bumi.agropastura.simulator.ScenarioSpec;
import com.bumi.agropastura.simulator.SimReading;

import java.time.Instant;
import java.util.List;
import java.util.SplittableRandom;

public final class WeatherGenerator {
    public static final int STEP_S = 300;

    /** Result: readings plus rain mm per 5-minute step (index from scenario start), used by soil probes. */
    public record Output(double[] rainPerStep) {
    }

    private WeatherGenerator() {
    }

    public static Output generate(ScenarioSpec.DeviceSpec d, GenContext c, List<SimReading> out) {
        double tMin = GenContext.num(d.params(), "t_min", 23), tMax = GenContext.num(d.params(), "t_max", 32);
        double rainP = GenContext.num(d.params(), "rain_p", 0.3);
        SplittableRandom r = c.rng(d.serial());
        int perDay = 86400 / STEP_S, n = c.spec.days() * perDay;
        double[] rain = new double[n];
        for (int day = 0; day < c.spec.days(); day++) {
            if (r.nextDouble() < rainP) {
                int durSteps = (60 + r.nextInt(121)) / 5; // 60..180 min in 5-min steps
                int startStep = r.nextInt(perDay - durSteps);
                for (int i = 0; i < durSteps; i++) rain[day * perDay + startStep + i] = 0.1 + r.nextDouble() * 4.9;
            }
        }
        List<GenContext.Window> heat = c.windows(d.serial(), "heatwave");
        for (int i = 0; i < n; i++) {
            Instant ts = c.start.plusSeconds((long) STEP_S * i);
            double base = tMin + (tMax - tMin) * (1 - Math.cos(Math.PI * phase(c.hourOfDay(ts)))) / 2;
            double temp = base + r.nextGaussian() * 0.3 + GenContext.sum(heat, ts);
            double rh = 95 - 35 * (base - tMin) / Math.max(1e-9, tMax - tMin);
            rh = Math.min(100, Math.max(0, rh));
            double leaf = (rain[i] > 0 || rh > 90) ? 90 : 10;
            String s = d.serial();
            out.add(new SimReading(s, "temp_c", ts, round(temp), "°C", 0, ts));
            out.add(new SimReading(s, "rh_pct", ts, round(rh), "%", 0, ts));
            out.add(new SimReading(s, "rain_mm", ts, round(rain[i]), "mm", 0, ts));
            out.add(new SimReading(s, "leaf_wetness_pct", ts, leaf, "%", 0, ts));
        }
        c.battery(d.serial(), out);
        return new Output(rain);
    }

    /** 0 at 06:00 (min), 1 at 14:00 (max): rises over 8 h, falls over 16 h. */
    static double phase(double h) {
        if (h >= 6 && h <= 14) return (h - 6) / 8.0;
        double since = h > 14 ? h - 14 : h + 10;
        return 1 - since / 16.0;
    }

    private static double round(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
