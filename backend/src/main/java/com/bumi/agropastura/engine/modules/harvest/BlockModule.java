package com.bumi.agropastura.engine.modules.harvest;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.engine.trace.TraceValue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * {@code harvest.block@1}, subject = zone. Day by day, loads and write-offs take the oldest waiting bunches. Fruit
 * still waiting after {@code uncollected_days} is not collected; a load bigger than what was waiting is a surplus,
 * kept on its own day and never carried forward. Advisory only.
 */
public class BlockModule extends TelemetryModule {

    public static final String KEY = "harvest.block";
    public static final String NOT_COLLECTED = "HARVEST_NOT_COLLECTED";
    public static final String OVERLOADED = "HARVEST_OVERLOADED";

    /** Totals per farm-local date. notComparedDays: dates with a harvest report in another unit. */
    public record Input(LocalDate asOf, SortedMap<LocalDate, Double> harvested, SortedMap<LocalDate, Double> loaded,
                        SortedMap<LocalDate, Double> writtenOff, Set<LocalDate> notComparedDays,
                        Map<String, Object> config) {}

    /** waiting: what is left per harvest day; surplus: bunches loaded beyond what was waiting, per load day. */
    private record Balance(SortedMap<LocalDate, Double> waiting, SortedMap<LocalDate, Double> surplus) {}

    private final Input in;

    public BlockModule(Input in) {
        this.in = in;
    }

    /**
     * What a supervisor reviewed: the figures behind one alert code. Always empty for not collected, where the
     * write-off removes the fruit instead.
     */
    public static Set<String> signature(String code, Input in) {
        if (!OVERLOADED.equals(code)) return Set.of();
        return balance(in).surplus().entrySet().stream().map(e -> e.getKey() + "=" + plain(e.getValue()))
                .collect(Collectors.toSet());
    }

    private static String plain(double v) {
        return BigDecimal.valueOf(r(v)).stripTrailingZeros().toPlainString();
    }

    private static Balance balance(Input in) {
        SortedMap<LocalDate, Double> waiting = new TreeMap<>(), surplus = new TreeMap<>();
        Set<LocalDate> days = Stream.of(in.harvested(), in.loaded(), in.writtenOff()).flatMap(m -> m.keySet().stream())
                .filter(d -> !d.isAfter(in.asOf())).collect(Collectors.toCollection(TreeSet::new));
        for (LocalDate d : days) {
            double harvested = in.harvested().getOrDefault(d, 0.0);
            if (harvested > 0) waiting.put(d, harvested);
            double rest = take(waiting, in.loaded().getOrDefault(d, 0.0));
            // today is not judged: harvest records from the phone may still be on their way
            if (rest > 0 && d.isBefore(in.asOf()) && !in.notComparedDays().contains(d)) surplus.put(d, rest);
            take(waiting, in.writtenOff().getOrDefault(d, 0.0));
        }
        return new Balance(waiting, surplus);
    }

    /**
     * Takes bunches from the oldest waiting days and returns what could not be taken. Every difference is rounded to
     * the 3 decimals of the data: floating point residue would otherwise count as fruit and raise an alert.
     */
    private static double take(SortedMap<LocalDate, Double> waiting, double bunches) {
        while (bunches > 0 && !waiting.isEmpty()) {
            LocalDate oldest = waiting.firstKey();
            double there = waiting.get(oldest);
            double left = r(there - bunches);
            if (left > 0) {
                waiting.put(oldest, left);
                return 0;
            }
            waiting.remove(oldest);
            bunches = r(bunches - there);
        }
        return bunches;
    }

    @Override
    public String name() {
        return KEY;
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(step("input_completeness", this::completeness), step("waiting_bunches", this::waiting),
                step("not_collected", this::notCollected), step("overloaded", this::overloaded));
    }

    private void completeness(CalculationContext c) {
        // checked here: r() turns Infinity and NaN into finite numbers, so no later check would see them
        for (SortedMap<LocalDate, Double> m : List.of(in.harvested(), in.loaded(), in.writtenOff()))
            m.forEach((d, v) -> {
                if (v == null || !Double.isFinite(v) || v < 0)
                    throw new IllegalStateException("bunches of " + d + " must be a number of 0 or more, got " + v);
            });
        c.step("input_completeness", "every daily total is a number of 0 or more", Map.of(), List.of(), 0, "missing");
    }

    private void waiting(CalculationContext c) {
        // a later date is not part of this run
        LocalDate end = in.asOf().plusDays(1);
        double harvested = total(in.harvested().headMap(end)), loaded = total(in.loaded().headMap(end)),
                writtenOff = total(in.writtenOff().headMap(end));
        double waiting = total(balance(in).waiting());
        c.put("harvested", harvested).put("loaded", loaded).put("writtenOff", writtenOff).put("waiting", waiting);
        Map<String, TraceValue> t = new LinkedHashMap<>();
        t.put("harvested", TraceValue.of(r(harvested), "bunches"));
        t.put("loaded", TraceValue.of(r(loaded), "bunches"));
        t.put("written_off", TraceValue.of(r(writtenOff), "bunches"));
        c.step("waiting_bunches", "day by day, loads then write-offs take the oldest waiting bunches", t, List.of(),
                r(waiting), "bunches");
    }

    private void overloaded(CalculationContext c) {
        SortedMap<LocalDate, Double> surplus = balance(in).surplus();
        double total = total(surplus);
        Map<String, TraceValue> t = new LinkedHashMap<>();
        surplus.forEach((d, v) -> t.put("surplus_" + d, TraceValue.of(r(v), "bunches")));
        c.step("overloaded", "surplus = loaded bunches beyond those waiting, days before as_of only", t,
                surplus.isEmpty() ? List.of() : List.of(OVERLOADED), r(total), "bunches");
        if (!surplus.isEmpty()) raise(c, OVERLOADED, plain(total) + " more bunches loaded than harvested.");
    }

    private void notCollected(CalculationContext c) {
        int limit = whole(in.config(), "uncollected_days");
        double overdue = total(balance(in).waiting().headMap(in.asOf().minusDays(limit)));
        c.put("overdueBunches", overdue);
        c.step("not_collected", "overdue = sum(waiting[d]) where d < as_of - uncollected_days",
                Map.of("uncollected_days", TraceValue.of(limit, "days")),
                overdue > 0 ? List.of(NOT_COLLECTED) : List.of(), r(overdue), "bunches");
        if (overdue > 0) raise(c, NOT_COLLECTED,
                plain(overdue) + " bunches not collected more than " + limit + " days after harvest.");
    }

    private static double total(Map<LocalDate, Double> m) {
        return r(m.values().stream().mapToDouble(Double::doubleValue).sum());
    }

    private void raise(CalculationContext c, String code, String message) {
        Map<String, Object> d = figures(c);
        d.put("signature", signature(code, in).stream().sorted().toList());
        c.alert(new AlertDraft(code, AlertDraft.WARNING, message, d));
    }

    /** The outputs, also carried in every alert's details. */
    private Map<String, Object> figures(CalculationContext c) {
        Balance b = balance(in);
        Map<String, Object> m = new LinkedHashMap<>();
        for (String k : List.of("harvested", "loaded", "writtenOff", "waiting", "overdueBunches"))
            if (c.has(k)) m.put(k, r(c.get(k)));
        m.put("oldestWaitingDate", b.waiting().isEmpty() ? null : b.waiting().firstKey().toString());
        Map<String, Double> surplus = new LinkedHashMap<>();
        b.surplus().forEach((d, v) -> surplus.put(d.toString(), r(v)));
        m.put("surplus", surplus);
        m.put("notComparedDays", in.notComparedDays().stream()
                .filter(d -> !d.isAfter(in.asOf())).sorted().map(LocalDate::toString).toList());
        return m;
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        Map<String, Object> flags = new LinkedHashMap<>(c.flags());
        flags.put("alertCodes", c.alerts().stream().map(AlertDraft::code).distinct().toList());
        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", true);
        completeness.put("missing", List.of());
        completeness.put("optionalMissing", List.of());
        return new TelemetryResult(TelemetryResult.ACCEPTED, figures(c), flags, completeness,
                Set.of(NOT_COLLECTED, OVERLOADED));
    }
}
