package com.bumi.agropastura.simulator.generators;

import com.bumi.agropastura.simulator.ScenarioSpec;
import com.bumi.agropastura.simulator.SimReading;

import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

public final class FlowMeterGenerator {
    public static final int STEP_S = 60;

    private FlowMeterGenerator() {
    }

    @SuppressWarnings("unchecked")
    public static void generate(ScenarioSpec.DeviceSpec d, GenContext c, List<SimReading> out) {
        double expected = GenContext.num(d.params(), "expected_l_min", 100);
        double pressure = GenContext.num(d.params(), "pressure_kpa", 250);
        List<int[]> sched = new ArrayList<>(); // [startMinuteOfDay, minutes]
        Object s = d.params().get("schedule");
        if (s instanceof List<?> l) {
            for (Object o : l) {
                Map<String, Object> e = (Map<String, Object>) o;
                LocalTime t = LocalTime.parse(e.get("start").toString());
                sched.add(new int[]{t.getHour() * 60 + t.getMinute(), ((Number) e.get("minutes")).intValue()});
            }
        }
        SplittableRandom r = c.rng(d.serial());
        List<GenContext.Window> clog = c.windows(d.serial(), "clog"), burst = c.windows(d.serial(), "burst");
        int n = c.spec.days() * 86400 / STEP_S;
        for (int i = 0; i < n; i++) {
            Instant ts = c.start.plusSeconds((long) STEP_S * i);
            int mod = (int) (c.hourOfDay(ts) * 60 + 1e-6);
            boolean on = false;
            for (int[] w : sched) if (mod >= w[0] && mod < w[0] + w[1]) on = true;
            double fn = r.nextDouble() * 2 - 1, pn = r.nextDouble() * 2 - 1; // always consumed: stable stream
            double flow = 0, p = 0;
            if (on) {
                flow = expected * (1 + 0.02 * fn);
                p = pressure * (1 + 0.02 * pn);
                double cm = GenContext.sum(clog, ts), bm = GenContext.sum(burst, ts);
                flow *= (1 - cm) * (1 + bm);
                p *= (1 + cm) * (1 - bm);
            }
            flow = Math.min(5000, Math.max(0, flow));
            p = Math.min(1000, Math.max(0, p));
            out.add(new SimReading(d.serial(), "flow_l_min", ts, round(flow), "L/min", 0, ts));
            out.add(new SimReading(d.serial(), "volume_l", ts, round(flow), "L", 0, ts)); // 1-minute step: L = L/min
            out.add(new SimReading(d.serial(), "pressure_kpa", ts, round(p), "kPa", 0, ts));
        }
        c.battery(d.serial(), out);
    }

    private static double round(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
