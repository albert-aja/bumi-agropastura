package com.bumi.agropastura.iot.ingest;

import java.time.OffsetDateTime;

/** One GPS fix as sent by a tracker; {@code accuracyM} is the radius the tracker trusts it within, if it knows. */
public record PositionFix(String deviceSerial, OffsetDateTime ts, Double lat, Double lon, Double accuracyM) {
}
