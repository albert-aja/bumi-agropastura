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
 * flora.disease@1: rolling-window microclimate risk index from hourly leaf wetness and temperature.
 * STRICTLY ADVISORY & NON-DIAGNOSTIC: reports weather-suitability risk index only, never diagnoses plant disease.
 */
public class FloraDiseaseModule extends TelemetryModule {

    public static final String KEY = "flora.disease";
    public static final String SUBJECT = "zone";
    public static final String FLAG_SPRAY = "SPRAY_ADVISORY";
    public static final String FLAG_HIGH_RISK = "HIGH_BLIGHT_RISK";

    public record WetHourSample(Double tempC, boolean wet) {}

    public record DiseaseProfile(
            String code,
            double tMinC,
            double tOptC,
            double tMaxC,
            int windowHours,
            double sprayAdvisoryIndex,
            double highRiskIndex) {}

    public record DiseaseInput(
            DiseaseProfile profile,
            List<WetHourSample> samples,
            double minHourlyCompleteness) {}

    public record DiseaseOutput(
            boolean skipped,
            BigDecimal riskIndex,
            int wetHours,
            int validHours,
            List<String> flags,
            List<String> missing,
            boolean incomplete) {}

    private final DiseaseInput in;
    private DiseaseOutput out;

    public FloraDiseaseModule(DiseaseInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    /** Triangular temperature response in [0, 1]. */
    public static double response(double tempC, double tMin, double tOpt, double tMax) {
        if (tempC <= tMin || tempC >= tMax) return 0.0;
        if (tempC <= tOpt) {
            return tOpt == tMin ? 0.0 : (tempC - tMin) / (tOpt - tMin);
        }
        return tMax == tOpt ? 0.0 : (tMax - tempC) / (tMax - tOpt);
    }

    public static DiseaseOutput compute(DiseaseInput in) {
        if (in.profile() == null) {
            return new DiseaseOutput(true, null, 0, 0, List.of(), List.of(), false);
        }
        DiseaseProfile p = in.profile();
        int valid = 0;
        int wetHours = 0;
        double risk = 0.0;
        if (in.samples() != null) {
            for (WetHourSample s : in.samples()) {
                if (s.tempC() == null) continue;
                valid++;
                if (s.wet()) {
                    wetHours++;
                    risk += response(s.tempC(), p.tMinC(), p.tOptC(), p.tMaxC());
                }
            }
        }
        double completeness = p.windowHours() <= 0 ? 0.0 : (double) valid / p.windowHours();
        if (completeness < in.minHourlyCompleteness()) {
            return new DiseaseOutput(false, null, wetHours, valid, List.of(),
                    List.of("hourly_leaf_wetness_and_temp"), true);
        }
        List<String> flags = new ArrayList<>();
        if (risk >= p.highRiskIndex()) {
            flags.add(FLAG_HIGH_RISK);
            flags.add(FLAG_SPRAY);
        } else if (risk >= p.sprayAdvisoryIndex()) {
            flags.add(FLAG_SPRAY);
        }
        return new DiseaseOutput(false,
                BigDecimal.valueOf(risk).setScale(3, RoundingMode.HALF_UP),
                wetHours, valid, List.copyOf(flags), List.of(), false);
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(step("microclimate_risk_index", c -> {
            out = compute(in);
            if (out.skipped()) {
                c.skipV2("microclimate_risk_index", "no disease microclimate profile configured for crop");
                return;
            }
            if (out.incomplete()) {
                c.skipV2("microclimate_risk_index", "insufficient hourly telemetry completeness");
                return;
            }
            c.step("microclimate_risk_index", "I_risk = sum(w(T_h)) over wet hours in rolling window",
                    Map.of("wet_hours", TraceValue.of(out.wetHours(), "h"),
                            "valid_hours", TraceValue.of(out.validHours(), "h"),
                            "window_hours", TraceValue.of(in.profile().windowHours(), "h")),
                    out.flags(), out.riskIndex().doubleValue(), "-",
                    "advisory microclimate risk index only (non-diagnostic)");
        }));
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        DiseaseOutput res = out != null ? out : compute(in);
        Map<String, Object> outputs = new LinkedHashMap<>();
        outputs.put("skipped", res.skipped());
        outputs.put("profileCode", in.profile() == null ? null : in.profile().code());
        outputs.put("riskIndex", res.riskIndex());
        outputs.put("wetHours", res.wetHours());
        outputs.put("validHours", res.validHours());
        outputs.put("nonDiagnostic", true);

        Map<String, Object> flags = new LinkedHashMap<>();
        flags.put("alertCodes", res.flags());

        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", !res.incomplete());
        completeness.put("missing", res.missing());

        return new TelemetryResult(
                res.incomplete() ? TelemetryResult.INCOMPLETE : TelemetryResult.ACCEPTED,
                outputs, flags, completeness, Set.of());
    }
}
