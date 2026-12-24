package com.bumi.agropastura.engine.modules.telemetry;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.trace.TraceValue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@code telemetry.dewpoint@1}, subject = zone, one farm-local day over its closed hours.
 * <p>Magnus per hour from the hourly mean air temperature T and mean relative humidity RH:
 * {@code γ = ln(RH/100) + b·T/(c+T)}, {@code Td = c·γ/(b-γ)} (b = 17.62, c = 243.12 °C, from config).
 * <p>{@code CONDENSATION_RISK} when that hour's minimum air temperature minus Td is at most
 * {@code condensation_margin_c}. <b>Proxy:</b> there is no leaf/surface temperature sensor, so the hourly minimum
 * <em>air</em> temperature stands in for the surface temperature. Surfaces cooled by radiation at night can be
 * colder than the air, so this proxy can under-state the risk.
 * <p>An hour without T, RH or min T (or with RH outside (0, 100]) is skipped and counted, never filled. The day is
 * accepted with at least {@code min_valid_hours} valid hours; otherwise it is incomplete.
 */
public class DewPointModule extends TelemetryModule {

    public static final String KEY = "telemetry.dewpoint";
    public static final String RISK = "CONDENSATION_RISK";

    public record HourSample(Instant hourStart, Double meanTempC, Double meanRhPct, Double minTempC) {}

    public record DewPointConfig(double magnusB, double magnusC, double condensationMarginC, int minValidHours) {
        public static DewPointConfig from(Map<String, Object> c) {
            int min = whole(c, "min_valid_hours");
            if (min < 1) throw new IllegalStateException("min_valid_hours must be >= 1");
            return new DewPointConfig(num(c, "magnus_b"), num(c, "magnus_c"), num(c, "condensation_margin_c"), min);
        }
    }

    public record DewPointInput(List<HourSample> hours, DewPointConfig config) {
        public DewPointInput {
            hours = hours == null ? List.of() : List.copyOf(hours);
        }
    }

    private final DewPointInput in;
    private final List<Map<String, Object>> series = new ArrayList<>();

    public DewPointModule(DewPointInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    /** Magnus dew point (°C). Caller guarantees 0 &lt; RH &lt;= 100. */
    public static double dewPoint(double tempC, double rhPct, double b, double c) {
        double gamma = Math.log(rhPct / 100.0) + b * tempC / (c + tempC);
        return c * gamma / (b - gamma);
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(hourly(), validHours(), minDepression(), riskHours());
    }

    private FormulaStep hourly() {
        return step("hourly_dew_point", ctx -> {
            DewPointConfig cfg = in.config();
            series.clear();
            int valid = 0, skipped = 0, risk = 0;
            Double minDep = null;
            for (HourSample h : in.hours()) {
                String hour = h.hourStart().toString();
                String why = h.meanTempC() == null ? "no mean temp_c" : h.meanRhPct() == null ? "no mean rh_pct"
                        : h.minTempC() == null ? "no min temp_c"
                        : !(h.meanRhPct() > 0 && h.meanRhPct() <= 100) ? "rh_pct outside (0, 100]" : null;
                Double td = null;
                if (why == null) {
                    double v = dewPoint(h.meanTempC(), h.meanRhPct(), cfg.magnusB(), cfg.magnusC());
                    if (Double.isFinite(v)) td = v;
                    else why = "dew point undefined";
                }
                if (why != null) {
                    skipped++;
                    ctx.skipV2("dew_point[" + hour + "]", why);
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("hourStart", hour);
                    row.put("skipped", why);
                    series.add(row);
                    continue;
                }
                valid++;
                Map<String, TraceValue> tin = new LinkedHashMap<>();
                tin.put("T", new TraceValue(h.meanTempC(), "°C", "telemetry_features", "measured"));
                tin.put("RH", new TraceValue(h.meanRhPct(), "%", "telemetry_features", "measured"));
                tin.put("b", TraceValue.of(cfg.magnusB(), "-"));
                tin.put("c", TraceValue.of(cfg.magnusC(), "°C"));
                ctx.step("dew_point[" + hour + "]", "γ = ln(RH/100) + b·T/(c+T); Td = c·γ/(b-γ)", tin, List.of(),
                        r(td), "°C");

                double dep = h.minTempC() - td;
                boolean isRisk = dep <= cfg.condensationMarginC();
                if (isRisk) risk++;
                minDep = minDep == null ? dep : Math.min(minDep, dep);
                Map<String, TraceValue> din = new LinkedHashMap<>();
                din.put("T_min_air", new TraceValue(h.minTempC(), "°C", "telemetry_features", "measured"));
                din.put("Td", TraceValue.of(r(td), "°C"));
                din.put("condensation_margin_c", new TraceValue(cfg.condensationMarginC(), "°C", "calc_config", null));
                ctx.step("depression[" + hour + "]",
                        "depression = T_min_air - Td (min air temperature as surface-temperature proxy)", din,
                        isRisk ? List.of(RISK) : List.of(), r(dep), "°C");

                Map<String, Object> row = new LinkedHashMap<>();
                row.put("hourStart", hour);
                row.put("tempC", r(h.meanTempC()));
                row.put("rhPct", r(h.meanRhPct()));
                row.put("minTempC", r(h.minTempC()));
                row.put("dewPointC", r(td));
                row.put("depressionC", r(dep));
                row.put("risk", isRisk);
                series.add(row);
            }
            ctx.put("validHours", valid);
            ctx.put("skippedHours", skipped);
            ctx.put("riskHoursRaw", risk);
            if (minDep != null) ctx.put("minDepressionRaw", minDep);
        });
    }

    private FormulaStep validHours() {
        return step("valid_hours", ctx -> {
            double valid = ctx.get("validHours");
            Map<String, TraceValue> tin = new LinkedHashMap<>();
            tin.put("skipped_hours", TraceValue.of(ctx.get("skippedHours"), "h"));
            tin.put("min_valid_hours", new TraceValue((double) in.config().minValidHours(), "h", "calc_config", null));
            ctx.step("valid_hours", "count of hours with T, RH and min T", tin, List.of(), valid, "h");
            if (valid < in.config().minValidHours()) {
                ctx.flag("missingInputs", List.of("hourly temp_c/rh_pct: " + (int) valid + " valid < "
                        + in.config().minValidHours()));
                ctx.halt("too few valid hours: " + (int) valid + " < " + in.config().minValidHours());
            }
        });
    }

    private FormulaStep minDepression() {
        return step("min_depression", ctx -> {
            double m = ctx.get("minDepressionRaw");
            ctx.put("minDepressionC", m);
            ctx.step("min_depression", "min over hours of (T_min_air - Td)", Map.of(), List.of(), r(m), "°C");
        });
    }

    private FormulaStep riskHours() {
        return step("risk_hours", ctx -> {
            double n = ctx.get("riskHoursRaw");
            ctx.put("riskHours", n);
            Map<String, TraceValue> tin = new LinkedHashMap<>();
            tin.put("condensation_margin_c", new TraceValue(in.config().condensationMarginC(), "°C", "calc_config", null));
            ctx.step("risk_hours", "count of hours with T_min_air - Td <= condensation_margin_c", tin,
                    n > 0 ? List.of(RISK) : List.of(), n, "h");
            if (n > 0) {
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("riskHours", (int) n);
                d.put("minDepressionC", r(ctx.get("minDepressionC")));
                d.put("marginC", in.config().condensationMarginC());
                d.put("proxy", "min air temperature used as surface temperature (no surface sensor)");
                ctx.alert(new AlertDraft(RISK, AlertDraft.WARNING, (int) n
                        + " h with air temperature within " + in.config().condensationMarginC()
                        + " °C of the dew point: condensation risk.", d));
            }
        });
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        boolean ok = !c.isHalted();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("validHours", c.has("validHours") ? (int) c.get("validHours") : 0);
        out.put("skippedHours", c.has("skippedHours") ? (int) c.get("skippedHours") : 0);
        out.put("minDepressionC", ok && c.has("minDepressionC") ? r(c.get("minDepressionC")) : null);
        out.put("riskHours", ok && c.has("riskHours") ? (int) c.get("riskHours") : null);
        out.put("marginC", in.config().condensationMarginC());
        out.put("surfaceTemperatureProxy", "min_air_temp_c");
        out.put("hours", List.copyOf(series));

        Map<String, Object> flags = new LinkedHashMap<>(c.flags());
        flags.put("alertCodes", c.alerts().stream().map(AlertDraft::code).distinct().toList());
        Set<String> evaluated = new LinkedHashSet<>();
        if (ok) evaluated.add(RISK);
        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", ok);
        completeness.put("missing", c.flags().getOrDefault("missingInputs", List.of()));
        completeness.put("skippedHours", out.get("skippedHours"));
        return new TelemetryResult(ok ? TelemetryResult.ACCEPTED : TelemetryResult.INCOMPLETE, out, flags,
                completeness, evaluated);
    }
}
