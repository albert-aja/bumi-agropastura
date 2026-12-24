package com.bumi.agropastura.simulator.farm.sensors;

import com.bumi.agropastura.simulator.farm.Sensor;
import com.bumi.agropastura.simulator.farm.World;
import com.bumi.agropastura.simulator.generators.GenContext;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.SplittableRandom;

/** Water tank: the pump draws it down, rain tops it up, and it is refilled when nearly empty. */
public final class TankSensor implements Sensor {
    private double level;
    private Instant last;

    public TankSensor(Map<String, Object> params) {
        this.level = GenContext.num(params, "level_pct", 70);
    }

    @Override
    public Map<String, Double> sample(Instant ts, World world) {
        Values.minutes(last, ts, t -> {
            if (world.pumpOn(t)) level -= 0.2;
            level += 1.5 * world.weather(t).rainMm() / 5;
            if (level < 15) level = 90;
            level = Values.clamp(level, 0, 100);
        });
        last = ts;
        return Values.of("level_pct", level);
    }
}
