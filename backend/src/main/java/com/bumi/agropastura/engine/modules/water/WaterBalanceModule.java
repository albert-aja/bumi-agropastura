package com.bumi.agropastura.engine.modules.water;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.CalculationModule;
import com.bumi.agropastura.engine.FormulaStep;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static com.bumi.agropastura.engine.CalculationContext.r;

/**
 * Daily root-zone water balance (mm):
 * closing = opening + effectiveRain + effectiveIrrigation - ETc - drainage - surplusRunoff
 *
 * Missing inputs are never defaulted. If a required input is missing the run is INCOMPLETE:
 * no closing storage is produced and later steps are skipped (and traced as skipped).
 * Irrigation is three-way: planned (schedule), actual (logged), effective (what reaches the root zone).
 * Nothing here is keyed on a crop or soil name.
 */
public class WaterBalanceModule implements CalculationModule {

    public static final String ACCEPTED = "accepted";
    public static final String INCOMPLETE = "incomplete";
    public static final String OK = "OK";
    public static final String STRESS = "STRESS";
    public static final String CRITICAL = "CRITICAL";

    private final WaterBalanceInput in;

    public WaterBalanceModule(WaterBalanceInput in) {
        this.in = in;
    }

    public record Result(String acceptance, Double openingMm, Double closingMm, String waterStatus,
                         Double plannedIrrigationMm, Double actualIrrigationMm, Double effectiveIrrigationMm,
                         Map<String, Object> outputs, Map<String, Object> flags,
                         Map<String, Object> completeness) {
        public boolean accepted() {
            return ACCEPTED.equals(acceptance);
        }
    }

    public static CalculationContext toContext(WaterBalanceInput in) {
        return new CalculationContext()
                .put("kc", in.kc())
                .put("areaM2", in.areaM2())
                .put("fcMm", in.fieldCapacityMm())
                .put("wpMm", in.wiltingPointMm())
                .put("maxDrainMm", in.maxDailyDrainageMm())
                .put("rafFraction", in.readilyAvailableFraction())
                .put("runoffFactor", in.runoffFactor())
                .put("cutoff", in.irrigationCutoff() ? 1 : 0)
                .putText("stage", in.stage())
                .putIfKnown("rainfallMm", valid(in.rainfallMm(), in.rainfallQuality()))
                .putIfKnown("et0Mm", valid(in.et0Mm(), in.et0Quality()))
                .putIfKnown("tempMaxC", valid(in.tempMaxC(), in.tempMaxQuality()))
                .putIfKnown("measuredMm", valid(in.soilMoistureMm(), in.soilMoistureQuality()))
                .putIfKnown("heatThresholdC", in.heatThresholdC())
                .putIfKnown("plannedMm", in.plannedIrrigationMm())
                .putIfKnown("loggedActualMm", in.actualIrrigationMm())
                .putIfKnown("openingMm", in.openingMm());
    }

    /** Value counts only when present AND not tagged missing. */
    private static Double valid(Double v, String quality) {
        return v == null || "missing".equals(quality) ? null : v;
    }

    public static Result result(WaterBalanceInput in, CalculationContext c) {
        boolean ok = !c.isHalted();
        Map<String, Object> out = new LinkedHashMap<>();
        for (String k : List.of("etcMm", "effectiveRainMm", "rainRunoffMm", "drainageMm", "surplusRunoffMm",
                "totalRunoffMm", "thresholdMm", "recommendedIrrigationMm")) {
            if (c.has(k)) out.put(k, r(c.get(k)));
        }
        Map<String, Object> flags = new LinkedHashMap<>(c.flags());
        flags.put("irrigationCutoff", in.irrigationCutoff());
        flags.put("stage", in.stage());
        if (ok) flags.put("waterStatus", c.text("waterStatus"));
        flags.put("alertCodes", c.alerts().stream().map(AlertDraft::code).distinct().toList());
        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", ok);
        completeness.put("missing", c.flags().getOrDefault("missingInputs", List.of()));
        completeness.put("optionalMissing", c.flags().getOrDefault("optionalMissing", List.of()));
        completeness.put("nonMeasured", c.flags().getOrDefault("inputQuality", Map.of()));
        return new Result(ok ? ACCEPTED : INCOMPLETE,
                c.has("openingMm") ? r(c.get("openingMm")) : null,
                ok ? r(c.get("closingMm")) : null,
                ok ? c.text("waterStatus") : null,
                c.has("plannedMm") ? r(c.get("plannedMm")) : null,
                c.has("actualMm") ? r(c.get("actualMm")) : null,
                c.has("effectiveIrrigationMm") ? r(c.get("effectiveIrrigationMm")) : null,
                out, flags, completeness);
    }

    @Override
    public String name() {
        return "water_balance";
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(completeness(in), irrigationThreeWay(in), effectiveRain(), cropEt(), heatCheck(),
                budget(), drainage(), closing(), stress(), recommendation(), sensorReconcile(in));
    }

    /** Fresh context for this module's input. */
    public CalculationContext newContext() {
        return toContext(in);
    }

    public Result resultOf(CalculationContext c) {
        return result(in, c);
    }

    // 1. required inputs present? optional ones? quality of what is present?
    private FormulaStep completeness(WaterBalanceInput in) {
        return step("input_completeness", true, ctx -> {
            List<String> missing = new ArrayList<>();
            List<String> optionalMissing = new ArrayList<>();
            Map<String, String> nonMeasured = new LinkedHashMap<>();
            Map<String, Object> avail = new LinkedHashMap<>();

            check("rainfall_mm", ctx.has("rainfallMm"), in.rainfallQuality(), in, missing, optionalMissing, nonMeasured, avail);
            check("et0_mm", ctx.has("et0Mm"), in.et0Quality(), in, missing, optionalMissing, nonMeasured, avail);
            check("temp_max_c", ctx.has("tempMaxC"), in.tempMaxQuality(), in, missing, optionalMissing, nonMeasured, avail);

            boolean hasOpening = ctx.has("openingMm");
            avail.put("opening_storage", hasOpening);
            if (!hasOpening) missing.add("opening_storage");
            else if (in.openingBasis() != null) nonMeasured.putIfAbsent("opening_storage:" + in.openingBasis(), "carried");

            // a plan with no logged event is unknowable: it may or may not have run
            boolean planned = ctx.has("plannedMm") && ctx.get("plannedMm") > 0;
            boolean logged = ctx.has("loggedActualMm");
            avail.put("irrigation_actual", logged || !planned);
            if (planned && !logged) missing.add("irrigation_actual");

            ctx.flag("missingInputs", missing);
            ctx.flag("optionalMissing", optionalMissing);
            if (!nonMeasured.isEmpty()) ctx.flag("inputQuality", nonMeasured);

            if (!missing.isEmpty()) {
                ctx.halt("incomplete inputs: " + String.join(", ", missing));
                ctx.flag("incomplete", true);
                ctx.alert(new AlertDraft("DATA_INCOMPLETE", AlertDraft.WARNING,
                        "Calculation incomplete, missing: " + String.join(", ", missing) + ".",
                        Map.of("missing", missing, "date", String.valueOf(in.calcDate()))));
            } else if (hasOpening && in.openingGapDays() != null && in.openingGapDays() > in.maxOpeningGapDays()) {
                ctx.flag("openingStale", true);
                ctx.alert(new AlertDraft("OPENING_STALE", AlertDraft.WARNING,
                        "Opening storage is " + in.openingGapDays() + " day(s) older than the gap limit "
                                + in.maxOpeningGapDays() + ".",
                        Map.of("gapDays", in.openingGapDays(), "limitDays", in.maxOpeningGapDays(),
                                "basis", String.valueOf(in.openingBasis()))));
            }
            ctx.record("input_completeness",
                    "every required input present and not 'missing'; never defaulted to 0",
                    avail, Map.of("missing", missing, "optionalMissing", optionalMissing, "nonMeasured", nonMeasured),
                    missing.isEmpty() ? "" : "run incomplete");
        });
    }

    private void check(String name, boolean present, String quality, WaterBalanceInput in, List<String> missing,
                       List<String> optionalMissing, Map<String, String> nonMeasured, Map<String, Object> avail) {
        avail.put(name, present);
        if (!present) {
            (in.requiredInputs() != null && in.requiredInputs().contains(name) ? missing : optionalMissing).add(name);
        } else if (quality != null && !"measured".equals(quality)) {
            nonMeasured.put(name, quality);
        }
    }

    // 2. planned vs actual vs effective
    private FormulaStep irrigationThreeWay(WaterBalanceInput in) {
        return step("irrigation_three_way", ctx -> {
            boolean cutoff = ctx.get("cutoff") == 1;
            Double planned = ctx.has("plannedMm") ? ctx.get("plannedMm") : null;
            boolean logged = ctx.has("loggedActualMm");
            double actual = logged ? ctx.get("loggedActualMm") : 0;
            if (!logged) ctx.flag("irrigationAssumedNone", true); // only reachable when nothing was planned
            double effective = cutoff ? 0 : actual * in.irrigationApplicationEfficiency();
            ctx.put("actualMm", actual).put("effectiveIrrigationMm", effective);

            if (cutoff && actual > 0) {
                ctx.alert(new AlertDraft("IRRIGATION_AFTER_CUTOFF", AlertDraft.WARNING,
                        "Irrigation logged at stage '" + ctx.text("stage") + "' where water is cut off; not counted.",
                        Map.of("stage", ctx.text("stage"), "ignoredMm", r(actual))));
            }
            boolean deviates = planned != null && planned > 0 && logged
                    && Math.abs(actual - planned) > planned * in.planDeviationFraction();
            if (deviates) {
                ctx.alert(new AlertDraft("IRRIGATION_DEVIATES_FROM_PLAN", AlertDraft.INFO,
                        "Actual irrigation " + r(actual) + " mm differs from plan " + r(planned) + " mm.",
                        Map.of("plannedMm", r(planned), "actualMm", r(actual),
                                "toleranceFraction", in.planDeviationFraction())));
            }
            Map<String, Object> inputs = new LinkedHashMap<>();
            inputs.put("plannedMm", planned == null ? "none" : r(planned));
            inputs.put("actualLogged", logged);
            inputs.put("actualMm", r(actual));
            inputs.put("applicationEfficiency", in.irrigationApplicationEfficiency());
            inputs.put("stageCutoff", cutoff);
            ctx.record("irrigation_three_way",
                    "effective = cutoff ? 0 : actual * efficiency ; planned is reference only",
                    inputs, Map.of("effectiveMm", r(effective), "deviatesFromPlan", deviates),
                    logged ? "" : "no plan and no events: assumed no irrigation");
        });
    }

    // 3. rain split into runoff and infiltration
    private FormulaStep effectiveRain() {
        return step("effective_rain", ctx -> {
            double runoff = ctx.get("rainfallMm") * ctx.get("runoffFactor");
            double eff = ctx.get("rainfallMm") - runoff;
            ctx.put("rainRunoffMm", runoff).put("effectiveRainMm", eff);
            ctx.record("effective_rain", "effective = rain * (1 - runoffFactor)",
                    Map.of("rainfallMm", ctx.get("rainfallMm"), "runoffFactor", ctx.get("runoffFactor")),
                    Map.of("effectiveRainMm", r(eff), "rainRunoffMm", r(runoff)), "");
        });
    }

    // 4. crop evapotranspiration
    private FormulaStep cropEt() {
        return step("crop_et", ctx -> {
            double etc = ctx.get("et0Mm") * ctx.get("kc");
            ctx.put("etcMm", etc);
            ctx.record("crop_et", "ETc = ET0 * Kc",
                    Map.of("et0Mm", ctx.get("et0Mm"), "kc", ctx.get("kc"), "stage", ctx.text("stage")),
                    Map.of("etcMm", r(etc)), "");
        });
    }

    // 5. optional input: skipped (not zero) when temp_max_c is unknown
    private FormulaStep heatCheck() {
        return step("heat_check", ctx -> {
            if (!ctx.has("tempMaxC")) {
                ctx.record("heat_check", "temp_max_c > threshold", Map.of(), Map.of("heatStress", "unknown"),
                        "skipped: temp_max_c missing");
            } else if (!ctx.has("heatThresholdC")) {
                ctx.record("heat_check", "temp_max_c > threshold", Map.of("tempMaxC", ctx.get("tempMaxC")),
                        Map.of("heatStress", "unknown"), "skipped: no heat threshold in crop profile");
            } else {
                boolean hot = ctx.get("tempMaxC") > ctx.get("heatThresholdC");
                if (hot) {
                    ctx.alert(new AlertDraft("HEAT_STRESS", AlertDraft.WARNING,
                            "Max temperature " + r(ctx.get("tempMaxC")) + " degC above crop threshold "
                                    + r(ctx.get("heatThresholdC")) + " degC.",
                            Map.of("tempMaxC", ctx.get("tempMaxC"), "thresholdC", ctx.get("heatThresholdC"))));
                }
                ctx.record("heat_check", "temp_max_c > threshold",
                        Map.of("tempMaxC", ctx.get("tempMaxC"), "thresholdC", ctx.get("heatThresholdC")),
                        Map.of("heatStress", hot), "");
            }
        });
    }

    // 6. storage before losses
    private FormulaStep budget() {
        return step("water_budget", ctx -> {
            double avail = ctx.get("openingMm") + ctx.get("effectiveRainMm") + ctx.get("effectiveIrrigationMm")
                    - ctx.get("etcMm");
            ctx.put("availableMm", avail);
            ctx.record("water_budget", "available = opening + effectiveRain + effectiveIrrigation - ETc",
                    Map.of("openingMm", ctx.get("openingMm"), "effectiveRainMm", r(ctx.get("effectiveRainMm")),
                            "effectiveIrrigationMm", r(ctx.get("effectiveIrrigationMm")), "etcMm", r(ctx.get("etcMm"))),
                    Map.of("availableMm", r(avail)), "");
        });
    }

    // 7. drainage above field capacity, capped; the rest runs off
    private FormulaStep drainage() {
        return step("drainage", ctx -> {
            double excess = Math.max(0, ctx.get("availableMm") - ctx.get("fcMm"));
            double drain = Math.min(excess, ctx.get("maxDrainMm"));
            double surplus = excess - drain;
            double totalRunoff = ctx.get("rainRunoffMm") + surplus;
            ctx.put("drainageMm", drain).put("surplusRunoffMm", surplus).put("totalRunoffMm", totalRunoff);
            if (surplus > 0) {
                ctx.alert(new AlertDraft("WATERLOGGING_RISK", AlertDraft.INFO,
                        "Soil full: " + r(surplus) + " mm could not drain and ran off.",
                        Map.of("surplusMm", r(surplus), "maxDailyDrainageMm", ctx.get("maxDrainMm"))));
            }
            ctx.record("drainage", "excess = max(0, available - FC); drain = min(excess, maxDrain); surplus = excess - drain",
                    Map.of("availableMm", r(ctx.get("availableMm")), "fcMm", ctx.get("fcMm"),
                            "maxDrainMm", ctx.get("maxDrainMm")),
                    Map.of("excessMm", r(excess), "drainageMm", r(drain), "surplusRunoffMm", r(surplus)), "");
        });
    }

    // 8. closing storage, floor at 0
    private FormulaStep closing() {
        return step("closing_storage", ctx -> {
            double c = Math.max(0, ctx.get("availableMm") - ctx.get("drainageMm") - ctx.get("surplusRunoffMm"));
            ctx.put("closingMm", c);
            ctx.record("closing_storage", "closing = max(0, available - drainage - surplus)",
                    Map.of("availableMm", r(ctx.get("availableMm"))), Map.of("closingMm", r(c)), "");
        });
    }

    // 9. RAW threshold = FC - raf * (FC - WP)
    private FormulaStep stress() {
        return step("stress_check", ctx -> {
            double fc = ctx.get("fcMm"), wp = ctx.get("wpMm");
            double threshold = fc - ctx.get("rafFraction") * (fc - wp);
            double closing = ctx.get("closingMm");
            String status = closing < wp ? CRITICAL : closing < threshold ? STRESS : OK;
            ctx.put("thresholdMm", threshold).putText("waterStatus", status);
            Map<String, Object> det = Map.of("closingMm", r(closing), "thresholdMm", r(threshold), "wiltingPointMm", wp);
            if (CRITICAL.equals(status)) {
                ctx.alert(new AlertDraft("BELOW_WILTING_POINT", AlertDraft.CRITICAL,
                        "Soil water " + r(closing) + " mm is below wilting point " + wp + " mm.", det));
            } else if (STRESS.equals(status)) {
                ctx.alert(new AlertDraft("WATER_STRESS", AlertDraft.WARNING,
                        "Soil water " + r(closing) + " mm is below stress threshold " + r(threshold) + " mm.", det));
            }
            ctx.record("stress_check", "threshold = FC - RAF * (FC - WP); closing < WP -> CRITICAL, < threshold -> STRESS",
                    Map.of("closingMm", r(closing), "fcMm", fc, "wpMm", wp, "raf", ctx.get("rafFraction")),
                    Map.of("thresholdMm", r(threshold), "status", status), "");
        });
    }

    // 10. advisory only: refill depth to field capacity when stressed and water is allowed
    private FormulaStep recommendation() {
        return step("irrigation_recommendation", ctx -> {
            boolean need = !OK.equals(ctx.text("waterStatus")) && ctx.get("cutoff") != 1;
            double mm = need ? ctx.get("fcMm") - ctx.get("closingMm") : 0;
            ctx.put("recommendedIrrigationMm", mm);
            ctx.record("irrigation_recommendation", "advisory: if stressed and not cutoff: mm = FC - closing",
                    Map.of("status", ctx.text("waterStatus"), "cutoff", ctx.get("cutoff") == 1),
                    Map.of("recommendedMm", r(mm)), "advisory only; no actuator is commanded");
        });
    }

    // 11. compare with end-of-day sensor
    private FormulaStep sensorReconcile(WaterBalanceInput in) {
        return step("sensor_reconcile", ctx -> {
            if (!ctx.has("measuredMm")) {
                ctx.record("sensor_reconcile", "|measured - closing| > limit -> SENSOR_DRIFT", Map.of(), Map.of(),
                        "no sensor value");
                return;
            }
            double diff = ctx.get("measuredMm") - ctx.get("closingMm");
            boolean drift = Math.abs(diff) > in.sensorDriftMm();
            if (drift) {
                ctx.alert(new AlertDraft("SENSOR_DRIFT", AlertDraft.WARNING,
                        "Sensor " + r(ctx.get("measuredMm")) + " mm differs from model " + r(ctx.get("closingMm")) + " mm.",
                        Map.of("measuredMm", ctx.get("measuredMm"), "modelMm", r(ctx.get("closingMm")),
                                "diffMm", r(diff), "limitMm", in.sensorDriftMm())));
            }
            ctx.record("sensor_reconcile", "|measured - closing| > " + in.sensorDriftMm() + " -> SENSOR_DRIFT",
                    Map.of("measuredMm", ctx.get("measuredMm"), "closingMm", r(ctx.get("closingMm"))),
                    Map.of("diffMm", r(diff), "drift", drift), "");
        });
    }

    private static FormulaStep step(String name, Consumer<CalculationContext> body) {
        return step(name, false, body);
    }

    private static FormulaStep step(String name, boolean whenHalted, Consumer<CalculationContext> body) {
        return new FormulaStep() {
            public String name() { return name; }
            public void apply(CalculationContext ctx) { body.accept(ctx); }
            public boolean runsWhenHalted() { return whenHalted; }
        };
    }
}
