package com.bumi.agropastura.engine.modules.meat;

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
 * meat.carcass@1: advisory carcass yield & mass-balance calculation.
 * Shrunk LW -> HCW -> CCW -> saleable/bone/trim/offal (no double shrink after PROCESS_OUT).
 * Pure engine: zero DB, clock, or network.
 */
public class MeatCarcassModule extends TelemetryModule {

    public static final String KEY = "meat.carcass";
    public static final String SUBJECT = "lot";
    public static final String FLAG_MASS_MISMATCH = "MASS_BALANCE_MISMATCH";

    public record CarcassInput(
            Double liveWeightKg,
            Double liveShrinkPct,
            Double dressingPctOfShrunkLw,
            Double coolerShrinkPct,
            Double saleableYieldPct,
            Double bonePct,
            Double trimPct,
            Double offalPctOfShrunkLw,
            double massToleranceKg,
            Double actualHcwKg,
            Double actualCcwKg,
            Double actualSaleableKg,
            Double actualBoneKg,
            Double actualTrimKg,
            Double acceptedBuyerKg,
            Double totalCostIdr,
            boolean costComplete) {}

    public record CarcassOutput(
            BigDecimal shrunkLwKg,
            BigDecimal predictedHcwKg,
            BigDecimal predictedCcwKg,
            BigDecimal predictedSaleableKg,
            BigDecimal predictedBoneKg,
            BigDecimal predictedTrimKg,
            BigDecimal predictedOffalKg,
            BigDecimal massBalanceDeltaKg,
            BigDecimal costPerKgHcw,
            BigDecimal costPerKgCcw,
            List<String> flags,
            List<String> missing,
            boolean incomplete) {}

    private final CarcassInput in;
    private CarcassOutput out;

    public MeatCarcassModule(CarcassInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    public static CarcassOutput compute(CarcassInput in) {
        List<String> missing = new ArrayList<>();
        if (in.liveWeightKg() == null || in.liveWeightKg() <= 0) missing.add("live_weight_kg");
        if (in.liveShrinkPct() == null) missing.add("live_shrink_pct");
        if (in.dressingPctOfShrunkLw() == null) missing.add("dressing_pct_of_shrunk_lw");
        if (in.coolerShrinkPct() == null) missing.add("cooler_shrink_pct");
        if (in.saleableYieldPct() == null) missing.add("saleable_yield_pct");
        if (!missing.isEmpty()) {
            return new CarcassOutput(null, null, null, null, null, null, null, null, null, null,
                    List.of(), List.copyOf(missing), true);
        }

        double lwShrunk = in.liveWeightKg() * (1.0 - in.liveShrinkPct());
        double hcwPred = lwShrunk * in.dressingPctOfShrunkLw();
        double ccwPred = hcwPred * (1.0 - in.coolerShrinkPct());
        double salePred = ccwPred * in.saleableYieldPct();
        Double bonePred = in.bonePct() == null ? null : ccwPred * in.bonePct();
        Double trimPred = in.trimPct() == null ? null : ccwPred * in.trimPct();
        Double offalPred = in.offalPctOfShrunkLw() == null ? null : lwShrunk * in.offalPctOfShrunkLw();

        List<String> flags = new ArrayList<>();
        Double delta = null;
        if (in.actualCcwKg() != null && in.actualSaleableKg() != null
                && in.actualBoneKg() != null && in.actualTrimKg() != null) {
            delta = in.actualCcwKg() - (in.actualSaleableKg() + in.actualBoneKg() + in.actualTrimKg());
            if (Math.abs(delta) > in.massToleranceKg()) {
                flags.add(FLAG_MASS_MISMATCH);
            }
        } else if (bonePred != null && trimPred != null) {
            delta = ccwPred - (salePred + bonePred + trimPred);
            if (Math.abs(delta) > in.massToleranceKg()) {
                flags.add(FLAG_MASS_MISMATCH);
            }
        }

        BigDecimal costPerHcw = null, costPerCcw = null;
        if (in.costComplete() && in.totalCostIdr() != null) {
            double hcwDenom = in.actualHcwKg() != null && in.actualHcwKg() > 0 ? in.actualHcwKg() : hcwPred;
            double ccwDenom = in.actualCcwKg() != null && in.actualCcwKg() > 0 ? in.actualCcwKg() : ccwPred;
            if (hcwDenom > 0) costPerHcw = bd(in.totalCostIdr() / hcwDenom, 2);
            if (ccwDenom > 0) costPerCcw = bd(in.totalCostIdr() / ccwDenom, 2);
        }

        return new CarcassOutput(
                bd(lwShrunk, 3), bd(hcwPred, 3), bd(ccwPred, 3), bd(salePred, 3),
                bonePred == null ? null : bd(bonePred, 3),
                trimPred == null ? null : bd(trimPred, 3),
                offalPred == null ? null : bd(offalPred, 3),
                delta == null ? null : bd(delta, 3),
                costPerHcw, costPerCcw,
                List.copyOf(flags), List.of(), false);
    }

    private static BigDecimal bd(double v, int scale) {
        return Double.isFinite(v) ? BigDecimal.valueOf(v).setScale(scale, RoundingMode.HALF_UP) : null;
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(
                step("shrunk_live_weight", c -> {
                    out = compute(in);
                    if (out.incomplete()) {
                        c.skipV2("shrunk_live_weight", "missing: " + String.join(", ", out.missing()));
                        return;
                    }
                    c.step("shrunk_live_weight", "LW_shrunk = LW * (1 - shrink_pct)",
                            Map.of("LW", TraceValue.of(in.liveWeightKg(), "kg"),
                                    "shrink_pct", TraceValue.of(in.liveShrinkPct(), "-")),
                            List.of(), out.shrunkLwKg().doubleValue(), "kg");
                }),
                step("carcass_weights", c -> {
                    if (out.incomplete()) {
                        c.skipV2("carcass_weights", "missing required inputs");
                        return;
                    }
                    c.step("carcass_weights", "HCW = LW_shrunk * dressing_pct; CCW = HCW * (1 - s_cooler)",
                            Map.of("LW_shrunk", TraceValue.of(out.shrunkLwKg().doubleValue(), "kg"),
                                    "dressing_pct", TraceValue.of(in.dressingPctOfShrunkLw(), "-"),
                                    "s_cooler", TraceValue.of(in.coolerShrinkPct(), "-")),
                            out.flags(), out.predictedCcwKg().doubleValue(), "kg",
                            "no double shrink: cooler shrink ends at PROCESS_OUT");
                }));
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        CarcassOutput res = out != null ? out : compute(in);
        Map<String, Object> outputs = new LinkedHashMap<>();
        outputs.put("shrunkLwKg", res.shrunkLwKg());
        outputs.put("predictedHcwKg", res.predictedHcwKg());
        outputs.put("predictedCcwKg", res.predictedCcwKg());
        outputs.put("predictedSaleableKg", res.predictedSaleableKg());
        outputs.put("predictedBoneKg", res.predictedBoneKg());
        outputs.put("predictedTrimKg", res.predictedTrimKg());
        outputs.put("predictedOffalKg", res.predictedOffalKg());
        outputs.put("massBalanceDeltaKg", res.massBalanceDeltaKg());
        outputs.put("actualHcwKg", in.actualHcwKg());
        outputs.put("actualCcwKg", in.actualCcwKg());
        outputs.put("acceptedBuyerKg", in.acceptedBuyerKg());
        outputs.put("costPerKgHcw", res.costPerKgHcw());
        outputs.put("costPerKgCcw", res.costPerKgCcw());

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
