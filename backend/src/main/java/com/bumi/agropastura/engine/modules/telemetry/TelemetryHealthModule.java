package com.bumi.agropastura.engine.modules.telemetry;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.trace.TraceValue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@code telemetry.health@1}, subject = device.
 * <ul>
 *   <li>minutes since last seen = (evaluatedAt - max(received_at)) / 60. Never seen: missing, and the device is
 *       stale;</li>
 *   <li>{@code TELEMETRY_STALE}: never seen, or minutes since last seen &gt; {@code stale_after_min} (device type);</li>
 *   <li>battery slope (V/day): ordinary least squares over the hourly {@code battery_v} points of the window, only with
 *       at least {@code battery_min_points} points;</li>
 *   <li>runway (days) = max(0, (V_now - V_min) / -slope), only when slope &lt; 0; V_now is the latest hourly point;</li>
 *   <li>{@code BATTERY_SERVICE_DUE}: runway &lt; {@code battery_service_days}.</li>
 * </ul>
 * The run is accepted when staleness was decidable (the device type has {@code stale_after_min}). Battery inputs are
 * optional: when they are insufficient the battery steps are skipped and BATTERY_SERVICE_DUE is not evaluated.
 */
public class TelemetryHealthModule extends TelemetryModule {

    public static final String KEY = "telemetry.health";
    public static final String STALE = "TELEMETRY_STALE";
    public static final String BATTERY_DUE = "BATTERY_SERVICE_DUE";

    public record BatteryPoint(Instant at, double volts) {}

    public record HealthConfig(int batteryMinPoints, double batteryServiceDays) {
        public static HealthConfig from(Map<String, Object> c) {
            windowDays(c);
            int min = whole(c, "battery_min_points");
            if (min < 2) throw new IllegalStateException("battery_min_points must be >= 2 for a linear fit");
            return new HealthConfig(min, num(c, "battery_service_days"));
        }

        /** Look-back of the battery fit (days); used by the service to select the points. */
        public static int windowDays(Map<String, Object> c) {
            int d = whole(c, "battery_window_days");
            if (d < 1) throw new IllegalStateException("battery_window_days must be >= 1");
            return d;
        }
    }

    public record HealthInput(Instant evaluatedAt, Instant lastReceivedAt, Integer staleAfterMin,
                              List<BatteryPoint> battery, Double vMin, HealthConfig config) {
        public HealthInput {
            battery = battery == null ? List.of() : List.copyOf(battery);
        }
    }

    private final HealthInput in;

    public TelemetryHealthModule(HealthInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(minutesSinceLastSeen(), staleCheck(), batterySlope(), batteryRunway(), batteryServiceCheck());
    }

    private FormulaStep minutesSinceLastSeen() {
        return step("minutes_since_last_seen", ctx -> {
            if (in.lastReceivedAt() == null) {
                ctx.flag("neverSeen", true);
                ctx.skipV2("minutes_since_last_seen", "no reading ever received");
                return;
            }
            double minutes = Duration.between(in.lastReceivedAt(), in.evaluatedAt()).toMillis() / 60000.0;
            ctx.put("minutesSinceLastSeen", minutes);
            Map<String, TraceValue> inputs = new LinkedHashMap<>();
            inputs.put("evaluated_at_epoch_s", new TraceValue((double) in.evaluatedAt().getEpochSecond(), "s", "clock", null));
            inputs.put("last_received_at_epoch_s", new TraceValue((double) in.lastReceivedAt().getEpochSecond(), "s",
                    "telemetry_readings.received_at", "measured"));
            ctx.step("minutes_since_last_seen", "minutes = (evaluated_at - max(received_at)) / 60", inputs, List.of(),
                    r(minutes), "min");
        });
    }

    private FormulaStep staleCheck() {
        return step("stale_check", ctx -> {
            if (in.staleAfterMin() == null) {
                ctx.flag("missingInputs", List.of("stale_after_min"));
                ctx.halt("device type version has no stale_after_min");
                ctx.skipV2("stale_check", "device type version has no stale_after_min");
                return;
            }
            boolean never = in.lastReceivedAt() == null;
            boolean stale = never || ctx.get("minutesSinceLastSeen") > in.staleAfterMin();
            ctx.flag("stale", stale);
            Map<String, TraceValue> inputs = new LinkedHashMap<>();
            inputs.put("minutes_since_last_seen", never ? new TraceValue(null, "min", null, "missing")
                    : TraceValue.of(r(ctx.get("minutesSinceLastSeen")), "min"));
            inputs.put("stale_after_min", new TraceValue((double) in.staleAfterMin(), "min", "device_type_version", null));
            ctx.step("stale_check", "stale = never_seen OR minutes_since_last_seen > stale_after_min", inputs,
                    stale ? List.of(STALE) : List.of(), stale ? 1 : 0, "bool");
            if (stale) {
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("staleAfterMin", in.staleAfterMin());
                d.put("minutesSinceLastSeen", never ? null : r(ctx.get("minutesSinceLastSeen")));
                d.put("lastReceivedAt", never ? null : in.lastReceivedAt().toString());
                ctx.alert(new AlertDraft(STALE, AlertDraft.WARNING, never
                        ? "Device has never sent telemetry."
                        : "No telemetry for " + Math.round(ctx.get("minutesSinceLastSeen")) + " min (limit "
                                + in.staleAfterMin() + " min).", d));
            }
        });
    }

    private FormulaStep batterySlope() {
        return step("battery_slope", ctx -> {
            List<BatteryPoint> pts = in.battery();
            ctx.put("batteryPoints", pts.size());
            if (pts.size() < in.config().batteryMinPoints()) {
                optionalMissing(ctx, "battery_v points " + pts.size() + " < " + in.config().batteryMinPoints());
                ctx.skipV2("battery_slope", "insufficient battery points: " + pts.size() + " < "
                        + in.config().batteryMinPoints());
                return;
            }
            Instant origin = pts.get(0).at();
            int n = pts.size();
            double sx = 0, sy = 0;
            double[] x = new double[n];
            for (int i = 0; i < n; i++) {
                x[i] = Duration.between(origin, pts.get(i).at()).toMillis() / 86_400_000.0;
                sx += x[i];
                sy += pts.get(i).volts();
            }
            double mx = sx / n, my = sy / n, sxx = 0, sxy = 0;
            for (int i = 0; i < n; i++) {
                sxx += (x[i] - mx) * (x[i] - mx);
                sxy += (x[i] - mx) * (pts.get(i).volts() - my);
            }
            if (!(sxx > 0)) {
                optionalMissing(ctx, "battery_v points share one timestamp");
                ctx.skipV2("battery_slope", "battery points have no time spread");
                return;
            }
            // resolution 1 µV/day: below it the fit is floating-point noise (a flat series must not yield a
            // 10^15-day runway), so the slope is kept at the traced 6-decimal precision
            double slope = r6(sxy / sxx) + 0.0;   // + 0.0 turns -0.0 into 0.0
            ctx.put("batterySlope", slope);
            ctx.put("batteryNowV", pts.get(n - 1).volts());
            Map<String, TraceValue> inputs = new LinkedHashMap<>();
            inputs.put("n", TraceValue.of(n, "-"));
            inputs.put("mean_t", TraceValue.of(r(mx), "d"));
            inputs.put("mean_v", TraceValue.of(r(my), "V"));
            inputs.put("Sxx", TraceValue.of(sxx, "d2"));
            inputs.put("Sxy", TraceValue.of(sxy, "V*d"));
            ctx.step("battery_slope", "slope = Sxy / Sxx (least squares over hourly battery_v)", inputs, List.of(),
                    r6(slope), "V/d");
        });
    }

    private FormulaStep batteryRunway() {
        return step("battery_runway", ctx -> {
            if (!ctx.has("batterySlope")) {
                ctx.skipV2("battery_runway", "no battery slope");
                return;
            }
            double slope = ctx.get("batterySlope");
            if (slope >= 0) {
                ctx.flag("batteryNotDischarging", true);
                ctx.skipV2("battery_runway", "not discharging (slope >= 0)");
                return;
            }
            if (in.vMin() == null) {
                optionalMissing(ctx, "battery v_min");
                ctx.skipV2("battery_runway", "device type version has no battery v_min");
                return;
            }
            double vNow = ctx.get("batteryNowV");
            // V_now is the last hourly point, which may be hours or days old for a quiet device: the runway is
            // counted from that point, so the time already elapsed until evaluation is taken off
            Instant lastAt = in.battery().get(in.battery().size() - 1).at();
            double elapsedDays = Math.max(0, Duration.between(lastAt, in.evaluatedAt()).toMillis() / 86_400_000.0);
            double runway = Math.max(0, (vNow - in.vMin()) / -slope - elapsedDays);
            ctx.put("batteryRunwayDays", runway);
            Map<String, TraceValue> inputs = new LinkedHashMap<>();
            inputs.put("V_now", new TraceValue(r(vNow), "V", "telemetry_readings", "measured"));
            inputs.put("V_min", new TraceValue(in.vMin(), "V", "device_type_version", null));
            inputs.put("slope", TraceValue.of(r6(slope), "V/d"));
            inputs.put("elapsed_since_last_point", TraceValue.of(r6(elapsedDays), "d"));
            ctx.step("battery_runway", "runway = max(0, (V_now - V_min) / -slope - elapsed_since_last_point)", inputs,
                    List.of(), r(runway), "d");
        });
    }

    private FormulaStep batteryServiceCheck() {
        return step("battery_service_check", ctx -> {
            boolean notDischarging = Boolean.TRUE.equals(ctx.flags().get("batteryNotDischarging"));
            if (!ctx.has("batteryRunwayDays") && !notDischarging) {
                ctx.skipV2("battery_service_check", "no battery runway");
                return;
            }
            ctx.flag("batteryEvaluated", true);
            Map<String, TraceValue> inputs = new LinkedHashMap<>();
            inputs.put("runway", ctx.has("batteryRunwayDays") ? TraceValue.of(r(ctx.get("batteryRunwayDays")), "d")
                    : new TraceValue(null, "d", null, "not_discharging"));
            inputs.put("battery_service_days", new TraceValue(in.config().batteryServiceDays(), "d", "calc_config", null));
            boolean due = ctx.has("batteryRunwayDays") && ctx.get("batteryRunwayDays") < in.config().batteryServiceDays();
            ctx.step("battery_service_check", "due = runway < battery_service_days", inputs,
                    due ? List.of(BATTERY_DUE) : List.of(), due ? 1 : 0, "bool");
            if (due) {
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("runwayDays", r(ctx.get("batteryRunwayDays")));
                d.put("slopeVPerDay", r6(ctx.get("batterySlope")));
                d.put("batteryNowV", r(ctx.get("batteryNowV")));
                d.put("vMin", in.vMin());
                d.put("serviceDays", in.config().batteryServiceDays());
                ctx.alert(new AlertDraft(BATTERY_DUE, AlertDraft.WARNING, "Battery reaches its minimum voltage in about "
                        + r(ctx.get("batteryRunwayDays")) + " days; schedule a battery service.", d));
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static void optionalMissing(CalculationContext ctx, String what) {
        List<String> l = new ArrayList<>((List<String>) ctx.flags().getOrDefault("optionalMissing", List.of()));
        l.add(what);
        ctx.flag("optionalMissing", l);
    }

    static double r6(double v) {
        return Math.round(v * 1_000_000.0) / 1_000_000.0;
    }

    @Override
    @SuppressWarnings("unchecked")
    public TelemetryResult resultOf(CalculationContext c) {
        boolean ok = !c.isHalted();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("evaluatedAt", in.evaluatedAt().toString());
        out.put("lastReceivedAt", in.lastReceivedAt() == null ? null : in.lastReceivedAt().toString());
        out.put("minutesSinceLastSeen", c.has("minutesSinceLastSeen") ? r(c.get("minutesSinceLastSeen")) : null);
        out.put("staleAfterMin", in.staleAfterMin());
        out.put("stale", c.flags().get("stale"));
        out.put("batteryPoints", c.has("batteryPoints") ? (int) c.get("batteryPoints") : 0);
        out.put("batterySlopeVPerDay", c.has("batterySlope") ? r6(c.get("batterySlope")) : null);
        out.put("batteryNowV", c.has("batteryNowV") ? r(c.get("batteryNowV")) : null);
        out.put("batteryVMin", in.vMin());
        out.put("batteryRunwayDays", c.has("batteryRunwayDays") ? r(c.get("batteryRunwayDays")) : null);

        Map<String, Object> flags = new LinkedHashMap<>(c.flags());
        flags.put("alertCodes", c.alerts().stream().map(AlertDraft::code).distinct().toList());

        Set<String> evaluated = new LinkedHashSet<>();
        if (ok) evaluated.add(STALE);
        if (ok && Boolean.TRUE.equals(c.flags().get("batteryEvaluated"))) evaluated.add(BATTERY_DUE);

        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", ok);
        completeness.put("missing", c.flags().getOrDefault("missingInputs", List.of()));
        completeness.put("optionalMissing", c.flags().getOrDefault("optionalMissing", List.of()));
        return new TelemetryResult(ok ? TelemetryResult.ACCEPTED : TelemetryResult.INCOMPLETE, out, flags,
                completeness, evaluated);
    }
}
