package com.bumi.agropastura.simulator.farm;

import java.time.Instant;
import java.util.Map;

/** Turns the world into channel values (never battery_v). May keep state: call in time order. */
public interface Sensor {
    Map<String, Double> sample(Instant ts, World world);
}
