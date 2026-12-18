package com.bumi.agropastura.engine;

import org.springframework.stereotype.Component;

import java.util.Map;

/** Runs a module's steps in order. Halted runs still list skipped steps in the trace. Pure: no DB, no crop names. */
@Component
public class CalculationEngine {

    public CalculationContext run(CalculationModule module, CalculationContext ctx) {
        for (FormulaStep step : module.steps()) {
            if (ctx.isHalted() && !step.runsWhenHalted()) {
                if (module.traceVersion() == 2) ctx.skipV2(step.name(), ctx.haltReason());
                else ctx.record(step.name(), "skipped", Map.of(), Map.of(), "skipped: " + ctx.haltReason());
            } else {
                step.apply(ctx);
            }
        }
        return ctx;
    }
}
