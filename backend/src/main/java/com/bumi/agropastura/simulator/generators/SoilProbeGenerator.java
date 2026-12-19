package com.bumi.agropastura.simulator.generators;

import com.bumi.agropastura.simulator.ScenarioSpec;
import com.bumi.agropastura.simulator.SimReading;

import java.time.Instant;
import java.util.List;
import java.util.SplittableRandom;

public final class SoilProbeGenerator {
    public static final int STEP_S = 900;

    private SoilProbeGenerator() {
    }

    /** @param rain rain mm per 5-minute step of the first weather station, or null when there is none. */
    public static void generate(ScenarioSpec.DeviceSpec d, GenContext c, double[] rain, List<SimReading> out) {
        double m = GenContext.num(d.params(), "m0", 120), et = GenContext.num(d.params(), "et_mm_day", 5),
                fc = GenContext.num(d.params(), "fc", 150);
        SplittableRandom r = c.rng(d.serial());
        List<GenContext.Window> bias = c.windows(d.serial(), "bias");
        int n = c.spec.days() * 86400 / STEP_S;
        for (int i = 0; i < n; i++) {
            Instant ts = c.start.plusSeconds((long) STEP_S * i);
            double h = c.hourOfDay(ts);
            if (h > 6 && h <= 18) m -= et * (STEP_S / 3600.0) / 12.0; // ET over 12 daylight hours
            if (rain != null) {
                int k = i * 3; // three 5-minute weather steps per 15-minute probe step
                double mm = 0;
                for (int j = 0; j < 3 && k + j < rain.length; j++) mm += rain[k + j];
                m += 0.8 * mm;
            }
            m = Math.min(fc, Math.max(0, m));
            double v = m + r.nextGaussian() * 0.5 + GenContext.sum(bias, ts);
            double ec = 1.2 + r.nextGaussian() * 0.02;
            out.add(new SimReading(d.serial(), "soil_moisture_mm", ts, round(Math.min(500, Math.max(0, v))), "mm", 0, ts));
            out.add(new SimReading(d.serial(), "soil_ec_ds_m", ts, round(Math.min(20, Math.max(0, ec))), "dS/m", 0, ts));
        }
        c.battery(d.serial(), out);
    }

    private static double round(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
