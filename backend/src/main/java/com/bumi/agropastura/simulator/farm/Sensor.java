package com.bumi.agropastura.simulator.farm;

import java.time.Instant;
import java.util.Map;

/** Turns the world into channel values (never battery_v). May keep state: call in time order. */
public interface Sensor {
    Map<String, Double> sample(Instant ts, World world);

    /** Returns mutable physics state for opt-in persistence across restarts. */
    default Map<String, Object> snapshotState() {
        return Map.of();
    }

    /** Restores previously persisted physics state; ignores missing or unknown keys. */
    default void restoreState(Map<String, Object> state) {
    }
}
