package com.bumi.agropastura.engine.trace;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Trace v2 entry: typed inputs, flags applied, and one output with unit. */
public record TraceStep(int seq, String step, String formula, Map<String, TraceValue> inputs,
                        List<String> flagsApplied, Double outputValue, String unit, String note) {

    /** Snapshots the collections so later mutation cannot rewrite the trace. Null means empty; null values are kept. */
    public TraceStep {
        inputs = inputs == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(inputs));
        flagsApplied = flagsApplied == null ? List.of() : List.copyOf(flagsApplied);
    }
}
