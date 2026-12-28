package com.bumi.agropastura.engine.modules.flora;

import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.engine.trace.TraceValue;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * flora.vpd@1: daily Vapor Pressure Deficit per zone (FAO-56 eq. 11-19).
 * Uses RH_min/RH_max (eq. 17) when available; falls back to RH_mean (eq. 19)
 * with explicit flag VPD_RH_MEAN_FALLBACK and completeness.resultQuality = "estimated".
 */
public class FloraVpdModule extends TelemetryModule {

    public static final String KEY = "flora.vpd";
    public static final String SUBJECT = "zone";
    public static final String FLAG_FALLBACK = "VPD_RH_MEAN_FALLBACK";
    public static final String FLAG_HIGH_STRESS = "HIGH_TRANSPIRATION_STRESS";
    public static final String FLAG_FUNGAL_HUMIDITY = "FUNGAL_HUMIDITY_RISK";

    public record VpdInput(
            Double tMaxC,
            Double tMinC,
            Double rhMaxPct,
            Double rhMinPct,
            Double rhMeanPct,
            Double highStressKpa,
            Double fungalLowKpa,
            Double fungalRhMinPct) {}

    public record VpdOutput(
            BigDecimal esKpa,
            BigDecimal eaKpa,
            BigDecimal vpdKpa,
            String resultQuality,
            List<String> flags,
            List<String> missing,
            boolean incomplete) {}

    private final VpdInput in;
    private VpdOutput out;

    public FloraVpdModule(VpdInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    /** Saturation vapor pressure (kPa) at temperature T (°C), FAO-56 eq. 11. */
    public static double es(double tempC) {
        return 0.6108 * Math.exp((17.27 * tempC) / (tempC + 237.3));
    }

    public static VpdOutput compute(VpdInput in) {
        List<String> missing = new ArrayList<>();
        if (in.tMaxC() == null) missing.add("temp_max_c");
        if (in.tMinC() == null) missing.add("temp_min_c");
        boolean hasMinMaxRh = in.rhMaxPct() != null && in.rhMinPct() != null;
        if (!hasMinMaxRh && in.rhMeanPct() == null) missing.add("rh_pct");
        if (!missing.isEmpty()) {
            return new VpdOutput(null, null, null, null, List.of(), List.copyOf(missing), true);
        }

        double esMax = es(in.tMaxC());
        double esMin = es(in.tMinC());
        double esMean = (esMax + esMin) / 2.0;

        List<String> flags = new ArrayList<>();
        double ea;
        String quality;
        if (hasMinMaxRh) {
            ea = (esMin * (in.rhMaxPct() / 100.0) + esMax * (in.rhMinPct() / 100.0)) / 2.0;
            quality = "measured";
        } else {
            ea = esMean * (in.rhMeanPct() / 100.0);
            quality = "estimated";
            flags.add(FLAG_FALLBACK);
        }
        double vpd = Math.max(0.0, esMean - ea);

        if (in.highStressKpa() != null && vpd > in.highStressKpa()) {
            flags.add(FLAG_HIGH_STRESS);
        }
        boolean lowVpd = in.fungalLowKpa() != null && vpd < in.fungalLowKpa();
        boolean highRh = in.fungalRhMinPct() != null && in.rhMeanPct() != null && in.rhMeanPct() >= in.fungalRhMinPct();
        if (lowVpd || highRh) {
            flags.add(FLAG_FUNGAL_HUMIDITY);
        }

        return new VpdOutput(
                BigDecimal.valueOf(esMean).setScale(4, RoundingMode.HALF_UP),
                BigDecimal.valueOf(ea).setScale(4, RoundingMode.HALF_UP),
                BigDecimal.valueOf(vpd).setScale(4, RoundingMode.HALF_UP),
                quality,
                List.copyOf(flags),
                List.of(),
                false);
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(
                step("saturation_vp", c -> {
                    out = compute(in);
                    if (out.incomplete()) {
                        c.skipV2("saturation_vp", "missing required inputs: " + String.join(", ", out.missing()));
                        return;
                    }
                    c.step("saturation_vp", "es = (es(T_max) + es(T_min)) / 2",
                            Map.of("T_max", TraceValue.of(in.tMaxC(), "°C"),
                                    "T_min", TraceValue.of(in.tMinC(), "°C")),
                            List.of(), out.esKpa().doubleValue(), "kPa");
                }),
                step("actual_vp", c -> {
                    if (out.incomplete()) {
                        c.skipV2("actual_vp", "missing required inputs");
                        return;
                    }
                    boolean fallback = out.flags().contains(FLAG_FALLBACK);
                    Map<String, TraceValue> inputs = new LinkedHashMap<>();
                    if (!fallback) {
                        inputs.put("RH_max", TraceValue.of(in.rhMaxPct(), "%"));
                        inputs.put("RH_min", TraceValue.of(in.rhMinPct(), "%"));
                    } else {
                        inputs.put("RH_mean", TraceValue.of(in.rhMeanPct(), "%"));
                    }
                    c.step("actual_vp",
                            fallback ? "ea = es * RH_mean / 100 (eq. 19 fallback)" : "ea = (es(T_min)*RH_max + es(T_max)*RH_min) / 200 (eq. 17)",
                            inputs,
                            fallback ? List.of(FLAG_FALLBACK) : List.of(),
                            out.eaKpa().doubleValue(), "kPa",
                            fallback ? "estimated fallback from RH_mean" : "measured RH_min/RH_max");
                }),
                step("vpd", c -> {
                    if (out.incomplete()) {
                        c.skipV2("vpd", "missing required inputs");
                        return;
                    }
                    c.step("vpd", "VPD = max(0, es - ea)",
                            Map.of("es", TraceValue.of(out.esKpa().doubleValue(), "kPa"),
                                    "ea", TraceValue.of(out.eaKpa().doubleValue(), "kPa")),
                            out.flags(), out.vpdKpa().doubleValue(), "kPa");
                }));
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        VpdOutput res = out != null ? out : compute(in);
        Map<String, Object> outputs = new LinkedHashMap<>();
        outputs.put("esKpa", res.esKpa());
        outputs.put("eaKpa", res.eaKpa());
        outputs.put("vpdKpa", res.vpdKpa());

        Map<String, Object> flags = new LinkedHashMap<>();
        flags.put("alertCodes", res.flags());

        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", !res.incomplete());
        completeness.put("missing", res.missing());
        if (!res.incomplete()) completeness.put("resultQuality", res.resultQuality());

        return new TelemetryResult(
                res.incomplete() ? TelemetryResult.INCOMPLETE : TelemetryResult.ACCEPTED,
                outputs, flags, completeness, Set.of());
    }
}
