package com.bumi.agropastura.engine.modules.aqua;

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
 * aqua.water_quality@1: Emerson (1975) unionized ammonia ionization on nitrogen basis
 * (mg/L TAN -> mg/L NH3-N), dissolved oxygen, temperature, pH, salinity band checks,
 * and optional standing biomass density check.
 * Pure engine: zero DB, clock, network, or randomness. Advisory only.
 */
public class AquaWaterQualityModule extends TelemetryModule {

    public static final String KEY = "aqua.water_quality";
    public static final String SUBJECT = "water_unit";
    public static final String UNIT_TAN = "mg/L TAN";
    public static final String UNIT_NH3_N = "mg/L NH3-N";

    public static final String FLAG_TOXIC_AMMONIA = "TOXIC_AMMONIA_ALERT";
    public static final String FLAG_AERATOR_REQUIRED = "AERATOR_REQUIRED";
    public static final String FLAG_OVERCROWDING = "OVERCROWDING_WARN";
    public static final String FLAG_TEMP_LIMIT = "TEMP_OUT_OF_BAND";
    public static final String FLAG_PH_LIMIT = "PH_OUT_OF_BAND";
    public static final String FLAG_SALINITY_LIMIT = "SALINITY_OUT_OF_BAND";

    public record EmersonResult(BigDecimal pKa, BigDecimal fraction, BigDecimal nh3NMgL) {}

    public record WaterLimits(
            BigDecimal tempMinC, BigDecimal tempMaxC,
            BigDecimal doMinMgL,
            BigDecimal phMin, BigDecimal phMax,
            BigDecimal salinityMinPsu, BigDecimal salinityMaxPsu,
            BigDecimal nh3MaxNMgL,
            String stockingUnit,
            BigDecimal maxStockingDensity) {}

    public record WqInput(
            BigDecimal tempC,
            BigDecimal doMgL,
            BigDecimal ph,
            BigDecimal salinityPsu,
            BigDecimal directNh3NMgL,
            BigDecimal tanMgL,
            BigDecimal tanTempC,
            BigDecimal tanPh,
            BigDecimal standingBiomassOrCount,
            BigDecimal unitSize,
            double overcrowdingWarnRatio,
            WaterLimits limits,
            boolean hasLiveCohorts) {}

    public record WqOutput(
            BigDecimal emersonPKa,
            BigDecimal emersonFraction,
            BigDecimal computedNh3NMgL,
            BigDecimal effectiveNh3NMgL,
            String nh3Source,
            BigDecimal standingDensity,
            List<String> flags,
            List<String> missing,
            boolean incomplete) {}

    private final WqInput in;
    private WqOutput out;

    public AquaWaterQualityModule(WqInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    /**
     * Emerson (1975) unionized ammonia fraction on N-basis:
     * pKa = 0.09018 + 2729.92 / (T_C + 273.15)
     * f   = 1 / (10^(pKa - pH) + 1)
     * NH3-N = TAN * f   (both in mg/L nitrogen basis)
     */
    public static EmersonResult emerson(BigDecimal tanMgL, BigDecimal tempC, BigDecimal ph) {
        if (tanMgL == null || tempC == null || ph == null) return null;
        double tK = tempC.doubleValue() + 273.15;
        if (tK <= 0.0 || !Double.isFinite(tK)) return null;
        double pKa = 0.09018 + (2729.92 / tK);
        double exponent = pKa - ph.doubleValue();
        double f = 1.0 / (Math.pow(10.0, exponent) + 1.0);
        if (!Double.isFinite(f)) return null;
        double nh3N = tanMgL.doubleValue() * f;
        if (!Double.isFinite(nh3N)) return null;
        return new EmersonResult(
                BigDecimal.valueOf(pKa).setScale(4, RoundingMode.HALF_UP),
                BigDecimal.valueOf(f).setScale(6, RoundingMode.HALF_UP),
                BigDecimal.valueOf(nh3N).setScale(4, RoundingMode.HALF_UP));
    }

    public static WqOutput evaluate(WqInput in) {
        List<String> missing = new ArrayList<>();
        List<String> flags = new ArrayList<>();
        boolean incomplete = false;

        BigDecimal emersonPKa = null;
        BigDecimal emersonFraction = null;
        BigDecimal computedNh3N = null;
        BigDecimal effectiveNh3N = null;
        String nh3Source = null;

        if (in.tanMgL() != null) {
            if (in.tanTempC() != null && in.tanPh() != null) {
                EmersonResult em = emerson(in.tanMgL(), in.tanTempC(), in.tanPh());
                if (em != null) {
                    emersonPKa = em.pKa();
                    emersonFraction = em.fraction();
                    computedNh3N = em.nh3NMgL();
                } else {
                    missing.add("emerson_invalid_temperature");
                    incomplete = true;
                }
            } else {
                if (in.tanTempC() == null) missing.add("temp_c_for_emerson");
                if (in.tanPh() == null) missing.add("ph_for_emerson");
                incomplete = true;
            }
        }

        if (in.directNh3NMgL() != null) {
            effectiveNh3N = in.directNh3NMgL();
            nh3Source = "direct_nh3_n";
        } else if (computedNh3N != null) {
            effectiveNh3N = computedNh3N;
            nh3Source = "emerson_tan";
        }

        BigDecimal density = null;
        if (in.standingBiomassOrCount() != null && in.unitSize() != null && in.unitSize().signum() > 0) {
            density = in.standingBiomassOrCount().divide(in.unitSize(), 3, RoundingMode.HALF_UP);
        }

        if (in.hasLiveCohorts() && in.limits() != null) {
            WaterLimits lim = in.limits();
            if (effectiveNh3N != null && lim.nh3MaxNMgL() != null
                    && effectiveNh3N.compareTo(lim.nh3MaxNMgL()) > 0) {
                flags.add(FLAG_TOXIC_AMMONIA);
            }
            if (in.doMgL() != null && lim.doMinMgL() != null
                    && in.doMgL().compareTo(lim.doMinMgL()) < 0) {
                flags.add(FLAG_AERATOR_REQUIRED);
            }
            if (in.tempC() != null && ((lim.tempMinC() != null && in.tempC().compareTo(lim.tempMinC()) < 0)
                    || (lim.tempMaxC() != null && in.tempC().compareTo(lim.tempMaxC()) > 0))) {
                flags.add(FLAG_TEMP_LIMIT);
            }
            if (in.ph() != null && ((lim.phMin() != null && in.ph().compareTo(lim.phMin()) < 0)
                    || (lim.phMax() != null && in.ph().compareTo(lim.phMax()) > 0))) {
                flags.add(FLAG_PH_LIMIT);
            }
            if (in.salinityPsu() != null && ((lim.salinityMinPsu() != null && in.salinityPsu().compareTo(lim.salinityMinPsu()) < 0)
                    || (lim.salinityMaxPsu() != null && in.salinityPsu().compareTo(lim.salinityMaxPsu()) > 0))) {
                flags.add(FLAG_SALINITY_LIMIT);
            }
            if (density != null && lim.maxStockingDensity() != null) {
                BigDecimal warnLimit = lim.maxStockingDensity()
                        .multiply(BigDecimal.valueOf(in.overcrowdingWarnRatio()));
                if (density.compareTo(warnLimit) > 0) {
                    flags.add(FLAG_OVERCROWDING);
                }
            }
        }

        return new WqOutput(emersonPKa, emersonFraction, computedNh3N, effectiveNh3N, nh3Source,
                density, List.copyOf(flags), List.copyOf(missing), incomplete);
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(
                step("emerson_nh3_n", this::traceEmerson),
                step("band_checks", this::traceBands),
                step("stocking_density", this::traceDensity));
    }

    private void traceEmerson(CalculationContext c) {
        this.out = evaluate(in);
        if (in.tanMgL() != null && out.computedNh3NMgL() != null) {
            Map<String, TraceValue> inputs = new LinkedHashMap<>();
            inputs.put("TAN", new TraceValue(in.tanMgL().doubleValue(), UNIT_TAN, "water_quality_reading", "measured"));
            inputs.put("temp_c", new TraceValue(in.tanTempC().doubleValue(), "°C", "water_quality_reading", "measured"));
            inputs.put("ph", new TraceValue(in.tanPh().doubleValue(), "pH", "water_quality_reading", "measured"));
            inputs.put("pKa", new TraceValue(out.emersonPKa().doubleValue(), "-", "emerson_1975", "calculated"));
            inputs.put("fraction", new TraceValue(out.emersonFraction().doubleValue(), "-", "emerson_1975", "calculated"));
            c.step("emerson_nh3_n",
                    "pKa = 0.09018 + 2729.92/(T+273.15); f = 1/(10^(pKa-pH)+1); NH3-N = TAN * f",
                    inputs,
                    out.flags().contains(FLAG_TOXIC_AMMONIA) ? List.of(FLAG_TOXIC_AMMONIA) : List.of(),
                    out.computedNh3NMgL().doubleValue(),
                    UNIT_NH3_N,
                    "nitrogen basis (mg/L NH3-N)");
        } else if (in.directNh3NMgL() != null) {
            Map<String, TraceValue> inputs = new LinkedHashMap<>();
            inputs.put("nh3_n", new TraceValue(in.directNh3NMgL().doubleValue(), UNIT_NH3_N, "water_quality_reading", "measured"));
            if (in.limits() != null && in.limits().nh3MaxNMgL() != null) {
                inputs.put("nh3_max_n", new TraceValue(in.limits().nh3MaxNMgL().doubleValue(), UNIT_NH3_N, "aqua_profile_version", "configured"));
            }
            c.step("emerson_nh3_n", "direct_nh3_n (lab/manual mg/L NH3-N)",
                    inputs,
                    out.flags().contains(FLAG_TOXIC_AMMONIA) ? List.of(FLAG_TOXIC_AMMONIA) : List.of(),
                    in.directNh3NMgL().doubleValue(),
                    UNIT_NH3_N,
                    "direct nitrogen-basis value");
        } else if (in.tanMgL() != null) {
            c.skipV2("emerson_nh3_n", "missing simultaneous temp_c or ph for Emerson NH3-N calculation");
        } else {
            c.skipV2("emerson_nh3_n", "no TAN or direct NH3-N reading within freshness window");
        }
    }

    private void traceBands(CalculationContext c) {
        if (!in.hasLiveCohorts() || in.limits() == null) {
            c.skipV2("band_checks", "no live cohorts with limits");
            return;
        }
        Map<String, TraceValue> inputs = new LinkedHashMap<>();
        if (in.tempC() != null) inputs.put("temp_c", new TraceValue(in.tempC().doubleValue(), "°C", "water_quality_reading", "measured"));
        if (in.doMgL() != null) inputs.put("do_mg_l", new TraceValue(in.doMgL().doubleValue(), "mg/L", "water_quality_reading", "measured"));
        if (in.ph() != null) inputs.put("ph", new TraceValue(in.ph().doubleValue(), "pH", "water_quality_reading", "measured"));
        if (in.salinityPsu() != null) inputs.put("salinity_psu", new TraceValue(in.salinityPsu().doubleValue(), "psu", "water_quality_reading", "measured"));
        if (out.effectiveNh3NMgL() != null) inputs.put("nh3_n", new TraceValue(out.effectiveNh3NMgL().doubleValue(), UNIT_NH3_N, out.nh3Source(), "calculated"));
        if (in.limits().nh3MaxNMgL() != null) inputs.put("nh3_max_n", new TraceValue(in.limits().nh3MaxNMgL().doubleValue(), UNIT_NH3_N, "aqua_profile_version", "configured"));
        List<String> breached = out.flags().stream().filter(f -> !FLAG_OVERCROWDING.equals(f)).toList();
        c.step("band_checks", "strictest polyculture band (value == limit is OK)",
                inputs, breached, (double) breached.size(), "count",
                breached.isEmpty() ? "all measured metrics within limits" : "advisory limits breached");
    }

    private void traceDensity(CalculationContext c) {
        if (out.standingDensity() == null || in.limits() == null || in.limits().maxStockingDensity() == null) {
            c.skipV2("stocking_density", "missing geometry, standing weight/count, or max_stocking_density");
            return;
        }
        Map<String, TraceValue> inputs = Map.of(
                "standing", new TraceValue(in.standingBiomassOrCount().doubleValue(), "-", "aqua_cohort", "measured"),
                "unit_size", new TraceValue(in.unitSize().doubleValue(), "-", "water_unit", "configured"),
                "max_density", new TraceValue(in.limits().maxStockingDensity().doubleValue(), in.limits().stockingUnit(), "aqua_profile_version", "configured"));
        c.step("stocking_density", "density = standing / unit_size", inputs,
                out.flags().contains(FLAG_OVERCROWDING) ? List.of(FLAG_OVERCROWDING) : List.of(),
                out.standingDensity().doubleValue(),
                in.limits().stockingUnit(),
                "advisory overcrowding check");
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        if (out == null) out = evaluate(in);
        Map<String, Object> outputs = new LinkedHashMap<>();
        outputs.put("tanUnit", UNIT_TAN);
        outputs.put("nh3Unit", UNIT_NH3_N);
        outputs.put("emersonPKa", out.emersonPKa());
        outputs.put("emersonFraction", out.emersonFraction());
        outputs.put("computedNh3NMgL", out.computedNh3NMgL());
        outputs.put("nh3NMgL", out.effectiveNh3NMgL());
        outputs.put("nh3Source", out.nh3Source());
        outputs.put("standingDensity", out.standingDensity());
        outputs.put("breachedFlags", out.flags());

        Map<String, Object> flags = new LinkedHashMap<>();
        flags.put("alertCodes", out.flags());
        flags.put("nh3Basis", "NH3-N");

        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", !out.incomplete());
        completeness.put("missing", out.missing());

        return new TelemetryResult(
                out.incomplete() ? TelemetryResult.INCOMPLETE : TelemetryResult.ACCEPTED,
                outputs,
                flags,
                completeness,
                Set.of());
    }
}
