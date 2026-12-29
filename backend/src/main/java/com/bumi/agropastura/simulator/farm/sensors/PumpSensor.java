package com.bumi.agropastura.simulator.farm.sensors;

import com.bumi.agropastura.simulator.farm.Sensor;
import com.bumi.agropastura.simulator.farm.World;
import com.bumi.agropastura.simulator.generators.GenContext;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.SplittableRandom;

public final class PumpSensor implements Sensor {
    private final double ratedKw;
    private final SplittableRandom random;
    private double motorTemp = Double.NaN;
    private Instant last;

    public PumpSensor(Map<String, Object> params, long seed) {
        this.ratedKw = GenContext.num(params, "rated_kw", 7.5);
        this.random = new SplittableRandom(seed);
    }

    @Override
    public Map<String, Double> sample(Instant ts, World world) {
        boolean on = world.pumpOn(ts);
        double ambient = world.weather(ts).tempC();
        if (Double.isNaN(motorTemp)) motorTemp = ambient;
        Values.minutes(last, ts, t -> motorTemp += ((world.pumpOn(t) ? ambient + 35 : ambient) - motorTemp) * 0.05);
        last = ts;
        return Values.of("power_kw", on ? Values.clamp(ratedKw * (1 + random.nextDouble(-0.05, 0.05)), 0, 500) : 0,
                "vibration_mm_s", on ? 2.5 + random.nextDouble(-0.4, 0.4) : 0.1,
                "motor_temp_c", Values.clamp(motorTemp, -20, 150),
                "running", on ? 1 : 0);
    }

    @Override
    public Map<String, Object> snapshotState() {
        Map<String, Object> s = new java.util.LinkedHashMap<>();
        if (Double.isFinite(motorTemp)) s.put("motorTemp", motorTemp);
        if (last != null) s.put("last", last.toString());
        return s;
    }

    @Override
    public void restoreState(Map<String, Object> state) {
        if (state == null) return;
        Object mt = state.get("motorTemp");
        if (mt instanceof Number n && Double.isFinite(n.doubleValue())) {
            motorTemp = Values.clamp(n.doubleValue(), -20, 150);
        }
        Object ts = state.get("last");
        if (ts instanceof String str && !str.isBlank()) {
            last = Instant.parse(str);
        }
    }
}
