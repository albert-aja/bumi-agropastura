package com.bumi.agropastura.engine;

import java.util.List;

/** A domain module (water, later livestock, ...) is just an ordered list of steps. */
public interface CalculationModule {
    String name();

    List<FormulaStep> steps();
}
