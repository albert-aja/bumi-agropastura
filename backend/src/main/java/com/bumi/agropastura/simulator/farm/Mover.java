package com.bumi.agropastura.simulator.farm;

import com.bumi.agropastura.simulator.SimPosition;

import java.time.Instant;
import java.util.Map;

/** A tracker: where it is depends only on its seed and the time, so a restart continues the same path. */
public interface Mover extends Sensor {

    /** A window in which the tracker leaves its area and comes back. */
    record Escape(Instant from, Instant to) {
    }

    /** {@code escape} is null when nothing is going on. */
    SimPosition position(Instant ts, Escape escape);

    @Override
    default Map<String, Double> sample(Instant ts, World world) {
        return Map.of();
    }
}
