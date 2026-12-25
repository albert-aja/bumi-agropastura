package com.bumi.agropastura.engine.modules.fauna;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.engine.trace.TraceValue;

import java.time.Instant;
import java.util.*;

/**
 * fauna.thi@1: hourly temperature-humidity index of one pen on one day against the thresholds of the most
 * heat-sensitive species in it. An operational advisory, never a diagnosis.
 * <p>
 * A closed day with fewer than {@code min_valid_hours_resolve} hours may raise but proves nothing cleared, so it
 * reports only the codes that fired as evaluated.
 */
public class FaunaThiModule extends TelemetryModule {

    public static final String KEY = "fauna.thi";
    public static final String MILD = "FAUNA_HEAT_MILD";
    public static final String CRITICAL = "FAUNA_HEAT_CRITICAL";

    public record HourSample(Instant hourStart, Double tempC, Double rhPct) {}

    public record Thresholds(double mild, double critical) {}

    public record ThiConfig(int minHoursRaise, int minHoursResolve, Map<String, Thresholds> species) {
        @SuppressWarnings("unchecked")
        public static ThiConfig from(Map<String, Object> c) {
            int raise = whole(c, "min_valid_hours_raise"), resolve = whole(c, "min_valid_hours_resolve");
            if (raise < 1 || resolve < raise) {
                throw new IllegalStateException("need 1 <= min_valid_hours_raise <= min_valid_hours_resolve");
            }
            if (!(c.get("species") instanceof Map<?, ?> m)) {
                throw new IllegalStateException("calc_config_versions.config is missing 'species'");
            }
            Map<String, Thresholds> species = new TreeMap<>();
            m.forEach((name, value) -> {
                Map<String, Object> v = (Map<String, Object>) value;
                species.put((String) name, new Thresholds(num(v, "mild_thi"), num(v, "critical_thi")));
            });
            return new ThiConfig(raise, resolve, species);
        }
    }

    public record ThiInput(List<HourSample> hours, Set<String> occupantSpecies, boolean periodClosed, ThiConfig config) {
        public ThiInput {
            hours = List.copyOf(hours);
            occupantSpecies = new TreeSet<>(occupantSpecies);
        }
    }

    private final ThiInput in;
    private final List<Map<String, Object>> series = new ArrayList<>();
    private final List<Double> values = new ArrayList<>();

    public FaunaThiModule(ThiInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    /** THI = (1.8T + 32) - (0.55 - 0.0055 RH)(1.8T - 26), T in °C and RH in %. */
    public static double thi(double tempC, double rhPct) {
        double f = 1.8 * tempC;
        return (f + 32) - (0.55 - 0.0055 * rhPct) * (f - 26);
    }

    /** Lowest mild and lowest critical line of the species present; null when the pen is empty or one is unknown. */
    private Thresholds strictest() {
        Thresholds out = null;
        for (String s : in.occupantSpecies()) {
            Thresholds t = in.config().species().get(s);
            if (t == null) return null;
            out = out == null ? t
                    : new Thresholds(Math.min(out.mild(), t.mild()), Math.min(out.critical(), t.critical()));
        }
        return out;
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(hourly(), summary(), alerts());
    }

    private FormulaStep hourly() {
        return step("hourly_thi", ctx -> {
            series.clear();
            values.clear();
            for (HourSample h : in.hours()) {
                String hour = h.hourStart().toString();
                String why = h.tempC() == null ? "no measured temp_c" : h.rhPct() == null ? "no measured rh_pct"
                        : !(h.rhPct() >= 0 && h.rhPct() <= 100) ? "rh_pct outside [0, 100]" : null;
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("hourStart", hour);
                if (why != null) {
                    ctx.skipV2("thi[" + hour + "]", why);
                    row.put("skipped", why);
                    series.add(row);
                    continue;
                }
                double v = thi(h.tempC(), h.rhPct());
                values.add(v);
                Map<String, TraceValue> tin = new LinkedHashMap<>();
                tin.put("T", new TraceValue(h.tempC(), "°C", "telemetry_features", "measured"));
                tin.put("RH", new TraceValue(h.rhPct(), "%", "telemetry_features", "measured"));
                ctx.step("thi[" + hour + "]", "THI = (1.8T+32) - (0.55-0.0055·RH)·(1.8T-26)", tin, List.of(), r(v), "-");
                row.put("tempC", r(h.tempC()));
                row.put("rhPct", r(h.rhPct()));
                row.put("thi", r(v));
                series.add(row);
            }
        });
    }

    private FormulaStep summary() {
        return step("thi_summary", ctx -> {
            int valid = values.size();
            Map<String, TraceValue> tin = new LinkedHashMap<>();
            tin.put("min_valid_hours_raise",
                    new TraceValue((double) in.config().minHoursRaise(), "h", "calc_config", null));
            ctx.step("valid_hours", "count of hours with T and RH", tin, List.of(), valid, "h");
            if (valid < in.config().minHoursRaise()) {
                incomplete(ctx, "hourly temp_c/rh_pct: " + valid + " valid < " + in.config().minHoursRaise());
                return;
            }
            double max = values.stream().mapToDouble(Double::doubleValue).max().orElseThrow();
            double mean = values.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
            ctx.put("maxThi", max);
            ctx.put("meanThi", mean);
            ctx.step("max_thi", "max of hourly THI", Map.of(), List.of(), r(max), "-");
            ctx.step("mean_thi", "mean of hourly THI", Map.of(), List.of(), r(mean), "-");
            List<String> unknown = in.occupantSpecies().stream()
                    .filter(s -> !in.config().species().containsKey(s)).toList();
            if (!unknown.isEmpty()) incomplete(ctx, "no THI threshold for species " + String.join(", ", unknown));
        });
    }

    private static void incomplete(CalculationContext ctx, String why) {
        ctx.flag("status", "DATA_INCOMPLETE");
        ctx.flag("missingInputs", List.of(why));
        ctx.halt(why);
    }

    private FormulaStep alerts() {
        return step("heat_alerts", ctx -> {
            Thresholds t = strictest();
            if (t == null) return; // empty pen: nothing can be heat stressed
            long mild = values.stream().filter(v -> v >= t.mild() && v < t.critical()).count();
            long critical = values.stream().filter(v -> v >= t.critical()).count();
            ctx.put("hoursMild", mild);
            ctx.put("hoursCritical", critical);
            Map<String, TraceValue> tin = new LinkedHashMap<>();
            tin.put("mild_thi", new TraceValue(t.mild(), "-", "calc_config", null));
            tin.put("critical_thi", new TraceValue(t.critical(), "-", "calc_config", null));
            ctx.step("hours_mild", "hours with mild_thi <= THI < critical_thi", tin,
                    mild > 0 ? List.of(MILD) : List.of(), mild, "h");
            ctx.step("hours_critical", "hours with THI >= critical_thi", tin,
                    critical > 0 ? List.of(CRITICAL) : List.of(), critical, "h");
            if (mild + critical > 0) {
                ctx.alert(alert(MILD, AlertDraft.WARNING, t.mild(), mild + critical, ctx.get("maxThi")));
            }
            if (critical > 0) {
                ctx.alert(alert(CRITICAL, AlertDraft.CRITICAL, t.critical(), critical, ctx.get("maxThi")));
            }
        });
    }

    private AlertDraft alert(String code, String severity, double line, long hours, double max) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("hours", hours);
        d.put("thresholdThi", line);
        d.put("maxThi", r(max));
        d.put("species", List.copyOf(in.occupantSpecies()));
        return new AlertDraft(code, severity, hours + " h at or above THI " + line + " (peak " + r(max)
                + "): check the animals and their cooling. Advisory only, not a diagnosis.", d);
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        boolean ok = !c.isHalted();
        Thresholds t = strictest();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("validHours", values.size());
        out.put("skippedHours", series.size() - values.size());
        out.put("maxThi", c.has("maxThi") ? r(c.get("maxThi")) : null);
        out.put("meanThi", c.has("meanThi") ? r(c.get("meanThi")) : null);
        out.put("hoursMild", c.has("hoursMild") ? (int) c.get("hoursMild") : null);
        out.put("hoursCritical", c.has("hoursCritical") ? (int) c.get("hoursCritical") : null);
        out.put("mildThi", t == null ? null : t.mild());
        out.put("criticalThi", t == null ? null : t.critical());
        out.put("species", List.copyOf(in.occupantSpecies()));
        out.put("hours", List.copyOf(series));

        List<String> fired = c.alerts().stream().map(AlertDraft::code).toList();
        Set<String> evaluated = new LinkedHashSet<>(fired);
        // a running day never resolves (the alert scope sees to that), so listing both there is harmless
        if (ok && (!in.periodClosed() || in.occupantSpecies().isEmpty()
                || values.size() >= in.config().minHoursResolve())) {
            evaluated.add(MILD);
            evaluated.add(CRITICAL);
        }
        Map<String, Object> flags = new LinkedHashMap<>(c.flags());
        flags.put("alertCodes", fired);
        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", ok);
        completeness.put("missing", c.flags().getOrDefault("missingInputs", List.of()));
        completeness.put("skippedHours", out.get("skippedHours"));
        return new TelemetryResult(ok ? TelemetryResult.ACCEPTED : TelemetryResult.INCOMPLETE, out, flags,
                completeness, evaluated);
    }
}
