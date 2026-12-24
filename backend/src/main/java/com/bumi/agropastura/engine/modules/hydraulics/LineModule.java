package com.bumi.agropastura.engine.modules.hydraulics;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.engine.trace.TraceValue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@code hydraulics.line@1}, subject = irrigation line, daily. For every window in which the line ran:
 * {@code Q_ratio = Q_actual / Q_expected}, where Q_expected is the full line flow while one zone runs and the sum of the
 * running shares otherwise, and {@code P_ratio = P_running / P_nominal}.
 *
 * <p>Low flow with high pressure is {@code CLOGGED_LINE}; high flow with low pressure is {@code PIPE_BURST_LEAK}; any
 * other flow outside the band is {@code SUSPECT_CLOG_OR_LEAK} (pressure unknown, or it fits neither pattern). One
 * diagnosis per day, the most severe window. A window without usable flow is skipped; with no usable window at all the
 * run is incomplete and water_balance@2 checks its zone meter instead.
 */
public class LineModule extends TelemetryModule {

    public static final String KEY = "hydraulics.line";
    public static final String BURST = "PIPE_BURST_LEAK";
    public static final String CLOGGED = "CLOGGED_LINE";
    public static final String SUSPECT = "SUSPECT_CLOG_OR_LEAK";
    /** Most severe first. */
    private static final List<String> CODES = List.of(BURST, CLOGGED, SUSPECT);

    public record LineConfig(double qLow, double qHigh, double pLow, double pHigh, double minWindowMin,
                             double runningFlowFraction, double minCompleteness, double maxGapShare) {
        public static LineConfig from(Map<String, Object> c) {
            LineConfig l = new LineConfig(num(c, "q_low"), num(c, "q_high"), num(c, "p_low"), num(c, "p_high"),
                    num(c, "min_window_min"), num(c, "running_flow_fraction"), num(c, "min_completeness"),
                    num(c, "max_gap_share"));
            if (l.qLow() > l.qHigh() || l.pLow() > l.pHigh())
                throw new IllegalStateException("hydraulics.line: a low threshold is above its high threshold");
            return l;
        }
    }

    /**
     * One window in which the line ran.
     *
     * @param runMin       minutes the line ran
     * @param weightedMin  minutes times the running share of the line (1 while one zone runs)
     * @param meanFlowLMin metered mean flow over {@code meteredMin}; null when unusable
     * @param pressureKpa  mean pressure while running; null when unknown
     * @param problem      why the window cannot be judged; null when it can
     */
    public record Window(String label, double runMin, double weightedMin, Double meanFlowLMin, double meteredMin,
                         Double pressureKpa, String problem) {
        public boolean usable() {
            return problem == null && meanFlowLMin != null && weightedMin > 0;
        }

        public double actualL() {
            return meanFlowLMin * meteredMin;
        }
    }

    /** @param unloggedFlow the meter saw flow on a day without any logged irrigation */
    public record LineInput(double lineFlowLMin, Double nominalPressureKpa, List<Window> windows, boolean unloggedFlow,
                            LineConfig config) {
        public LineInput {
            if (!(lineFlowLMin > 0)) throw new IllegalStateException("line flow must be above 0");
            if (nominalPressureKpa != null && !(nominalPressureKpa > 0))
                throw new IllegalStateException("nominal pressure must be above 0");
            windows = List.copyOf(windows);
        }

        public boolean decidable() {
            return windows.stream().anyMatch(Window::usable);
        }
    }

    private final LineInput in;
    private final List<Map<String, Object>> rows = new ArrayList<>();
    private final List<String> found = new ArrayList<>();

    public LineModule(LineInput in) {
        this.in = in;
    }

    /** The day's diagnosis (an alert code), or null when no usable window is out of range. */
    public static String fault(LineInput in) {
        return in.windows().stream().filter(Window::usable).map(w -> diagnose(in, w)).filter(c -> c != null)
                .min(java.util.Comparator.comparing(CODES::indexOf)).orElse(null);
    }

    private static String diagnose(LineInput in, Window w) {
        double q = w.actualL() / (in.lineFlowLMin() * w.weightedMin());
        boolean low = q < in.config().qLow(), high = q > in.config().qHigh();
        if (!low && !high) return null;
        Double p = pressureRatio(in, w);
        if (low && p != null && p > in.config().pHigh()) return CLOGGED;
        if (high && p != null && p < in.config().pLow()) return BURST;
        return SUSPECT;
    }

    private static Double pressureRatio(LineInput in, Window w) {
        return in.nominalPressureKpa() == null || w.pressureKpa() == null ? null : w.pressureKpa() / in.nominalPressureKpa();
    }

    @Override
    public String name() {
        return KEY;
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(step("input_completeness", this::completeness), step("windows", this::windows),
                step("diagnosis", this::diagnosis));
    }

    private void completeness(CalculationContext c) {
        long usable = in.windows().stream().filter(Window::usable).count();
        List<String> missing = new ArrayList<>(), optional = new ArrayList<>();
        if (in.windows().isEmpty()) missing.add("irrigation_log");
        else if (usable == 0) missing.add("line_flow");
        if (in.nominalPressureKpa() == null) optional.add("nominal_pressure");
        if (usable > 0 && in.windows().stream().anyMatch(w -> w.usable() && w.pressureKpa() == null)) optional.add("line_pressure");
        if (usable > 0 && usable < in.windows().size()) optional.add("line_flow_of_some_windows");
        c.flag("optionalMissing", optional);
        c.step("input_completeness", "n = windows with usable flow ; required n >= 1",
                Map.of("windows", TraceValue.of(in.windows().size(), "windows")), List.of(), usable, "windows",
                in.unloggedFlow() && in.windows().isEmpty() ? "the meter saw flow but no irrigation is logged" : null);
        if (!missing.isEmpty()) {
            for (Window w : in.windows()) c.skipV2("q_ratio[" + w.label() + "]", String.valueOf(w.problem()));
            c.flag("missingInputs", missing);
            c.halt("missing " + String.join(", ", missing));
        }
    }

    private void windows(CalculationContext c) {
        rows.clear();
        found.clear();
        for (Window w : in.windows()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("window", w.label());
            rows.add(row);
            if (!w.usable()) {
                c.skipV2("q_ratio[" + w.label() + "]", String.valueOf(w.problem()));
                row.put("skipped", w.problem());
                continue;
            }
            double expected = in.lineFlowLMin() * w.weightedMin(), actual = w.actualL(), q = actual / expected;
            c.step("expected_volume[" + w.label() + "]", "V_exp = line_flow * share_minutes (minutes * running share, 1 while one zone runs)",
                    in("line_flow", tv(in.lineFlowLMin(), "L/min"), "share_minutes", tv(r(w.weightedMin()), "min"),
                            "minutes", tv(r(w.runMin()), "min")), List.of(), r(expected), "L");
            c.step("actual_volume[" + w.label() + "]", "V_act = mean flow * metered minutes",
                    in("flow", new TraceValue(r(w.meanFlowLMin()), "L/min", "telemetry_readings", "measured"),
                            "metered_minutes", tv(r(w.meteredMin()), "min")), List.of(), r(actual), "L");
            c.step("q_ratio[" + w.label() + "]", "Q_ratio = V_act / V_exp", in("V_act", tv(r(actual), "L"),
                    "V_exp", tv(r(expected), "L")), List.of(), r(q), "-");
            Double p = pressureRatio(in, w);
            if (p == null) {
                c.skipV2("p_ratio[" + w.label() + "]", in.nominalPressureKpa() == null
                        ? "the line has no nominal pressure" : "no pressure while the line ran");
            } else {
                c.step("p_ratio[" + w.label() + "]", "P_ratio = P_running / P_nominal", in(
                        "P_running", new TraceValue(r(w.pressureKpa()), "kPa", "telemetry_readings", "measured"),
                        "P_nominal", new TraceValue(in.nominalPressureKpa(), "kPa", "irrigation_line_attribute_versions", null)),
                        List.of(), r(p), "-");
            }
            String code = diagnose(in, w);
            if (code != null) found.add(code);
            row.put("expectedL", r(expected));
            row.put("actualL", r(actual));
            row.put("qRatio", r(q));
            if (p != null) row.put("pRatio", r(p));
            if (code != null) row.put("code", code);
        }
    }

    private void diagnosis(CalculationContext c) {
        String code = fault(in);
        LineConfig k = in.config();
        c.step("diagnosis", "Q < q_low and P > p_high: clog ; Q > q_high and P < p_low: burst ; other Q outside the band: suspect",
                in("q_low", tv(k.qLow(), "-"), "q_high", tv(k.qHigh(), "-"), "p_low", tv(k.pLow(), "-"),
                        "p_high", tv(k.pHigh(), "-")), code == null ? List.of() : List.of(code), found.size(), "windows",
                "output: windows out of range");
        if (code == null) return;
        Map<String, Object> worst = rows.stream().filter(x -> code.equals(x.get("code"))).findFirst().orElseThrow();
        String pressure = worst.containsKey("pRatio")
                ? "pressure is " + percent(worst.get("pRatio")) + " of nominal" : "pressure is unknown";
        String what = switch (code) {
            case BURST -> "suspect a burst or a large leak.";
            case CLOGGED -> "suspect a clogged line.";
            default -> "suspect a clog or a leak; the pressure does not confirm which.";
        };
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("windows", rows.stream().filter(x -> x.containsKey("code")).toList());
        c.alert(new AlertDraft(code, BURST.equals(code) ? AlertDraft.CRITICAL : AlertDraft.WARNING, "Flow is "
                + percent(worst.get("qRatio")) + " of expected and " + pressure + ": " + what, d));
    }

    private static String percent(Object ratio) {
        return Math.round(((Number) ratio).doubleValue() * 100) + "%";
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        boolean ok = !c.isHalted();
        String code = ok ? fault(in) : null;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("windows", List.copyOf(rows));
        if (code != null) out.put("diagnosis", code);
        Map<String, Object> flags = new LinkedHashMap<>(c.flags());
        flags.put("alertCodes", c.alerts().stream().map(AlertDraft::code).toList());
        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", ok);
        completeness.put("missing", c.flags().getOrDefault("missingInputs", List.of()));
        completeness.put("optionalMissing", c.flags().getOrDefault("optionalMissing", List.of()));
        // a window we did not see may hold a fault: then only the found code and the less severe ones are decided
        List<String> decided = !ok ? List.of() : in.windows().stream().allMatch(Window::usable) ? CODES
                : code == null ? List.of() : CODES.subList(CODES.indexOf(code), CODES.size());
        return new TelemetryResult(ok ? TelemetryResult.ACCEPTED : TelemetryResult.INCOMPLETE, out, flags, completeness,
                Set.copyOf(decided));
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
