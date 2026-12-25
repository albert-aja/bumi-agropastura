package com.bumi.agropastura.engine.modules.harvest;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.engine.trace.TraceValue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * {@code harvest.trip@1}, subject = truck load. Compares the mill's net weight with the weight expected from the
 * bunches loaded: {@code gap_pct = (net_kg - expected_kg) / expected_kg * 100}, alerting in both directions.
 *
 * <p>The result is always accepted: "no ticket" and "no bunch weight" are valid states of a load, and an incomplete
 * run could never close an alert. Advisory only.
 */
public class TripModule extends TelemetryModule {

    public static final String KEY = "harvest.trip";
    public static final String WEIGHT_GAP = "HARVEST_WEIGHT_GAP";
    public static final String TICKET_MISSING = "HARVEST_TICKET_MISSING";
    public static final String NOT_INDEPENDENT = "HARVEST_NOT_INDEPENDENT";

    /** {@code avgKg} null = the block has no bunch weight. */
    public record Line(UUID zoneId, String zoneCode, int bunches, Double avgKg) {}

    /** ticket null = none; config is the calc_config_versions map */
    public record Input(UUID loadId, boolean voided, List<Line> lines, Double netKg, double hoursSinceLoading,
                        boolean sameRecorder, Map<String, Object> config) {}

    private final Input in;

    public TripModule(Input in) {
        this.in = in;
    }

    /** What a supervisor reviewed: the figures behind one alert code. Empty when there is nothing to review. */
    public static Set<String> signature(String code, Input in) {
        if (in.voided()) return Set.of();
        return switch (code) {
            case WEIGHT_GAP -> in.netKg() == null || !weighed(in) ? Set.of()
                    : Set.of(String.format(Locale.ROOT, "%.1f|%.1f", expectedKg(in), in.netKg()));
            case TICKET_MISSING -> in.netKg() == null ? Set.of("no_ticket") : Set.of();
            case NOT_INDEPENDENT -> in.sameRecorder() ? Set.of("same_recorder") : Set.of();
            default -> Set.of();
        };
    }

    private static boolean weighed(Input in) {
        return in.lines().stream().allMatch(l -> l.avgKg() != null);
    }

    private static double expectedKg(Input in) {
        return in.lines().stream().mapToDouble(l -> l.bunches() * l.avgKg()).sum();
    }

    private int bunches() {
        return in.lines().stream().mapToInt(Line::bunches).sum();
    }

    private String comparison() {
        if (in.voided()) return "voided";
        if (in.netKg() == null) return "no_ticket";
        return weighed(in) ? "compared" : "no_bunch_weight";
    }

    @Override
    public String name() {
        return KEY;
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(step("input_completeness", this::completeness), step("expected_weight", this::expected),
                step("weight_gap", this::gap), step("ticket", this::ticket), step("independence", this::independence));
    }

    private void completeness(CalculationContext c) {
        List<String> optional = new ArrayList<>();
        if (!in.voided()) {
            // checked here: r() turns Infinity and NaN into finite numbers, so no later check would see them
            if (in.lines().isEmpty() || weighed(in) && !(expectedKg(in) > 0))
                throw new IllegalStateException("truck load " + in.loadId()
                        + " has no lines or an expected weight of 0 or less");
            if (in.netKg() == null) optional.add("mill_ticket");
            in.lines().stream().filter(l -> l.avgKg() == null)
                    .forEach(l -> optional.add("bunch_weight:" + l.zoneCode()));
        }
        c.flag("optionalMissing", optional);
        c.step("input_completeness", "a missing ticket or bunch weight is a valid state", Map.of(), List.of(),
                optional.size(), "missing", optional.isEmpty() ? null : "missing: " + String.join(", ", optional));
    }

    private void expected(CalculationContext c) {
        if (!"compared".equals(comparison())) {
            c.skipV2("expected_weight", comparison());
            return;
        }
        double expected = expectedKg(in);
        c.put("expectedKg", expected);
        Map<String, TraceValue> t = new LinkedHashMap<>();
        for (Line l : in.lines()) {
            t.put("bunches_" + l.zoneCode(), TraceValue.of(l.bunches(), "bunches"));
            t.put("avg_kg_" + l.zoneCode(), TraceValue.of(l.avgKg(), "kg"));
        }
        c.step("expected_weight", "expected_kg = sum(bunches * avg_kg)", t, List.of(), r(expected), "kg");
    }

    private void gap(CalculationContext c) {
        if (!c.has("expectedKg")) {
            c.skipV2("weight_gap", comparison());
            return;
        }
        double expected = c.get("expectedKg"), gapKg = in.netKg() - expected;
        double gapPct = r(gapKg * 100 / expected);
        c.put("gapKg", gapKg).put("gapPct", gapPct);
        double limit = num(in.config(), "gap_pct_limit"), critical = num(in.config(), "critical_pct");
        boolean alert = Math.abs(gapPct) > limit;
        Map<String, TraceValue> t = new LinkedHashMap<>();
        t.put("net_kg", TraceValue.of(in.netKg(), "kg"));
        t.put("expected_kg", TraceValue.of(r(expected), "kg"));
        t.put("gap_pct_limit", TraceValue.of(limit, "%"));
        t.put("critical_pct", TraceValue.of(critical, "%"));
        c.step("weight_gap", "gap_pct = (net_kg - expected_kg) / expected_kg * 100", t,
                alert ? List.of(WEIGHT_GAP) : List.of(), gapPct, "%");
        if (!alert) return;
        raise(c, WEIGHT_GAP, Math.abs(gapPct) > critical ? AlertDraft.CRITICAL : AlertDraft.WARNING,
                "Weight gap of " + gapPct + " %: the mill weighed " + r(in.netKg()) + " kg, expected " + r(expected)
                        + " kg.");
    }

    private void ticket(CalculationContext c) {
        if (in.voided()) {
            c.skipV2("ticket", "voided");
            return;
        }
        double limit = num(in.config(), "ticket_hours");
        boolean late = in.netKg() == null && in.hoursSinceLoading() > limit;
        Map<String, TraceValue> t = new LinkedHashMap<>();
        t.put("hours_since_loading", TraceValue.of(r(in.hoursSinceLoading()), "h"));
        t.put("ticket_hours", TraceValue.of(limit, "h"));
        c.step("ticket", "missing when no ticket and hours_since_loading > ticket_hours", t,
                late ? List.of(TICKET_MISSING) : List.of(), late ? 1 : 0, "flag");
        if (late) raise(c, TICKET_MISSING, AlertDraft.WARNING,
                "No mill ticket more than " + r(limit) + " hours after loading.");
    }

    private void independence(CalculationContext c) {
        if (in.voided()) {
            c.skipV2("independence", "voided");
            return;
        }
        c.step("independence", "not independent when one person recorded both sides", Map.of(),
                in.sameRecorder() ? List.of(NOT_INDEPENDENT) : List.of(), in.sameRecorder() ? 1 : 0, "flag");
        if (in.sameRecorder()) raise(c, NOT_INDEPENDENT, AlertDraft.INFO,
                "The load was recorded by someone who also recorded its harvest.");
    }

    private void raise(CalculationContext c, String code, String severity, String message) {
        Map<String, Object> d = figures(c);
        d.put("signature", signature(code, in).stream().sorted().toList());
        c.alert(new AlertDraft(code, severity, message, d));
    }

    /** The outputs, also carried in every alert's details. */
    private Map<String, Object> figures(CalculationContext c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("comparison", comparison());
        m.put("bunches", bunches());
        if (c.has("gapPct")) {
            m.put("expectedKg", r(c.get("expectedKg")));
            m.put("netKg", r(in.netKg()));
            m.put("gapKg", r(c.get("gapKg")));
            m.put("gapPct", c.get("gapPct"));
        }
        return m;
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        Map<String, Object> flags = new LinkedHashMap<>(c.flags());
        flags.put("alertCodes", c.alerts().stream().map(AlertDraft::code).distinct().toList());
        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", true);
        completeness.put("missing", List.of());
        completeness.put("optionalMissing", c.flags().getOrDefault("optionalMissing", List.of()));
        // only a ticket without a bunch weight leaves the gap undecided
        Set<String> evaluated = "no_bunch_weight".equals(comparison()) ? Set.of(TICKET_MISSING, NOT_INDEPENDENT)
                : Set.of(WEIGHT_GAP, TICKET_MISSING, NOT_INDEPENDENT);
        return new TelemetryResult(TelemetryResult.ACCEPTED, figures(c), flags, completeness, evaluated);
    }
}
