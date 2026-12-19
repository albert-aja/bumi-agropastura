package com.bumi.agropastura.iot.ingest;

import java.util.List;

/**
 * {@code accepted}: rows inserted (measured or stored-missing). {@code duplicates}: readings already stored.
 * {@code rejected}: readings not stored (device_mismatch, unknown_channel, missing_timestamp) plus readings stored as
 * quality missing, with their reason.
 */
public record IngestResult(int accepted, int duplicates, List<Rejection> rejected) {
    public record Rejection(int index, String reason) {}
}
