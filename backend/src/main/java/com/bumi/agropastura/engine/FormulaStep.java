package com.bumi.agropastura.engine;

/** One small, auditable calculation. Reads and writes the context and records a trace entry. */
public interface FormulaStep {
    String name();

    void apply(CalculationContext ctx);

    /** Steps that audit or report (not calculate) may still run after the run was halted. */
    default boolean runsWhenHalted() {
        return false;
    }
}
