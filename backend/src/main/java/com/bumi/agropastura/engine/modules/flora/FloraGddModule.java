package com.bumi.agropastura.engine.modules.flora;

import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.engine.trace.TraceValue;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * flora.gdd@1: daily and cumulative Growing Degree Days per batch.
 * GDD_day = max(0, (min(T_max, T_upper) + T_min) / 2 - T_base).
 * Pure engine: zero DB, clock, or network. Advisory only (never mutates batch stage).
 */
public class FloraGddModule extends TelemetryModule {

    public static final String KEY = "flora.gdd";
    public static final String SUBJECT = "batch";
    public static final String FLAG_STAGE_DUE = "STAGE_TRANSITION_DUE";
    public static final String FLAG_HARVEST_OPEN = "HARVEST_WINDOW_OPEN";

    public record GddInput(
            boolean hasGddParams,
            Double tBaseC,
            Double tUpperC,
            Map<String, Double> stageThresholdsGdd,
            Double harvestWindowGdd,
            String currentStage,
            Double tMaxC,
            Double tMinC,
            boolean isStartDay,
            Double priorGddCum) {}

    public record GddOutput(
            boolean skipped,
            BigDecimal gddDay,
            BigDecimal gddCum,
            BigDecimal targetGdd,
            BigDecimal remainingGdd,
            List<String> flags,
            List<String> missing,
            boolean incomplete) {
        public GddOutput(
                boolean skipped,
                BigDecimal gddDay,
                BigDecimal gddCum,
                List<String> flags,
                List<String> missing,
                boolean incomplete) {
            this(skipped, gddDay, gddCum, null, null, flags, missing, incomplete);
        }
    }

    private final GddInput in;
    private GddOutput out;

    public FloraGddModule(GddInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    public static GddOutput compute(GddInput in) {
        if (!in.hasGddParams()) {
            return new GddOutput(true, null, null, List.of(), List.of(), false);
        }
        List<String> missing = new ArrayList<>();
        if (in.tBaseC() == null) missing.add("t_base_c");
        if (in.tMaxC() == null) missing.add("temp_max_c");
        if (in.tMinC() == null) missing.add("temp_min_c");
        if (!in.isStartDay() && in.priorGddCum() == null) missing.add("prior_gdd_cum");
        if (!missing.isEmpty()) {
            return new GddOutput(false, null, null, List.of(), List.copyOf(missing), true);
        }

        double tMaxEff = in.tUpperC() != null ? Math.min(in.tMaxC(), in.tUpperC()) : in.tMaxC();
        double rawDay = (tMaxEff + in.tMinC()) / 2.0 - in.tBaseC();
        double day = Math.max(0.0, rawDay);
        double open = in.isStartDay() ? 0.0 : in.priorGddCum();
        double cum = open + day;

        List<String> flags = new ArrayList<>();
        if (in.stageThresholdsGdd() != null && in.currentStage() != null) {
            Double curThresh = in.stageThresholdsGdd().get(in.currentStage());
            if (curThresh != null && cum >= curThresh) {
                flags.add(FLAG_STAGE_DUE);
            }
        }
        if (in.harvestWindowGdd() != null && cum >= in.harvestWindowGdd()) {
            flags.add(FLAG_HARVEST_OPEN);
        }

        BigDecimal targetGdd = null;
        BigDecimal remainingGdd = null;
        if (in.harvestWindowGdd() != null && Double.isFinite(in.harvestWindowGdd())) {
            targetGdd = BigDecimal.valueOf(in.harvestWindowGdd()).setScale(2, RoundingMode.HALF_UP);
            remainingGdd = BigDecimal.valueOf(Math.max(0.0, in.harvestWindowGdd() - cum)).setScale(2, RoundingMode.HALF_UP);
        }

        return new GddOutput(
                false,
                BigDecimal.valueOf(day).setScale(2, RoundingMode.HALF_UP),
                BigDecimal.valueOf(cum).setScale(2, RoundingMode.HALF_UP),
                targetGdd,
                remainingGdd,
                List.copyOf(flags),
                List.of(),
                false);
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(
                step("gdd_day", c -> {
                    out = compute(in);
                    if (out.skipped()) {
                        c.skipV2("gdd_day", "crop profile omits GDD parameters");
                        return;
                    }
                    if (out.incomplete()) {
                        c.skipV2("gdd_day", "missing required inputs: " + String.join(", ", out.missing()));
                        return;
                    }
                    Map<String, TraceValue> inputs = new LinkedHashMap<>();
                    inputs.put("T_max", TraceValue.of(in.tMaxC(), "°C"));
                    inputs.put("T_min", TraceValue.of(in.tMinC(), "°C"));
                    inputs.put("T_base", TraceValue.of(in.tBaseC(), "°C"));
                    if (in.tUpperC() != null) inputs.put("T_upper", TraceValue.of(in.tUpperC(), "°C"));
                    c.step("gdd_day", "max(0, (min(T_max, T_upper) + T_min) / 2 - T_base)",
                            inputs, List.of(), out.gddDay().doubleValue(), "°C·d");
                }),
                step("gdd_cumulative", c -> {
                    if (out.skipped()) {
                        c.skipV2("gdd_cumulative", "crop profile omits GDD parameters");
                        return;
                    }
                    if (out.incomplete()) {
                        c.skipV2("gdd_cumulative", "previous or daily GDD incomplete");
                        return;
                    }
                    double open = in.isStartDay() ? 0.0 : in.priorGddCum();
                    c.step("gdd_cumulative", "GDD_cum = GDD_prior + GDD_day",
                            Map.of("GDD_prior", TraceValue.of(open, "°C·d"),
                                    "GDD_day", TraceValue.of(out.gddDay().doubleValue(), "°C·d")),
                            out.flags(), out.gddCum().doubleValue(), "°C·d");
                }));
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        GddOutput res = out != null ? out : compute(in);
        Map<String, Object> outputs = new LinkedHashMap<>();
        outputs.put("skipped", res.skipped());
        outputs.put("gddDay", res.gddDay());
        outputs.put("gddCum", res.gddCum());
        outputs.put("targetGdd", res.targetGdd());
        outputs.put("remainingGdd", res.remainingGdd());
        outputs.put("stage", in.currentStage());

        Map<String, Object> flags = new LinkedHashMap<>();
        flags.put("alertCodes", res.flags());

        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", !res.incomplete());
        completeness.put("missing", res.missing());

        return new TelemetryResult(
                res.incomplete() ? TelemetryResult.INCOMPLETE : TelemetryResult.ACCEPTED,
                outputs, flags, completeness, Set.of());
    }
}
