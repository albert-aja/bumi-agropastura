package com.bumi.agropastura.engine.trace;

/** One traced input value with its unit, provenance and quality. */
public record TraceValue(Double value, String unit, String source, String quality) {
    public static TraceValue of(double v, String unit) {
        return new TraceValue(v, unit, null, null);
    }
}
