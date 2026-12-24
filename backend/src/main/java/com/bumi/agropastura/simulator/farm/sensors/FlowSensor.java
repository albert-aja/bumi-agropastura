package com.bumi.agropastura.simulator.farm.sensors;

import com.bumi.agropastura.simulator.farm.Sensor;
import com.bumi.agropastura.simulator.farm.World;
import com.bumi.agropastura.simulator.generators.GenContext;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.SplittableRandom;

public final class FlowSensor implements Sensor {
    private final double expected, pressure;
    private final SplittableRandom random;

    public FlowSensor(Map<String, Object> params, long seed) {
        this.expected = GenContext.num(params, "expected_l_min", 100);
        this.pressure = GenContext.num(params, "pressure_kpa", 250);
        this.random = new SplittableRandom(seed);
    }

    @Override
    public Map<String, Double> sample(Instant ts, World world) {
        boolean on = world.pumpOn(ts);
        double flow = on ? Values.clamp(expected * (1 + random.nextDouble(-0.02, 0.02)), 0, 5000) : 0;
        double p = on ? Values.clamp(pressure * (1 + random.nextDouble(-0.02, 0.02)), 0, 1000) : 0;
        return Values.of("flow_l_min", flow, "volume_l", flow, "pressure_kpa", p);   // 1-minute step: L = L/min
    }
}
