package com.bumi.agropastura.simulator;

/** A GPS fix as a tracker would report it; {@code accuracyM} may be null when the tracker does not report it. */
public record SimPosition(double lat, double lon, Double accuracyM) {
}
