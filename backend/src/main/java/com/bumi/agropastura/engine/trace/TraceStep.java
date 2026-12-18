package com.bumi.agropastura.engine.trace;

import java.util.List;
import java.util.Map;

/** Trace v2 entry: typed inputs, flags applied, and one output with unit. */
public record TraceStep(int seq, String step, String formula, Map<String, TraceValue> inputs,
                        List<String> flagsApplied, Double outputValue, String unit, String note) {
}
