package com.bumi.agropastura.engine.modules.hydraulics;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.engine.trace.TraceValue;

import java.util.*;
import java.util.stream.Collectors;

/**
 * {@code hydraulics.capacity@1}, subject = farm, one planned day. The day is cut wherever a plan starts or ends; in every
 * piece the planned line flows are compared with the rated flow of the pumps, and the rated power of the pumps with the
 * limit of their supply.
 *
 * <p>A line can hang on several pumps, and how they share its flow is not known. The plan fits exactly when for every
 * group of pumps S the lines that only S can feed need no more than S delivers: {@code sum Q(lines with pumps in S) <=
 * sum Q_max(S)}. With one pump per line this is the plain check per pump. For power, every pump that can feed a running
 * line counts as running: a cautious assumption.
 *
 * <p>What cannot be checked is reported ({@code CAPACITY_UNCHECKED}), never assumed to fit.
 */
public class CapacityModule extends TelemetryModule {

    public static final String KEY = "hydraulics.capacity";
    public static final String PUMP = "PUMP_CAPACITY_EXCEEDED";
    public static final String POWER = "POWER_CAP_EXCEEDED";
    public static final String UNCHECKED = "CAPACITY_UNCHECKED";
    /** Groups grow as 2^n with the number of different pump sets that are connected by shared pumps. */
    private static final int MAX_PUMP_SETS = 12;
    private static final double EPS = 1e-6;

    /**
     * One planned irrigation. Minutes count from the farm-local start of the day; a plan of the day before that runs past
     * midnight starts below 0.
     *
     * @param startMin null when the plan has no start time
     * @param line     null when the plan names no line
     */
    public record Plan(String label, UUID zoneId, Double startMin, Double durationMin, Line line) {}

    /** @param shares share of the line flow per linked zone */
    public record Line(String code, double flowLMin, Map<UUID, Double> shares, List<Pump> pumps) {}

    /** Null = unknown. Power fields may be unknown while the flow is known, and the reverse. */
    public record Pump(String code, Double ratedFlowLMin, Double ratedPowerW, Supply supply) {}

    public record Supply(String code, Double maxPowerW) {}

    /** @param powerTracked the farm has power supplies on record; when it has none, power is only listed as missing */
    public record CapacityInput(List<Plan> plans, boolean powerTracked) {
        public CapacityInput {
            plans = List.copyOf(plans);
        }
    }

    private record Segment(double from, double to, Map<Line, Double> flows) {
        String label() {
            return hm(from) + "-" + hm(to);
        }
    }

    private final CapacityInput in;
    private final List<Segment> segments = new ArrayList<>();
    private final Set<String> flowGaps = new LinkedHashSet<>();
    private final Set<String> powerGaps = new LinkedHashSet<>();
    private final List<Map<String, Object>> flowChecks = new ArrayList<>();
    private final List<Map<String, Object>> powerChecks = new ArrayList<>();

    public CapacityModule(CapacityInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(step("schedule", this::schedule), step("pump_capacity", this::pumpCapacity),
                step("power_capacity", this::powerCapacity), step("unchecked", this::unchecked));
    }

    private void schedule(CalculationContext c) {
        segments.clear();
        flowGaps.clear();
        powerGaps.clear();
        List<Plan> usable = new ArrayList<>();
        for (Plan p : in.plans()) {
            String gap = p.startMin() == null || p.durationMin() == null ? "no start time"
                    : p.line() == null ? "no irrigation line" : null;
            if (gap == null) usable.add(p);
            else flowGaps.add(p.label() + ": " + gap);
        }
        TreeSet<Double> cuts = new TreeSet<>(List.of(0.0, 1440.0));
        for (Plan p : usable) for (double t : new double[]{p.startMin(), p.startMin() + p.durationMin()})
            if (t > 0 && t < 1440) cuts.add(t);
        Double prev = null;
        for (Double cut : cuts) {
            if (prev != null) {
                double from = prev;
                List<Plan> on = usable.stream().filter(p -> p.startMin() <= from && p.startMin() + p.durationMin() > from).toList();
                if (!on.isEmpty()) segments.add(new Segment(from, cut, flows(on)));
            }
            prev = cut;
        }
        c.step("schedule", "n = pieces of the day with a constant set of running plans", in(
                "plans", TraceValue.of(in.plans().size(), "plans"), "scheduled", TraceValue.of(usable.size(), "plans")),
                List.of(), segments.size(), "pieces", null);
    }

    /** The whole line flow while one zone runs, else the sum of the running shares (same rule as hydraulics.line). */
    private Map<Line, Double> flows(List<Plan> on) {
        Map<Line, Set<UUID>> zones = new LinkedHashMap<>();
        on.forEach(p -> zones.computeIfAbsent(p.line(), k -> new LinkedHashSet<>()).add(p.zoneId()));
        Map<Line, Double> out = new LinkedHashMap<>();
        zones.forEach((line, z) -> {
            double share = 1;
            if (z.size() > 1) {
                if (line.shares().keySet().containsAll(z)) share = z.stream().mapToDouble(line.shares()::get).sum();
                else flowGaps.add("line " + line.code() + ": a planned zone is not linked to it, full flow assumed");
            }
            out.put(line, line.flowLMin() * share);
        });
        return out;
    }

    private void pumpCapacity(CalculationContext c) {
        flowChecks.clear();
        for (Segment s : segments) {
            Map<Set<Pump>, Double> demand = new LinkedHashMap<>();
            s.flows().forEach((line, flow) -> {
                if (line.pumps().isEmpty()) flowGaps.add("line " + line.code() + ": no pump linked");
                else demand.merge(new LinkedHashSet<>(line.pumps()), flow, Double::sum);
                for (Pump p : line.pumps()) if (p.ratedFlowLMin() == null) flowGaps.add("pump " + p.code() + ": no rated flow");
            });
            for (Set<Pump> group : groups(demand.keySet(), s.label())) {
                String codes = codes(group), name = "flow_ratio[" + s.label() + "][" + codes + "]";
                if (group.stream().anyMatch(p -> p.ratedFlowLMin() == null)) {
                    c.skipV2(name, "a pump has no rated flow");
                    continue;
                }
                double need = demand.entrySet().stream().filter(e -> group.containsAll(e.getKey()))
                        .mapToDouble(Map.Entry::getValue).sum();
                double max = group.stream().mapToDouble(Pump::ratedFlowLMin).sum();
                check(c, flowChecks, name, "ratio = sum Q(lines fed only by these pumps) / sum Q_max", s, "pumps", codes, need,
                        max, "L/min", PUMP);
            }
        }
        alert(c, flowChecks, PUMP, "Planned irrigation needs %s L/min from %s at %s; the rated flow is %s L/min.", "pumps");
    }

    private void powerCapacity(CalculationContext c) {
        powerChecks.clear();
        for (Segment s : segments) {
            Map<Supply, Set<Pump>> running = new LinkedHashMap<>();
            for (Line line : s.flows().keySet()) for (Pump p : line.pumps()) {
                if (p.supply() == null || p.ratedPowerW() == null) powerGaps.add("pump " + p.code() + ": no rated power on a supply");
                else running.computeIfAbsent(p.supply(), k -> new LinkedHashSet<>()).add(p);
            }
            running.forEach((supply, pumps) -> {
                String name = "power_ratio[" + s.label() + "][" + supply.code() + "]";
                if (supply.maxPowerW() == null) {
                    powerGaps.add("supply " + supply.code() + ": no limit");
                    c.skipV2(name, "the supply has no limit");
                    return;
                }
                check(c, powerChecks, name, "ratio = sum P(pumps that can feed a running line) / P_max", s, "supply",
                        supply.code(), pumps.stream().mapToDouble(Pump::ratedPowerW).sum(), supply.maxPowerW(), "W", POWER);
            });
        }
        alert(c, powerChecks, POWER, "Planned irrigation needs %s W from supply %s at %s; the limit is %s W.", "supply");
    }

    private void unchecked(CalculationContext c) {
        List<String> gaps = new ArrayList<>(flowGaps);
        if (in.powerTracked()) gaps.addAll(powerGaps);
        c.step("unchecked", "n = things that keep the plan from being checked", Map.of(),
                gaps.isEmpty() ? List.of() : List.of(UNCHECKED), gaps.size(), "items", gaps.isEmpty() ? null : String.join("; ", gaps));
        if (!gaps.isEmpty()) c.alert(new AlertDraft(UNCHECKED, AlertDraft.INFO,
                "Planned irrigation could not be fully checked: " + String.join("; ", gaps) + ".", Map.of("reasons", gaps)));
    }

    /** Every union of pump sets that share pumps. Sets without a common pump are independent: their parts settle the union. */
    private List<Set<Pump>> groups(Set<Set<Pump>> sets, String window) {
        List<List<Set<Pump>>> components = new ArrayList<>();
        for (Set<Pump> s : sets) {
            List<Set<Pump>> joined = new ArrayList<>(List.of(s));
            for (Iterator<List<Set<Pump>>> it = components.iterator(); it.hasNext(); ) {
                List<Set<Pump>> other = it.next();
                if (other.stream().allMatch(o -> Collections.disjoint(o, s))) continue;
                joined.addAll(other);
                it.remove();
            }
            components.add(joined);
        }
        List<Set<Pump>> out = new ArrayList<>();
        for (List<Set<Pump>> component : components) {
            Set<Set<Pump>> unions = new LinkedHashSet<>(component);
            if (component.size() > MAX_PUMP_SETS) flowGaps.add(window + ": too many different groups of shared pumps");
            else for (Set<Pump> s : component) for (Set<Pump> known : List.copyOf(unions)) {
                Set<Pump> union = new LinkedHashSet<>(known);
                union.addAll(s);
                unions.add(union);
            }
            out.addAll(unions);
        }
        return out;
    }

    private static void check(CalculationContext c, List<Map<String, Object>> rows, String step, String formula, Segment s,
                              String subjectKey, String subject, double need, double max, String unit, String code) {
        boolean over = need > max + EPS;
        c.step(step, formula, in("need", tv(r(need), unit), "max", tv(r(max), unit)), over ? List.of(code) : List.of(),
                r(need / max), "-");
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("window", s.label());
        row.put(subjectKey, subject);
        row.put("need", r(need));
        row.put("max", r(max));
        row.put("ratio", r(need / max));
        row.put("exceeded", over);
        rows.add(row);
    }

    private static void alert(CalculationContext c, List<Map<String, Object>> rows, String code, String message, String subjectKey) {
        List<Map<String, Object>> over = exceeded(rows);
        if (over.isEmpty()) return;
        Map<String, Object> w = over.stream().max(Comparator.comparingDouble(x -> (double) x.get("ratio"))).orElseThrow();
        c.alert(new AlertDraft(code, AlertDraft.WARNING, String.format(Locale.ROOT, message, Math.round((double) w.get("need")),
                w.get(subjectKey), w.get("window"), Math.round((double) w.get("max"))), Map.of("exceeded", over)));
    }

    private static List<Map<String, Object>> exceeded(List<Map<String, Object>> rows) {
        return rows.stream().filter(x -> Boolean.TRUE.equals(x.get("exceeded"))).toList();
    }

    /** Always accepted: no plan is a valid plan. A code is decided only when it fired or nothing was left unchecked. */
    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        Set<String> evaluated = new LinkedHashSet<>(Set.of(UNCHECKED));
        if (flowGaps.isEmpty() || !exceeded(flowChecks).isEmpty()) evaluated.add(PUMP);
        // a plan without a time or a line, or a line without a pump, hides power too
        if (flowGaps.isEmpty() && powerGaps.isEmpty() || !exceeded(powerChecks).isEmpty()) evaluated.add(POWER);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("plans", in.plans().size());
        out.put("flowChecks", List.copyOf(flowChecks));
        out.put("powerChecks", List.copyOf(powerChecks));
        Map<String, Object> flags = new LinkedHashMap<>(c.flags());
        flags.put("alertCodes", c.alerts().stream().map(AlertDraft::code).toList());
        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", true);
        completeness.put("missing", List.of());
        List<String> optional = new ArrayList<>(flowGaps);
        optional.addAll(powerGaps);
        completeness.put("optionalMissing", optional);
        return new TelemetryResult(TelemetryResult.ACCEPTED, out, flags, completeness, evaluated);
    }

    private static String codes(Set<Pump> pumps) {
        return pumps.stream().map(Pump::code).sorted().collect(Collectors.joining("+"));
    }

    private static String hm(double minute) {
        long m = Math.round(minute);
        return String.format(Locale.ROOT, "%02d:%02d", m / 60, m % 60);
    }

    private static TraceValue tv(double v, String unit) {
        return new TraceValue(v, unit, null, null);
    }

    private static Map<String, TraceValue> in(Object... pairs) {
        Map<String, TraceValue> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) m.put((String) pairs[i], (TraceValue) pairs[i + 1]);
        return m;
    }
}
