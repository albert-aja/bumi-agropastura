package com.bumi.agropastura.simulator.farm.sensors;

import com.bumi.agropastura.simulator.farm.Sensor;
import com.bumi.agropastura.simulator.farm.World;
import com.bumi.agropastura.simulator.generators.GenContext;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.SplittableRandom;

public final class WeatherSensor implements Sensor {
    @Override
    public Map<String, Double> sample(Instant ts, World world) {
        World.Weather w = world.weather(ts);
        return Values.of("temp_c", w.tempC(), "rh_pct", w.rhPct(), "rain_mm", w.rainMm(), "leaf_wetness_pct", w.leafWetPct());
    }
}
