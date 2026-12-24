package com.bumi.agropastura.engine;

import com.bumi.agropastura.engine.trace.TraceStep;
import com.bumi.agropastura.engine.trace.TraceValue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Mutable state shared by the steps of one run. A value that is not known is simply ABSENT:
 * there is no default and no NaN. Steps must check has(...) before get(...).
 */
public class CalculationContext {

    private final Map<String, Double> values = new LinkedHashMap<>();
    private final Map<String, String> texts = new LinkedHashMap<>();
    private final Map<String, Object> flags = new LinkedHashMap<>();
    private final List<TraceEntry> trace = new ArrayList<>();
    private final List<TraceStep> traceV2 = new ArrayList<>();
    private final List<AlertDraft> alerts = new ArrayList<>();
    private String haltReason;

    public CalculationContext put(String key, double v) {
        values.put(key, v);
        return this;
    }

    /** Put only when known; null leaves the key absent. */
    public CalculationContext putIfKnown(String key, Double v) {
        if (v != null) values.put(key, v);
        return this;
    }

    public CalculationContext putText(String key, String v) {
        if (v != null) texts.put(key, v);
        return this;
    }

    public double get(String key) {
        Double v = values.get(key);
        if (v == null) throw new IllegalStateException("Missing value in context: " + key);
        return v;
    }

    public boolean has(String key) {
        return values.containsKey(key);
    }

    public String text(String key) {
        return texts.get(key);
    }

    public void flag(String key, Object value) {
        flags.put(key, value);
    }

    public void alert(AlertDraft a) {
        alerts.add(a);
    }

    /** Stop all later steps except those that declare runsWhenHalted(). */
    public void halt(String reason) {
        if (haltReason == null) haltReason = reason;
    }

    public boolean isHalted() {
        return haltReason != null;
    }

    public String haltReason() {
        return haltReason;
    }

    public void record(String step, String formula, Map<String, Object> in, Map<String, Object> out, String note) {
        trace.add(new TraceEntry(trace.size() + 1, step, formula, in, out, note));
    }

    /** Trace v2: one output with unit. Rejects NaN/Infinity anywhere (missing stays missing). */
    public void step(String step, String formula, Map<String, TraceValue> inputs, List<String> flagsApplied,
                     double outputValue, String unit) {
        step(step, formula, inputs, flagsApplied, outputValue, unit, null);
    }

    /** As above, with a note (e.g. which variant of a formula was used). */
    public void step(String step, String formula, Map<String, TraceValue> inputs, List<String> flagsApplied,
                     double outputValue, String unit, String note) {
        if (!Double.isFinite(outputValue)) throw new IllegalStateException("non-finite output in step " + step);
        for (TraceValue tv : inputs == null ? List.<TraceValue>of() : inputs.values()) {
            if (tv != null && tv.value() != null && !Double.isFinite(tv.value())) {
                throw new IllegalStateException("non-finite input in step " + step);
            }
        }
        traceV2.add(new TraceStep(traceV2.size() + 1, step, formula, inputs, flagsApplied, outputValue, unit, note));
    }

    /** Skipped-step entry for v2 modules. */
    public void skipV2(String step, String reason) {
        traceV2.add(new TraceStep(traceV2.size() + 1, step, "skipped", Map.of(), List.of(), null, null,
                "skipped: " + reason));
    }

    public List<TraceStep> traceV2() { return traceV2; }
    public Map<String, Double> values() { return values; }
    public Map<String, Object> flags() { return flags; }
    public List<TraceEntry> trace() { return trace; }
    public List<AlertDraft> alerts() { return alerts; }

    /** Round to 3 decimals so traces are stable and readable. */
    public static double r(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
