package com.bumi.agropastura.engine;

import java.util.List;

/** A domain module (water, later livestock, ...) is just an ordered list of steps. */
public interface CalculationModule {
    String name();

    List<FormulaStep> steps();

    /** Trace format this module writes: 1 (TraceEntry) or 2 (TraceStep). */
    default int traceVersion() {
        return 1;
    }
}
