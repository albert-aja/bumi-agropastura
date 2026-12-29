package com.bumi.agropastura.simulator.farm.sensors;

import com.bumi.agropastura.simulator.farm.Sensor;
import com.bumi.agropastura.simulator.farm.World;
import com.bumi.agropastura.simulator.generators.GenContext;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.SplittableRandom;

/** Holds about 4 degrees; an open door warms the room and it cools down again afterwards. */
public final class ColdRoomSensor implements Sensor {
    private final long seed;
    private final ZoneId zone;
    private double temp = 4;

    public ColdRoomSensor(long seed, ZoneId zone) {
        this.seed = seed;
        this.zone = zone;
    }

    @Override
    public Map<String, Double> sample(Instant ts, World world) {
        SplittableRandom r = new SplittableRandom(seed ^ (ts.getEpochSecond() * 0x9E3779B97F4A7C15L));
        int hour = ts.atZone(zone).getHour();
        boolean open = hour >= 8 && hour < 17 && r.nextDouble() < 0.08;
        double target = 4 + (world.weather(ts).tempC() - 27) * 0.05;
        temp = open ? temp + 3 : temp + (target - temp) * 0.4;
        temp = Values.clamp(temp, -30, 60);
        return Values.of("temp_c", temp + r.nextDouble(-0.1, 0.1), "rh_pct", (open ? 92 : 85) + r.nextDouble(-2, 2),
                "door_open", open ? 1 : 0);
    }

    @Override
    public Map<String, Object> snapshotState() {
        return Map.of("temp", temp);
    }

    @Override
    public void restoreState(Map<String, Object> state) {
        if (state == null) return;
        Object t = state.get("temp");
        if (t instanceof Number n && Double.isFinite(n.doubleValue())) {
            temp = Values.clamp(n.doubleValue(), -30, 60);
        }
    }
}
