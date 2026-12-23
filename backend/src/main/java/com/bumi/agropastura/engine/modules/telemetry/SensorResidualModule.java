package com.bumi.agropastura.engine.modules.telemetry;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.trace.TraceValue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@code telemetry.residual@1}, subject = zone with a soil probe. Over the last {@code window_days} days:
 * residual_d = measured_d - predicted_d, where measured is the day's mean {@code soil_moisture_mm} feature (quality
 * measured only) and predicted is that day's latest accepted water-balance closing storage. Days missing either side
 * are skipped. With n &gt;= {@code min_days} pairs: bias = mean(residual), noise = sample stdev(residual).
 * {@code SENSOR_BIAS_SUSPECT} when |bias| &gt; {@code bias_mm} AND |bias| &gt; {@code persistence_k}·noise/√n (the
 * bias is persistent, not noise). Fewer pairs: incomplete, nothing is flagged or resolved.
 */
public class SensorResidualModule extends TelemetryModule {

    public static final String KEY = "telemetry.residual";
    public static final String BIAS = "SENSOR_BIAS_SUSPECT";

    public record DayPair(LocalDate date, Double measuredMm, Double predictedMm) {}

    public record ResidualConfig(int windowDays, int minDays, double biasMm, double persistenceK) {
        public static ResidualConfig from(Map<String, Object> c) {
            int window = whole(c, "window_days");
            int min = whole(c, "min_days");
            if (min < 2) throw new IllegalStateException("min_days must be >= 2 (sample stdev needs two pairs)");
            if (window < min) throw new IllegalStateException("window_days must be >= min_days");
            return new ResidualConfig(window, min, num(c, "bias_mm"), num(c, "persistence_k"));
        }
    }

    public record ResidualInput(List<DayPair> days, ResidualConfig config) {
        public ResidualInput {
            days = days == null ? List.of() : List.copyOf(days);
        }
    }

    private final ResidualInput in;
    private final List<Double> residuals = new ArrayList<>();
    private final List<Map<String, Object>> series = new ArrayList<>();

    public SensorResidualModule(ResidualInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(dailyResiduals(), pairCount(), bias(), noise(), persistenceThreshold(), biasCheck());
    }

    private FormulaStep dailyResiduals() {
        return step("daily_residual", ctx -> {
            residuals.clear();
            series.clear();
            for (DayPair p : in.days()) {
                String day = p.date().toString();
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("date", day);
                row.put("measuredMm", p.measuredMm() == null ? null : r(p.measuredMm()));
                row.put("predictedMm", p.predictedMm() == null ? null : r(p.predictedMm()));
                String why = p.measuredMm() == null ? "no measured daily soil_moisture_mm"
                        : p.predictedMm() == null ? "no accepted water-balance closing" : null;
                if (why != null) {
                    ctx.skipV2("residual[" + day + "]", why);
                    row.put("residualMm", null);
                    series.add(row);
                    continue;
                }
                double res = p.measuredMm() - p.predictedMm();
                residuals.add(res);
                row.put("residualMm", r(res));
                series.add(row);
                Map<String, TraceValue> tin = new LinkedHashMap<>();
                tin.put("M_measured", new TraceValue(p.measuredMm(), "mm", "telemetry_features", "measured"));
                tin.put("M_predicted", new TraceValue(p.predictedMm(), "mm", "water_balance_snapshots", "accepted"));
                ctx.step("residual[" + day + "]", "residual = M_measured - M_predicted", tin, List.of(), r(res), "mm");
            }
        });
    }

    private FormulaStep pairCount() {
        return step("paired_days", ctx -> {
            int n = residuals.size();
            ctx.put("pairedDays", n);
            Map<String, TraceValue> tin = new LinkedHashMap<>();
            tin.put("window_days", new TraceValue((double) in.config().windowDays(), "d", "calc_config", null));
            tin.put("min_days", new TraceValue((double) in.config().minDays(), "d", "calc_config", null));
            ctx.step("paired_days", "n = days with both measured and predicted", tin, List.of(), n, "d");
            if (n < in.config().minDays()) {
                ctx.flag("missingInputs", List.of("paired days " + n + " < " + in.config().minDays()));
                ctx.halt("too few paired days: " + n + " < " + in.config().minDays());
            }
        });
    }

    private FormulaStep bias() {
        return step("bias", ctx -> {
            double mean = residuals.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
            ctx.put("biasMm", mean);
            ctx.step("bias", "bias = mean(residual)", Map.of("n", TraceValue.of(residuals.size(), "d")), List.of(),
                    r(mean), "mm");
        });
    }

    private FormulaStep noise() {
        return step("noise", ctx -> {
            double mean = ctx.get("biasMm");
            double ss = 0;
            for (double v : residuals) ss += (v - mean) * (v - mean);
            double sd = Math.sqrt(ss / (residuals.size() - 1));
            ctx.put("noiseMm", sd);
            ctx.step("noise", "noise = sqrt(Σ(residual - bias)² / (n - 1))",
                    Map.of("n", TraceValue.of(residuals.size(), "d")), List.of(), r(sd), "mm");
        });
    }

    private FormulaStep persistenceThreshold() {
        return step("persistence_threshold", ctx -> {
            double t = in.config().persistenceK() * ctx.get("noiseMm") / Math.sqrt(residuals.size());
            ctx.put("persistenceThresholdMm", t);
            Map<String, TraceValue> tin = new LinkedHashMap<>();
            tin.put("k", new TraceValue(in.config().persistenceK(), "-", "calc_config", null));
            tin.put("noise", TraceValue.of(r(ctx.get("noiseMm")), "mm"));
            tin.put("n", TraceValue.of(residuals.size(), "d"));
            ctx.step("persistence_threshold", "threshold = k · noise / √n", tin, List.of(), r(t), "mm");
        });
    }

    private FormulaStep biasCheck() {
        return step("bias_check", ctx -> {
            double b = Math.abs(ctx.get("biasMm"));
            boolean big = b > in.config().biasMm();
            boolean persistent = b > ctx.get("persistenceThresholdMm");
            boolean suspect = big && persistent;
            ctx.flag("persistent", persistent);
            Map<String, TraceValue> tin = new LinkedHashMap<>();
            tin.put("|bias|", TraceValue.of(r(b), "mm"));
            tin.put("bias_mm", new TraceValue(in.config().biasMm(), "mm", "calc_config", null));
            tin.put("persistence_threshold", TraceValue.of(r(ctx.get("persistenceThresholdMm")), "mm"));
            ctx.step("bias_check", "suspect = |bias| > bias_mm AND |bias| > k·noise/√n", tin,
                    suspect ? List.of(BIAS) : List.of(), suspect ? 1 : 0, "bool");
            if (suspect) {
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("biasMm", r(ctx.get("biasMm")));
                d.put("noiseMm", r(ctx.get("noiseMm")));
                d.put("pairedDays", residuals.size());
                d.put("thresholdMm", in.config().biasMm());
                ctx.alert(new AlertDraft(BIAS, AlertDraft.WARNING, "Soil-moisture sensor reads "
                        + r(ctx.get("biasMm")) + " mm off the water balance on average over " + residuals.size()
                        + " days: check the probe calibration or placement.", d));
            }
        });
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        boolean ok = !c.isHalted();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("pairedDays", c.has("pairedDays") ? (int) c.get("pairedDays") : 0);
        out.put("windowDays", in.config().windowDays());
        out.put("biasMm", ok && c.has("biasMm") ? r(c.get("biasMm")) : null);
        out.put("noiseMm", ok && c.has("noiseMm") ? r(c.get("noiseMm")) : null);
        out.put("persistenceThresholdMm", ok && c.has("persistenceThresholdMm") ? r(c.get("persistenceThresholdMm")) : null);
        out.put("days", List.copyOf(series));

        Map<String, Object> flags = new LinkedHashMap<>(c.flags());
        flags.put("alertCodes", c.alerts().stream().map(AlertDraft::code).distinct().toList());
        Set<String> evaluated = new LinkedHashSet<>();
        if (ok) evaluated.add(BIAS);
        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", ok);
        completeness.put("missing", c.flags().getOrDefault("missingInputs", List.of()));
        return new TelemetryResult(ok ? TelemetryResult.ACCEPTED : TelemetryResult.INCOMPLETE, out, flags,
                completeness, evaluated);
    }
}
