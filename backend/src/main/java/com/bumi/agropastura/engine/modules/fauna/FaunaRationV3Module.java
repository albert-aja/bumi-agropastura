package com.bumi.agropastura.engine.modules.fauna;

import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.engine.trace.TraceValue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * fauna.ration@3: fauna.ration@2 with the planned amount also multiplied by the herd's pregnancy and lactation factor.
 * The factor of each day arrives in {@link FaunaRationModule.DayInput}; this module adds it to the trace and outputs.
 */
public class FaunaRationV3Module extends FaunaRationV2Module {

    /** Head counts of the calculated day and the configured factors; a null factor is switched off. */
    public record Stage(long heads, int latePregnant, int lactating, Double latePregnancyFactor,
                        Double lactationFactor) {
        public double factor() {
            return herdStageFactor((int) heads, latePregnant, lactating, latePregnancyFactor, lactationFactor);
        }
    }

    private final Stage stage;

    /** @param nutrients null when no feed item of the herd has a nutrient spec: nutrients are then not judged */
    public FaunaRationV3Module(FaunaRationModule.RationInput ration, NutrientInput nutrients, Stage stage) {
        super(ration, nutrients);
        this.stage = stage;
    }

    /**
     * f_stage = (n_late · f_late + n_lact · f_lact + (N − n_late − n_lact)) / N. A dam that is both late-pregnant and
     * lactating must be counted once by the caller, with the higher factor. A null factor counts as 1.
     */
    public static double herdStageFactor(int heads, int latePregnant, int lactating, Double latePregnancyFactor,
                                         Double lactationFactor) {
        if (heads <= 0) return 1.0;
        // more recorded dams than head on the books must not push the factor past its setting
        int late = Math.min(Math.max(0, latePregnant), heads);
        int lact = Math.min(Math.max(0, lactating), heads - late);
        return (late * or1(latePregnancyFactor) + lact * or1(lactationFactor) + (heads - late - lact)) / heads;
    }

    private static double or1(Double factor) {
        return factor == null ? 1.0 : factor;
    }

    @Override
    public List<FormulaStep> steps() {
        List<FormulaStep> steps = new ArrayList<>();
        steps.add(step("stage_factor", this::traceStage));
        steps.addAll(super.steps());
        return steps;
    }

    private void traceStage(CalculationContext ctx) {
        ctx.step("stage_factor", "(n_late · f_late + n_lact · f_lact + (N − n_late − n_lact)) / N",
                Map.of("N", new TraceValue((double) stage.heads(), "head", "livestock_events", null),
                        "n_late", new TraceValue((double) stage.latePregnant(), "head", "lvs_pregnancy_checks", null),
                        "n_lact", new TraceValue((double) stage.lactating(), "head", "livestock_events", null),
                        "f_late", new TraceValue(or1(stage.latePregnancyFactor()), "-", "calc_config", null),
                        "f_lact", new TraceValue(or1(stage.lactationFactor()), "-", "calc_config", null)),
                List.of(), Math.round(stage.factor() * 1000) / 1000.0, "-");
    }

    @Override
    public TelemetryResult resultOf(CalculationContext ctx) {
        TelemetryResult b = super.resultOf(ctx);
        Map<String, Object> out = new LinkedHashMap<>(b.outputs());
        out.put("rationModel", "v3");
        out.put("stageFactor", Math.round(stage.factor() * 1000) / 1000.0);
        out.put("latePregnantHeads", stage.latePregnant());
        out.put("lactatingHeads", stage.lactating());
        return new TelemetryResult(b.acceptance(), out, b.flags(), b.completeness(), b.evaluatedCodes());
    }
}
