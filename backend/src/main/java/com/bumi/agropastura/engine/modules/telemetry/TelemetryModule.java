package com.bumi.agropastura.engine.modules.telemetry;

import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.CalculationModule;
import com.bumi.agropastura.engine.FormulaStep;

import java.util.Map;
import java.util.function.Consumer;

/** Base of the subject modules (telemetry.*, flora.*, hydraulics.*): Trace v2, pure, every threshold from the versioned config. */
public abstract class TelemetryModule implements CalculationModule {

    @Override
    public int traceVersion() {
        return 2;
    }

    public CalculationContext newContext() {
        return new CalculationContext();
    }

    public abstract TelemetryResult resultOf(CalculationContext ctx);

    protected static FormulaStep step(String name, Consumer<CalculationContext> body) {
        return new FormulaStep() {
            public String name() { return name; }
            public void apply(CalculationContext ctx) { body.accept(ctx); }
        };
    }

    /** Config keys are mandatory: a missing one is a configuration error, never a silent default. */
    protected static double num(Map<String, Object> c, String key) {
        if (c != null && c.get(key) instanceof Number n && Double.isFinite(n.doubleValue())) return n.doubleValue();
        throw new IllegalStateException("calc_config_versions.config is missing numeric key '" + key + "'");
    }

    protected static int whole(Map<String, Object> c, String key) {
        double v = num(c, key);
        if (v != Math.rint(v)) throw new IllegalStateException("calc config key '" + key + "' must be a whole number");
        return (int) v;
    }

    protected static double r(double v) {
        return CalculationContext.r(v);
    }
}
