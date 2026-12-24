package com.bumi.agropastura.simulator.farm.sensors;

import com.bumi.agropastura.simulator.farm.Sensor;
import com.bumi.agropastura.simulator.farm.World;
import com.bumi.agropastura.simulator.generators.GenContext;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.SplittableRandom;

/** Soil bucket as in SoilProbeGenerator: dries in daylight, rain refills it up to field capacity. */
public final class SoilSensor implements Sensor {
    private final double et, fc;
    private final ZoneId zone;
    private final SplittableRandom random;
    private double moisture;
    private Instant last;

    public SoilSensor(Map<String, Object> params, long seed, ZoneId zone) {
        this.moisture = GenContext.num(params, "m0", 120);
        this.et = GenContext.num(params, "et_mm_day", 5);
        this.fc = GenContext.num(params, "fc", 150);
        this.zone = zone;
        this.random = new SplittableRandom(seed);
    }

    @Override
    public Map<String, Double> sample(Instant ts, World world) {
        Values.minutes(last, ts, t -> {
            int hour = t.atZone(zone).getHour();
            if (hour >= 6 && hour < 18) moisture -= et / 720;            // ET over 12 daylight hours
            moisture += 0.8 * world.weather(t).rainMm() / 5;             // rain is per 5-minute slot
            moisture = Values.clamp(moisture, 0, fc);
        });
        last = ts;
        return Values.of("soil_moisture_mm", Values.clamp(moisture + random.nextGaussian() * 0.5, 0, 500),
                "soil_ec_ds_m", Values.clamp(1.2 + random.nextGaussian() * 0.02, 0, 20));
    }
}
