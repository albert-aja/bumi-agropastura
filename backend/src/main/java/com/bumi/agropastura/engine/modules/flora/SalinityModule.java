package com.bumi.agropastura.engine.modules.flora;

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
import java.util.OptionalDouble;
import java.util.Set;

/**
 * {@code flora.salinity@1}, subject = zone, daily. {@code LR = EC_w / (5 * EC_e_threshold - EC_w)}, and
 * {@code SALINITY_LEACHING_REQUIRED} when the soil test's EC_e is above the crop's threshold.
 *
 * <p>Required: the crop threshold and at least one of EC_w and EC_e. A missing EC_w skips LR; a missing EC_e skips the
 * soil check, which then decides nothing. water_balance@2 step 11 uses the same {@link #leachingRequirement}.
 */
public class SalinityModule extends TelemetryModule {

    public static final String KEY = "flora.salinity";
    public static final String LEACHING_REQUIRED = "SALINITY_LEACHING_REQUIRED";

    /** {@code waterLine}: code of the line whose water EC is used; {@code soilQuality}: quality of the soil test. */
    public record SalinityInput(Double waterEcDsM, String waterLine, Double soilEcDsM, String soilQuality,
                                Double ecThresholdDsM) {
        public SalinityInput {
            if (ecThresholdDsM != null && !(ecThresholdDsM > 0))
                throw new IllegalStateException("crop EC_e threshold must be above 0");
        }
    }

    private final SalinityInput in;

    public SalinityModule(SalinityInput in) {
        this.in = in;
    }

    /** LR, or empty when no amount of this water can leach the root zone (LR >= 1, or a denominator <= 0). */
    public static OptionalDouble leachingRequirement(double waterEc, double ecThreshold) {
        double denominator = 5 * ecThreshold - waterEc;
        return denominator <= 0 || waterEc >= denominator ? OptionalDouble.empty()
                : OptionalDouble.of(waterEc / denominator);
    }

    @Override
    public String name() {
        return KEY;
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(step("input_completeness", this::completeness), step("leaching_requirement", this::leaching),
                step("soil_salinity", this::soil));
    }

    private void completeness(CalculationContext c) {
        List<String> missing = new ArrayList<>(), optional = new ArrayList<>();
        if (in.ecThresholdDsM() == null) missing.add("ec_e_threshold");
        if (in.waterEcDsM() == null && in.soilEcDsM() == null) missing.add("water_ec or soil_ec_e");
        else if (in.waterEcDsM() == null) optional.add("water_ec");
        else if (in.soilEcDsM() == null) optional.add("soil_ec_e");
        c.flag("optionalMissing", optional);
        c.step("input_completeness", "required: EC_e_threshold and one of EC_w, EC_e", Map.of(), List.of(),
                missing.size(), "missing", missing.isEmpty() ? null : "missing: " + String.join(", ", missing));
        if (!missing.isEmpty()) {
            c.flag("missingInputs", missing);
            c.halt("missing " + String.join(", ", missing));
        }
    }

    private void leaching(CalculationContext c) {
        if (in.waterEcDsM() == null) {
            c.skipV2("leaching_requirement", "no irrigation water EC");
            return;
        }
        OptionalDouble lr = leachingRequirement(in.waterEcDsM(), in.ecThresholdDsM());
        if (lr.isEmpty()) {
            c.flag("leachingNotPossible", true);
            c.skipV2("leaching_requirement", "irrigation water is too saline for this crop (LR >= 1)");
            return;
        }
        c.put("lr", lr.getAsDouble());
        Map<String, TraceValue> t = new LinkedHashMap<>();
        t.put("EC_w", new TraceValue(in.waterEcDsM(), "dS/m", "irrigation_line_attribute_versions", null));
        t.put("EC_e_threshold", new TraceValue(in.ecThresholdDsM(), "dS/m", "crop_water_param_versions", null));
        c.step("leaching_requirement", "LR = EC_w / (5 * EC_e_threshold - EC_w)", t, List.of(), r(lr.getAsDouble()), "-");
    }

    private void soil(CalculationContext c) {
        if (in.soilEcDsM() == null) {
            c.skipV2("soil_salinity", "no soil test with EC_e that is recent enough");
            return;
        }
        double excess = in.soilEcDsM() - in.ecThresholdDsM();
        c.put("excess", excess);
        boolean salty = excess > 0;
        Map<String, TraceValue> t = new LinkedHashMap<>();
        t.put("EC_e", new TraceValue(in.soilEcDsM(), "dS/m", "soil_tests", in.soilQuality()));
        t.put("EC_e_threshold", new TraceValue(in.ecThresholdDsM(), "dS/m", "crop_water_param_versions", null));
        c.step("soil_salinity", "excess = EC_e - EC_e_threshold ; leaching required when > 0", t,
                salty ? List.of(LEACHING_REQUIRED) : List.of(), r(excess), "dS/m");
        if (!salty) return;
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("soilEcDsM", in.soilEcDsM());
        d.put("ecThresholdDsM", in.ecThresholdDsM());
        if (c.has("lr")) d.put("leachingRequirement", r(c.get("lr")));
        c.alert(new AlertDraft(LEACHING_REQUIRED, AlertDraft.WARNING, "Soil salinity " + in.soilEcDsM()
                + " dS/m is above the crop threshold of " + in.ecThresholdDsM() + " dS/m: leaching is required.", d));
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        boolean ok = !c.isHalted();
        Map<String, Object> out = new LinkedHashMap<>();
        if (c.has("lr")) out.put("leachingRequirement", r(c.get("lr")));
        if (c.has("excess")) out.put("soilEcExcessDsM", r(c.get("excess")));
        if (in.waterLine() != null) out.put("waterLine", in.waterLine());
        Map<String, Object> flags = new LinkedHashMap<>(c.flags());
        flags.put("alertCodes", c.alerts().stream().map(AlertDraft::code).distinct().toList());
        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", ok);
        completeness.put("missing", c.flags().getOrDefault("missingInputs", List.of()));
        completeness.put("optionalMissing", c.flags().getOrDefault("optionalMissing", List.of()));
        // a result from water EC alone has none: the quality of a water test is not stored
        if (ok && in.soilEcDsM() != null) completeness.put("resultQuality", in.soilQuality());
        return new TelemetryResult(ok ? TelemetryResult.ACCEPTED : TelemetryResult.INCOMPLETE, out, flags, completeness,
                c.has("excess") ? Set.of(LEACHING_REQUIRED) : Set.of());
    }
}
