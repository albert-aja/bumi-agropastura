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
 * flora.yield@1: FAO-33 multiplicative stage yield forecast on separated transpiration (T_act / T_pot).
 * STRICT water_balance@2 REQUIREMENT (Decision D1): returns incomplete with
 * missing: ["water_balance_v2_transpiration"] when any day lacks v2 transpiration. NO single-ET fallback.
 */
public class FloraYieldModule extends TelemetryModule {

    public static final String KEY = "flora.yield";
    public static final String SUBJECT = "batch";
    public static final String FLAG_YIELD_DROP = "YIELD_FORECAST_DROP";
    public static final String MISSING_WB_V2 = "water_balance_v2_transpiration";

    public record StageTranspiration(String stage, double tActMm, double tPotMm, Double ky) {}

    public record YieldInput(
            Double ymKgHa,
            Double areaHa,
            boolean hasWaterBalanceV2Transpiration,
            List<StageTranspiration> stages,
            int heatStressDaysRolling,
            double heatDayPenaltyPct,
            double maxHeatPenaltyPct,
            double dropWarnRatio) {}

    public record YieldOutput(
            BigDecimal relativeYieldRatio,
            BigDecimal forecastYieldKgHa,
            BigDecimal forecastTotalYieldKg,
            BigDecimal heatPenaltyFraction,
            List<String> flags,
            List<String> missing,
            boolean incomplete) {}

    private final YieldInput in;
    private YieldOutput out;

    public FloraYieldModule(YieldInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    public static YieldOutput compute(YieldInput in) {
        List<String> missing = new ArrayList<>();
        if (in.ymKgHa() == null || in.ymKgHa() <= 0) missing.add("ym_kg_ha");
        if (!in.hasWaterBalanceV2Transpiration()) {
            missing.add(MISSING_WB_V2);
        }
        if (!missing.isEmpty()) {
            return new YieldOutput(null, null, null, null, List.of(), List.copyOf(missing), true);
        }

        double ratio = 1.0;
        if (in.stages() != null) {
            for (StageTranspiration s : in.stages()) {
                if (s.tPotMm() <= 0 || s.ky() == null) continue;
                double stageRatio = 1.0 - s.ky() * (1.0 - Math.min(1.0, Math.max(0.0, s.tActMm() / s.tPotMm())));
                stageRatio = Math.max(0.0, Math.min(1.0, stageRatio));
                ratio *= stageRatio;
            }
        }

        double penaltyFrac = Math.min(in.maxHeatPenaltyPct(), Math.max(0, in.heatStressDaysRolling()) * in.heatDayPenaltyPct()) / 100.0;
        double finalRatio = Math.max(0.0, Math.min(1.0, ratio * (1.0 - penaltyFrac)));
        double yieldKgHa = in.ymKgHa() * finalRatio;
        BigDecimal totalKg = in.areaHa() != null && in.areaHa() > 0
                ? BigDecimal.valueOf(yieldKgHa * in.areaHa()).setScale(1, RoundingMode.HALF_UP)
                : null;

        List<String> flags = new ArrayList<>();
        if (finalRatio < in.dropWarnRatio()) {
            flags.add(FLAG_YIELD_DROP);
        }

        return new YieldOutput(
                BigDecimal.valueOf(finalRatio).setScale(4, RoundingMode.HALF_UP),
                BigDecimal.valueOf(yieldKgHa).setScale(1, RoundingMode.HALF_UP),
                totalKg,
                BigDecimal.valueOf(penaltyFrac).setScale(4, RoundingMode.HALF_UP),
                List.copyOf(flags),
                List.of(),
                false);
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(step("fao33_yield", c -> {
            out = compute(in);
            if (out.incomplete()) {
                c.skipV2("fao33_yield", "missing required inputs: " + String.join(", ", out.missing()));
                return;
            }
            c.step("fao33_yield", "Ya/Ym = prod(1 - Ky*(1 - sum(T_act)/sum(T_pot))) * (1 - p_heat)",
                    Map.of("Ym", TraceValue.of(in.ymKgHa(), "kg/ha"),
                            "heat_days", TraceValue.of(in.heatStressDaysRolling(), "d"),
                            "heat_penalty", TraceValue.of(out.heatPenaltyFraction().doubleValue(), "-")),
                    out.flags(), out.relativeYieldRatio().doubleValue(), "-",
                    "strict water_balance@2 transpiration ratio");
        }));
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        YieldOutput res = out != null ? out : compute(in);
        Map<String, Object> outputs = new LinkedHashMap<>();
        outputs.put("relativeYieldRatio", res.relativeYieldRatio());
        outputs.put("forecastYieldKgHa", res.forecastYieldKgHa());
        outputs.put("forecastTotalYieldKg", res.forecastTotalYieldKg());
        outputs.put("heatPenaltyFraction", res.heatPenaltyFraction());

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
