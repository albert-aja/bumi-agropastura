package com.bumi.agropastura.iot.ingest;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** One reading as sent by a device or gateway; {@code seq} disambiguates readings sharing a timestamp (null = 0). */
public record IngestReading(String deviceSerial, String channel, OffsetDateTime ts, BigDecimal value, String unit, Integer seq) {
}
