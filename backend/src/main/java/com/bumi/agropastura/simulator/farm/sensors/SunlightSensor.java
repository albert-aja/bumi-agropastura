package com.bumi.agropastura.simulator.farm.sensors;

import com.bumi.agropastura.simulator.farm.Sensor;
import com.bumi.agropastura.simulator.farm.World;
import com.bumi.agropastura.simulator.generators.GenContext;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.SplittableRandom;

public final class SunlightSensor implements Sensor {
    @Override
    public Map<String, Double> sample(Instant ts, World world) {
        return Values.of("solar_w_m2", world.weather(ts).solarWm2());
    }
}
