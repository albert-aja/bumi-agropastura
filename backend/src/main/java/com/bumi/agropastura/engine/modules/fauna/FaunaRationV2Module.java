package com.bumi.agropastura.engine.modules.fauna;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.trace.TraceValue;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * fauna.ration@2: every fauna.ration@1 step (appetite, feed runway, conversion) plus dry matter, crude protein and
 * energy. The target is what the herd's ration plan would supply at the heat-adjusted intake; the actual is what the
 * logged wet kg supplied. CP, ME and TDN are on a dry-matter basis. A missing value is never read as 0: without
 * dry matter the run is incomplete, and a nutrient that is missing for any feed item is not judged.
 */
public class FaunaRationV2Module extends TelemetryModule {

    public static final String DMI = "DMI_DEFICIT";
    public static final String PROTEIN = "PROTEIN_DEFICIT";
    public static final String ENERGY = "ENERGY_DEFICIT";

    /** Latest feed_nutrient_specs row of an item on the calculated day. Every figure may be null. */
    public record NutrientSpec(Double dryMatterPct, Double crudeProteinPct, Double meMjKg, Double tdnPct) {}

    /** Wet kg of one feed item logged on the calculated day. */
    public record Fed(String itemId, String itemCode, double wetKg) {}

    public record Tolerances(double dmiPct, double proteinPct, double energyPct) {
        public static Tolerances from(Map<String, Object> config) {
            return new Tolerances(num(config, "dmi_deficit_warn_pct"), num(config, "cp_deficit_warn_pct"),
                    num(config, "energy_deficit_warn_pct"));
        }
    }

    /**
     * @param specs         by item id; an item without a spec has no entry
     * @param fed           feedings of the day that name a feed item
     * @param unlinkedToday true when a feeding of the day names no feed item, so it cannot be converted
     */
    public record NutrientInput(Map<String, NutrientSpec> specs, List<Fed> fed, boolean unlinkedToday,
                                Tolerances tolerances) {
        public NutrientInput {
            specs = Map.copyOf(specs);
            fed = List.copyOf(fed);
        }
    }

    private final FaunaRationModule.RationInput ration;
    private final FaunaRationModule base;
    private final NutrientInput in;
    private final Set<String> evaluated = new LinkedHashSet<>();
    private final Map<String, Object> figures = new LinkedHashMap<>();

    public FaunaRationV2Module(FaunaRationModule.RationInput ration, NutrientInput in) {
        this.ration = ration;
        this.base = new FaunaRationModule(ration);
        this.in = in;
    }

    @Override
    public String name() {
        return FaunaRationModule.KEY;
    }

    @Override
    public List<FormulaStep> steps() {
        List<FormulaStep> steps = new ArrayList<>(base.steps());
        // null only under @3, for a herd whose feed has no nutrient spec
        if (in != null) steps.add(step("nutrient_balance", this::nutrients));
        return steps;
    }

    private void nutrients(CalculationContext ctx) {
        evaluated.clear();
        figures.clear();

        Map<String, String> codes = new LinkedHashMap<>();
        ration.items().forEach(i -> codes.put(i.itemId(), i.itemCode()));
        in.fed().forEach(f -> codes.putIfAbsent(f.itemId(), f.itemCode()));

        List<String> missing = new ArrayList<>();
        codes.forEach((id, code) -> {
            NutrientSpec s = in.specs().get(id);
            if (s == null || s.dryMatterPct() == null) missing.add("dry_matter_pct missing for feed item " + code);
        });
        if (in.unlinkedToday()) missing.add("a feeding of the day is not linked to a feed item");
        if (!missing.isEmpty()) {
            ctx.flag("status", "DATA_INCOMPLETE");
            ctx.flag("missingInputs", missing);
            ctx.skipV2("nutrient_balance", String.join("; ", missing));
            ctx.halt(String.join("; ", missing));
            return;
        }

        FaunaRationModule.DayInput today = ration.today();
        double heat = switch (today.heat()) {
            case CRITICAL -> ration.config().criticalFactor();
            case MILD -> ration.config().mildFactor();
            default -> 1.0;
        };
        // kg of each item: planned (heads x plan x heat) and logged
        Map<String, Double> planned = new LinkedHashMap<>();
        ration.items().forEach(i -> planned.merge(i.itemId(), ration.headCount() * i.kgPerHeadDay() * heat
                * today.stageFactor(), Double::sum));
        Map<String, Double> actual = null;
        if (today.actualKg() != null) {
            actual = new LinkedHashMap<>();
            for (Fed f : in.fed()) actual.merge(f.itemId(), f.wetKg(), Double::sum);
        }

        Balance dm = balance(ctx, planned, actual, s -> 1.0, "dmiKg", "targetDmiKg",
                "Σ wet_kg · dry_matter_pct / 100", "kg DM");
        judge(ctx, dm, DMI, in.tolerances().dmiPct(), "Dry matter intake");
        if (dm.actual() == null) ctx.skipV2("actual_dry_matter", "no feeding logged on " + today.date());

        if (all(codes, NutrientSpec::crudeProteinPct)) {
            Balance cp = balance(ctx, planned, actual, s -> s.crudeProteinPct() / 100, "cpKg", "targetCpKg",
                    "Σ DM_kg · crude_protein_pct / 100", "kg CP");
            judge(ctx, cp, PROTEIN, in.tolerances().proteinPct(), "Crude protein intake");
            if (cp.actual() != null && dm.actual() > 0) figures.put("cpPctDm", r(cp.actual() / dm.actual() * 100));
        } else {
            ctx.skipV2("crude_protein", "crude_protein_pct is missing for a feed item");
        }

        if (all(codes, NutrientSpec::meMjKg)) {
            figures.put("energyBasis", "ME");
            judge(ctx, balance(ctx, planned, actual, NutrientSpec::meMjKg, "meMj", "targetMeMj",
                    "Σ DM_kg · metabolizable_energy_mj_kg", "MJ"), ENERGY, in.tolerances().energyPct(),
                    "Metabolizable energy intake");
        } else if (all(codes, NutrientSpec::tdnPct)) {
            figures.put("energyBasis", "TDN");
            judge(ctx, balance(ctx, planned, actual, s -> s.tdnPct() / 100, "tdnKg", "targetTdnKg",
                    "Σ DM_kg · tdn_pct / 100", "kg TDN"), ENERGY, in.tolerances().energyPct(), "TDN intake");
        } else {
            ctx.skipV2("energy", "neither ME nor TDN is known for every feed item");
        }
    }

    private boolean all(Map<String, String> codes, Function<NutrientSpec, Double> field) {
        return !codes.isEmpty() && codes.keySet().stream().allMatch(id -> field.apply(in.specs().get(id)) != null);
    }

    private record Balance(double target, Double actual) {}

    private Balance balance(CalculationContext ctx, Map<String, Double> planned, Map<String, Double> actual,
                            Function<NutrientSpec, Double> perKgDm, String actualKey, String targetKey,
                            String formula, String unit) {
        double target = supply(planned, perKgDm);
        figures.put(targetKey, r(target));
        ctx.step(targetKey, formula + " over the ration plan · heads · f_temp",
                Map.of("wetKg", value(planned, "lvs_ration_plans")), List.of(), r(target), unit);
        if (actual == null) return new Balance(target, null);
        double got = supply(actual, perKgDm);
        figures.put(actualKey, r(got));
        ctx.step(actualKey, formula + " over the logged feedings",
                Map.of("wetKg", value(actual, "livestock_events")), List.of(), r(got), unit);
        return new Balance(target, got);
    }

    private static TraceValue value(Map<String, Double> wetKg, String source) {
        return new TraceValue(r(wetKg.values().stream().mapToDouble(Double::doubleValue).sum()), "kg", source, null);
    }

    private double supply(Map<String, Double> wetKg, Function<NutrientSpec, Double> perKgDm) {
        double sum = 0;
        for (var e : wetKg.entrySet()) {
            NutrientSpec s = in.specs().get(e.getKey());
            sum += e.getValue() * s.dryMatterPct() / 100 * perKgDm.apply(s);
        }
        return sum;
    }

    /** Only a finished day with a logged feeding and a positive target decides a deficit. */
    private void judge(CalculationContext ctx, Balance b, String code, double tolerancePct, String what) {
        if (!ration.dayClosed() || b.actual() == null || !(b.target() > 0)) {
            ctx.skipV2(code, !ration.dayClosed() ? "the day is not over" : "nothing to compare");
            return;
        }
        evaluated.add(code);
        double floor = b.target() * (1 - tolerancePct / 100);
        boolean short_ = b.actual() < floor;
        ctx.step(code, "actual < target · (1 - tolerance_pct / 100)",
                Map.of("tolerance_pct", new TraceValue(tolerancePct, "%", "calc_config", "placeholder")),
                short_ ? List.of(code) : List.of(), r(floor), "floor");
        if (!short_) return;
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("actual", r(b.actual()));
        details.put("target", r(b.target()));
        details.put("tolerancePct", tolerancePct);
        ctx.alert(new AlertDraft(code, AlertDraft.WARNING, what + " is more than " + Math.round(tolerancePct)
                + "% below what the ration plan supplies: check the feeding. Advisory only, not a diagnosis.",
                details));
    }

    @Override
    public TelemetryResult resultOf(CalculationContext ctx) {
        TelemetryResult b = base.resultOf(ctx);
        Map<String, Object> out = new LinkedHashMap<>(b.outputs());
        out.put("rationModel", "v2");
        out.putAll(figures);
        Set<String> decided = new LinkedHashSet<>(b.evaluatedCodes());
        // an incomplete run can still have fired a @1 alert: it must update the live one, not open a second
        ctx.alerts().forEach(a -> decided.add(a.code()));
        if (b.accepted()) {
            decided.addAll(evaluated);
            if (ration.noFeedReason() != null || ration.headCount() <= 0) decided.addAll(List.of(DMI, PROTEIN, ENERGY));
        }
        return new TelemetryResult(b.acceptance(), out, b.flags(), b.completeness(), decided);
    }
}
