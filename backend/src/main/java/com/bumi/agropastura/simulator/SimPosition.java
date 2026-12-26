package com.bumi.agropastura.simulator;

/** A GPS fix as a tracker would report it. */
public record SimPosition(double lat, double lon, double accuracyM) {
}
