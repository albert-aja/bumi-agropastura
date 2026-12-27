package com.bumi.agropastura.engine.modules.fauna;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.engine.trace.TraceValue;

import java.util.*;

/**
 * fauna.stocking@1: share of a pen's floor used by all the groups in it. Each group counts its head or its biomass
 * against its own species limit, and the shares add up. An operational advisory.
 */
public class FaunaStockingModule extends TelemetryModule {

    public static final String KEY = "fauna.stocking";
    public static final String WARN = "OVERCROWDING_WARN";
    public static final String SPLIT = "BATCH_SPLIT_DUE";
    public static final String PER_HEAD = "head_per_m2";
    public static final String PER_KG = "kg_per_m2";

    /** @param avgWeightKg average of the latest group weighing; null when never weighed */
    public record Group(String groupId, String code, String species, long headCount, Double avgWeightKg,
                        String thresholdKey) {
        public Group(String groupId, String code, String species, long headCount, Double avgWeightKg) {
            this(groupId, code, species, headCount, avgWeightKg, null);
        }
    }

    public record SpeciesLimit(String unit, double maxDensity) {}

    public record StockingConfig(double warnUtilization, double splitUtilization, Map<String, SpeciesLimit> species) {
        @SuppressWarnings("unchecked")
        public static StockingConfig from(Map<String, Object> c) {
            double warn = num(c, "warn_utilization"), split = num(c, "split_utilization");
            if (!(warn > 0 && split >= warn)) {
                throw new IllegalStateException("need 0 < warn_utilization <= split_utilization");
            }
            if (!(c.get("species") instanceof Map<?, ?> m)) {
                throw new IllegalStateException("calc_config_versions.config is missing 'species'");
            }
            Map<String, SpeciesLimit> species = new TreeMap<>();
            m.forEach((name, value) -> {
                Map<String, Object> v = (Map<String, Object>) value;
                Object unit = v.get("unit");
                double max = num(v, "max_density");
                if (!(PER_HEAD.equals(unit) || PER_KG.equals(unit)) || max <= 0) {
                    throw new IllegalStateException("bad stocking limit for species " + name);
                }
                species.put((String) name, new SpeciesLimit((String) unit, max));
            });
            return new StockingConfig(warn, split, species);
        }
    }

    /** @param areaM2 null when the pen was never measured; @param groups the groups with animals in the pen */
    public record StockingInput(Double areaM2, List<Group> groups, StockingConfig config) {
        public StockingInput {
            groups = groups.stream().filter(g -> g.headCount() > 0).toList();
        }
    }

    private final StockingInput in;
    private final List<Map<String, Object>> breakdown = new ArrayList<>();

    public FaunaStockingModule(StockingInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(totals(), utilization(), alerts());
    }

    private FormulaStep totals() {
        return step("pen_totals", ctx -> {
            long heads = in.groups().stream().mapToLong(Group::headCount).sum();
            ctx.put("totalHeads", heads);
            ctx.step("total_heads", "sum of head count over the groups in the pen", Map.of(), List.of(), heads, "head");
            if (in.groups().stream().allMatch(g -> g.avgWeightKg() != null)) {
                double kg = in.groups().stream().mapToDouble(g -> g.headCount() * g.avgWeightKg()).sum();
                ctx.put("totalBiomassKg", kg);
                ctx.step("total_biomass_kg", "sum of head count x average weight", Map.of(), List.of(), r(kg), "kg");
            } else {
                ctx.skipV2("total_biomass_kg", "a group was never weighed");
            }
            if (in.areaM2() == null) return;
            ctx.put("headPerM2", heads / in.areaM2());
            if (ctx.has("totalBiomassKg")) ctx.put("kgPerM2", ctx.get("totalBiomassKg") / in.areaM2());
        });
    }

    private FormulaStep utilization() {
        return step("utilization", ctx -> {
            breakdown.clear();
            List<String> missing = new ArrayList<>();
            if (in.areaM2() == null) missing.add("pen area_m2");
            double sum = 0;
            for (Group g : in.groups()) {
                String key = g.thresholdKey() != null ? g.thresholdKey() : g.species();
                SpeciesLimit limit = in.config().species().get(key);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("groupId", g.groupId());
                row.put("code", g.code());
                row.put("species", g.species());
                if (g.thresholdKey() != null) row.put("thresholdKey", g.thresholdKey());
                row.put("headCount", g.headCount());
                row.put("avgWeightKg", g.avgWeightKg());
                breakdown.add(row);
                if (limit == null) {
                    missing.add("stocking limit for species " + key);
                    continue;
                }
                row.put("unit", limit.unit());
                row.put("maxDensity", limit.maxDensity());
                boolean byWeight = PER_KG.equals(limit.unit());
                if (byWeight && g.avgWeightKg() == null) {
                    missing.add("group weighing of " + g.code());
                    continue;
                }
                if (in.areaM2() == null) continue;
                double load = byWeight ? g.headCount() * g.avgWeightKg() : g.headCount();
                double capacity = in.areaM2() * limit.maxDensity();
                double share = load / capacity;
                sum += share;
                row.put("load", r(load));
                row.put("capacity", r(capacity));
                row.put("utilization", r(share));
                Map<String, TraceValue> tin = new LinkedHashMap<>();
                tin.put("load", new TraceValue(r(load), byWeight ? "kg" : "head", "livestock_events", null));
                tin.put("area_m2", new TraceValue(in.areaM2(), "m2", "livestock_pens", null));
                tin.put("max_density", new TraceValue(limit.maxDensity(), limit.unit(), "calc_config", null));
                ctx.step("utilization[" + g.code() + "]", "load / (area_m2 x max_density)", tin, List.of(),
                        r(share), "-");
            }
            if (!missing.isEmpty()) {
                ctx.flag("status", "DATA_INCOMPLETE");
                ctx.flag("missingInputs", missing);
                ctx.halt("missing " + String.join(", ", missing));
                return;
            }
            ctx.put("utilizationRatio", sum);
            ctx.step("utilization_ratio", "sum of group utilizations", Map.of(), List.of(), r(sum), "-");
        });
    }

    private FormulaStep alerts() {
        return step("stocking_alerts", ctx -> {
            // rounded so that exactly-at-the-line is not lost to floating point
            double u = r(ctx.get("utilizationRatio"));
            if (u >= in.config().splitUtilization()) {
                ctx.alert(alert(SPLIT, AlertDraft.CRITICAL, u, in.config().splitUtilization(),
                        "consider splitting the batch"));
            }
            if (u >= in.config().warnUtilization()) {
                ctx.alert(alert(WARN, AlertDraft.WARNING, u, in.config().warnUtilization(),
                        "the pen is close to or over its stocking limit"));
            }
        });
    }

    private AlertDraft alert(String code, String severity, double utilization, double line, String advice) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("utilizationRatio", utilization);
        d.put("threshold", line);
        d.put("areaM2", in.areaM2());
        return new AlertDraft(code, severity, "Pen at " + Math.round(utilization * 100) + " % of capacity: "
                + advice + ". Advisory only.", d);
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        boolean ok = !c.isHalted();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("areaM2", in.areaM2());
        out.put("totalHeads", (long) c.get("totalHeads"));
        for (String key : List.of("totalBiomassKg", "headPerM2", "kgPerM2", "utilizationRatio")) {
            out.put(key, c.has(key) ? r(c.get(key)) : null);
        }
        out.put("groups", List.copyOf(breakdown));

        Map<String, Object> flags = new LinkedHashMap<>(c.flags());
        flags.put("alertCodes", c.alerts().stream().map(AlertDraft::code).toList());
        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", ok);
        completeness.put("missing", c.flags().getOrDefault("missingInputs", List.of()));
        Set<String> evaluated = ok ? new LinkedHashSet<>(List.of(WARN, SPLIT)) : Set.of();
        return new TelemetryResult(ok ? TelemetryResult.ACCEPTED : TelemetryResult.INCOMPLETE, out, flags,
                completeness, evaluated);
    }
}
