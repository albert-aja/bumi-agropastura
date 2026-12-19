package com.bumi.agropastura.simulator;

import java.time.Instant;

/** One simulated reading. {@code deliverAt} is when the gateway would send it (equals ts unless a late event applies). */
public record SimReading(String deviceSerial, String channel, Instant ts, Double value, String unit, int seq,
                         Instant deliverAt) {
}
