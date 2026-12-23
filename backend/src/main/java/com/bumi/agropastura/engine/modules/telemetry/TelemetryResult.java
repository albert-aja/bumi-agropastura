package com.bumi.agropastura.engine.modules.telemetry;

import java.util.Map;
import java.util.Set;

/**
 * Outcome of one telemetry module run. {@code evaluatedCodes} lists the alert codes whose condition this run actually
 * decided (fired or proved clear). Only those may be auto-resolved: a code whose inputs were missing was not
 * evaluated, so its live alert must neither be resolved nor touched.
 */
public record TelemetryResult(String acceptance, Map<String, Object> outputs, Map<String, Object> flags,
                              Map<String, Object> completeness, Set<String> evaluatedCodes) {

    public static final String ACCEPTED = "accepted";
    public static final String INCOMPLETE = "incomplete";

    public boolean accepted() {
        return ACCEPTED.equals(acceptance);
    }
}
