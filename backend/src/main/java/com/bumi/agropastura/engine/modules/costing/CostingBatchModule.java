package com.bumi.agropastura.engine.modules.costing;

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
 * costing.batch@1: lifecycle unit-cost rollup, break-even floor price (P_breakeven),
 * QUOTE_BELOW_BREAKEVEN and NEGATIVE_MARGIN guardrails.
 * - No double-counting of internal transfers or equipment logs linked to inv_ledger.
 * - By-product revenue is tracked separately and NEVER silently subtracted from primary cost.
 * - Zero banking/payment disbursement; strictly MANAGER+ visibility.
 * Pure engine: zero DB, clock, or network.
 */
public class CostingBatchModule extends TelemetryModule {

    public static final String KEY = "costing.batch";
    public static final String SUBJECT = "batch";

    public static final String FLAG_NEGATIVE_MARGIN = "NEGATIVE_MARGIN";
    public static final String FLAG_QUOTE_BELOW_BREAKEVEN = "QUOTE_BELOW_BREAKEVEN";

    public record CostingInput(
            Double stockCost,
            Double laborCost,
            Double equipmentCost,
            Double internalTransfersCost,
            Double coldStorageCost,
            Double directExpensesCost,
            Double overheadCost,
            Double outputKg,
            Double primaryRevenue,
            Double byProductRevenue,
            Double quotedPricePerKg,
            double targetMarginPct,
            String currency,
            List<String> missingReasons) {}

    public record CostingOutput(
            BigDecimal totalCost,
            BigDecimal unitCostPerKg,
            BigDecimal breakevenPricePerKg,
            BigDecimal primaryRevenue,
            BigDecimal byProductRevenue,
            BigDecimal marginAmount,
            BigDecimal marginPct,
            String currency,
            List<String> flags,
            List<String> missing,
            boolean incomplete) {}

    private final CostingInput in;
    private CostingOutput out;

    public CostingBatchModule(CostingInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    public static CostingOutput compute(CostingInput in) {
        String curr = in.currency() == null || in.currency().isBlank() ? "IDR" : in.currency();
        List<String> missing = new ArrayList<>();
        if (in.missingReasons() != null) missing.addAll(in.missingReasons());
        if (in.stockCost() == null) missing.add("stock_cost");
        if (in.laborCost() == null) missing.add("labor_cost");
        if (in.equipmentCost() == null) missing.add("equipment_cost");
        if (in.internalTransfersCost() == null) missing.add("internal_transfers_cost");
        if (in.coldStorageCost() == null) missing.add("cold_storage_cost");
        if (in.directExpensesCost() == null) missing.add("direct_expenses_cost");
        if (in.overheadCost() == null) missing.add("overhead_cost");

        if (!missing.isEmpty()) {
            return new CostingOutput(null, null, null,
                    bdNullable(in.primaryRevenue(), 2),
                    bdNullable(in.byProductRevenue(), 2),
                    null, null, curr,
                    List.of(), missing.stream().distinct().toList(), true);
        }

        // Primary cost NEVER silently discounted by by-product revenue.
        double total = in.stockCost() + in.laborCost() + in.equipmentCost()
                + in.internalTransfersCost() + in.coldStorageCost()
                + in.directExpensesCost() + in.overheadCost();

        List<String> flags = new ArrayList<>();
        BigDecimal unitCost = null;
        BigDecimal breakeven = null;
        if (in.outputKg() != null && in.outputKg() > 0.0) {
            double u = total / in.outputKg();
            double be = u * (1.0 + Math.max(0.0, in.targetMarginPct()) / 100.0);
            unitCost = bd(u, 4);
            breakeven = bd(be, 4);
            if (in.quotedPricePerKg() != null && in.quotedPricePerKg() < be) {
                flags.add(FLAG_QUOTE_BELOW_BREAKEVEN);
            }
        }

        BigDecimal margin = null;
        BigDecimal marginPct = null;
        if (in.primaryRevenue() != null) {
            double m = in.primaryRevenue() - total;
            margin = bd(m, 2);
            if (in.primaryRevenue() > 0.0) {
                marginPct = bd((m / in.primaryRevenue()) * 100.0, 2);
                if (m < 0.0) {
                    flags.add(FLAG_NEGATIVE_MARGIN);
                }
            }
        }

        return new CostingOutput(
                bd(total, 2),
                unitCost,
                breakeven,
                bdNullable(in.primaryRevenue(), 2),
                bdNullable(in.byProductRevenue(), 2),
                margin,
                marginPct,
                curr,
                List.copyOf(flags),
                List.of(),
                false);
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(
                step("total_cost", this::stepTotalCost),
                step("unit_cost", this::stepUnitCost),
                step("margin", this::stepMargin));
    }

    private void stepTotalCost(CalculationContext c) {
        out = compute(in);
        if (out.incomplete()) {
            c.skipV2("total_cost", "missing: " + String.join(", ", out.missing()));
            return;
        }
        c.step("total_cost",
                "C_total = stock + labor + equip + transfers + cold + direct_exp + overhead",
                Map.of("stock", TraceValue.of(in.stockCost(), out.currency()),
                        "labor", TraceValue.of(in.laborCost(), out.currency()),
                        "cold", TraceValue.of(in.coldStorageCost(), out.currency())),
                out.flags(), out.totalCost().doubleValue(), out.currency(),
                "by-product revenue kept separate (not discounted from primary cost)");
    }

    private void stepUnitCost(CalculationContext c) {
        if (out.incomplete()) {
            c.skipV2("unit_cost", "incomplete cost inputs");
            return;
        }
        if (in.outputKg() == null || in.outputKg() <= 0.0) {
            c.skipV2("unit_cost", "no harvested output_kg yet");
            return;
        }
        c.step("unit_cost", "c_unit = C_total / output_kg; P_breakeven = c_unit * (1 + target_margin_pct/100)",
                Map.of("output_kg", TraceValue.of(in.outputKg(), "kg"),
                        "p_breakeven", TraceValue.of(out.breakevenPricePerKg().doubleValue(), out.currency() + "/kg")),
                out.flags(), out.unitCostPerKg().doubleValue(), out.currency() + "/kg");
    }

    private void stepMargin(CalculationContext c) {
        if (out.incomplete()) {
            c.skipV2("margin", "incomplete cost inputs");
            return;
        }
        if (in.primaryRevenue() == null) {
            c.skipV2("margin", "no revenue postings yet");
            return;
        }
        c.step("margin", "M = R_primary - C_total",
                Map.of("revenue_primary", TraceValue.of(in.primaryRevenue(), out.currency())),
                out.flags(), out.marginAmount().doubleValue(), out.currency());
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        CostingOutput res = out != null ? out : compute(in);
        Map<String, Object> outputs = new LinkedHashMap<>();
        outputs.put("totalCost", res.totalCost());
        outputs.put("unitCostPerKg", res.unitCostPerKg());
        outputs.put("breakevenPricePerKg", res.breakevenPricePerKg());
        outputs.put("primaryRevenue", res.primaryRevenue());
        outputs.put("byProductRevenue", res.byProductRevenue());
        outputs.put("marginAmount", res.marginAmount());
        outputs.put("marginPct", res.marginPct());
        outputs.put("currency", res.currency());

        Map<String, Object> flags = new LinkedHashMap<>();
        flags.put("alertCodes", res.flags());

        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", !res.incomplete());
        completeness.put("missing", res.missing());
        completeness.put("resultQuality", res.incomplete() ? "incomplete" : "measured");

        return new TelemetryResult(
                res.incomplete() ? TelemetryResult.INCOMPLETE : TelemetryResult.ACCEPTED,
                outputs, flags, completeness, Set.of());
    }

    private static BigDecimal bd(double v, int scale) {
        return Double.isFinite(v) ? BigDecimal.valueOf(v).setScale(scale, RoundingMode.HALF_UP) : null;
    }

    private static BigDecimal bdNullable(Double v, int scale) {
        return v == null ? null : bd(v, scale);
    }
}
