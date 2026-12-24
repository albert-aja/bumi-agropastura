package com.bumi.agropastura.simulator.farm.sensors;

import com.bumi.agropastura.simulator.farm.Sensor;
import com.bumi.agropastura.simulator.farm.World;
import com.bumi.agropastura.simulator.generators.GenContext;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.SplittableRandom;

public final class WindSensor implements Sensor {
    @Override
    public Map<String, Double> sample(Instant ts, World world) {
        World.Weather w = world.weather(ts);
        return Values.of("wind_speed_m_s", w.windMs(), "wind_dir_deg", w.windDirDeg());
    }
}
