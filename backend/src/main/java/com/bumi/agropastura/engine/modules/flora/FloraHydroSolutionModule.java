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
 * flora.hydro_solution@1: advisory hydroponic nutrient solution balance per hort_cycle.
 * Pure engine: zero DB, clock, or network. Never commands dosing pumps, chillers, or valves.
 */
public class FloraHydroSolutionModule extends TelemetryModule {

    public static final String KEY = "flora.hydro_solution";
    public static final String SUBJECT = "hort_cycle";

    public static final String FLAG_EC_LOW = "HYDRO_EC_LOW";
    public static final String FLAG_EC_HIGH = "HYDRO_EC_HIGH";
    public static final String FLAG_SOURCE_EC_HIGH = "HYDRO_SOURCE_WATER_EC_TOO_HIGH";
    public static final String FLAG_PH_OUT = "HYDRO_PH_OUT_OF_BAND";
    public static final String FLAG_TEMP_WARM = "HYDRO_SOLUTION_WARM";
    public static final String FLAG_DO_LOW = "HYDRO_DO_LOW";
    public static final String FLAG_FLUSH_DUE = "HYDRO_RESERVOIR_FLUSH_DUE";

    public record HydroInput(
            Double ecRawMsCm,
            boolean ecAlreadyCompensated,
            double tempCompAlphaPerC,
            Double waterTempC,
            Double ph,
            Double doMgL,
            Double volumeL,
            Double sourceWaterEcMsCm,
            Double targetEcMin,
            Double targetEcMax,
            Double targetPhMin,
            Double targetPhMax,
            Double tempMaxC,
            Double doMinMgL,
            Double abMlPerLPerMsCm,
            Integer daysSinceFlush,
            Integer flushIntervalDays) {}

    public record HydroOutput(
            BigDecimal ec25MsCm,
            BigDecimal targetEcMid,
            BigDecimal stockAMl,
            BigDecimal stockBMl,
            BigDecimal drainReplaceL,
            String phDirection,
            List<String> flags,
            List<String> missing,
            boolean incomplete) {}

    private final HydroInput in;
    private HydroOutput out;

    public FloraHydroSolutionModule(HydroInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    public static HydroOutput compute(HydroInput in) {
        List<String> missing = new ArrayList<>();
        List<String> flags = new ArrayList<>();

        // Temperature-compensated EC@25°C
        BigDecimal ec25 = null;
        if (in.ecRawMsCm() != null) {
            double ecVal;
            if (in.ecAlreadyCompensated() || in.waterTempC() == null) {
                ecVal = in.ecRawMsCm();
            } else {
                double denom = 1.0 + in.tempCompAlphaPerC() * (in.waterTempC() - 25.0);
                ecVal = denom > 0.0 ? in.ecRawMsCm() / denom : in.ecRawMsCm();
            }
            if (Double.isFinite(ecVal)) {
                ec25 = BigDecimal.valueOf(ecVal).setScale(3, RoundingMode.HALF_UP);
            }
        }

        BigDecimal targetMid = null;
        if (in.targetEcMin() != null && in.targetEcMax() != null) {
            targetMid = BigDecimal.valueOf((in.targetEcMin() + in.targetEcMax()) / 2.0)
                    .setScale(3, RoundingMode.HALF_UP);
        }

        BigDecimal stockA = null, stockB = null, drainReplaceL = null;
        if (ec25 != null && targetMid != null) {
            double ec = ec25.doubleValue();
            double mid = targetMid.doubleValue();
            if (in.targetEcMin() != null && ec < in.targetEcMin()) {
                flags.add(FLAG_EC_LOW);
                if (in.volumeL() != null && in.volumeL() > 0
                        && in.abMlPerLPerMsCm() != null && in.abMlPerLPerMsCm() > 0) {
                    double ml = (mid - ec) * in.volumeL() * in.abMlPerLPerMsCm();
                    stockA = BigDecimal.valueOf(ml).setScale(1, RoundingMode.HALF_UP);
                    stockB = stockA;
                }
            } else if (in.targetEcMax() != null && ec > in.targetEcMax()) {
                flags.add(FLAG_EC_HIGH);
                if (in.sourceWaterEcMsCm() != null) {
                    if (in.sourceWaterEcMsCm() >= mid) {
                        flags.add(FLAG_SOURCE_EC_HIGH);
                    } else if (in.volumeL() != null && in.volumeL() > 0 && ec > in.sourceWaterEcMsCm()) {
                        // Drain-and-replace at constant reservoir volume V_L:
                        // V_replace = V_L * (EC - EC_target) / (EC - EC_source)
                        double vRep = in.volumeL() * (ec - mid) / (ec - in.sourceWaterEcMsCm());
                        if (Double.isFinite(vRep) && vRep > 0.0) {
                            drainReplaceL = BigDecimal.valueOf(vRep).setScale(2, RoundingMode.HALF_UP);
                        }
                    }
                }
            }
        }

        String phDir = null;
        if (in.ph() != null) {
            if (in.targetPhMin() != null && in.ph() < in.targetPhMin()) {
                flags.add(FLAG_PH_OUT);
                phDir = "ph_up";
            } else if (in.targetPhMax() != null && in.ph() > in.targetPhMax()) {
                flags.add(FLAG_PH_OUT);
                phDir = "ph_down";
            }
        }

        if (in.waterTempC() != null && in.tempMaxC() != null && in.waterTempC() > in.tempMaxC()) {
            flags.add(FLAG_TEMP_WARM);
        }
        if (in.doMgL() != null && in.doMinMgL() != null && in.doMgL() < in.doMinMgL()) {
            flags.add(FLAG_DO_LOW);
        }
        if (in.daysSinceFlush() != null && in.flushIntervalDays() != null
                && in.daysSinceFlush() >= in.flushIntervalDays()) {
            flags.add(FLAG_FLUSH_DUE);
        }

        boolean incomplete = ec25 == null && in.ph() == null && in.doMgL() == null && in.waterTempC() == null;
        if (incomplete) missing.add("nutrient_reading");

        return new HydroOutput(ec25, targetMid, stockA, stockB, drainReplaceL, phDir,
                List.copyOf(flags), List.copyOf(missing), incomplete);
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(
                step("ec_25c", c -> {
                    out = compute(in);
                    if (out.ec25MsCm() == null) {
                        c.skipV2("ec_25c", "no EC reading recorded");
                        return;
                    }
                    c.step("ec_25c",
                            in.ecAlreadyCompensated() ? "EC_25 = EC_raw (meter compensated)" : "EC_25 = EC_raw / (1 + alpha*(T_w - 25))",
                            Map.of("EC_raw", TraceValue.of(in.ecRawMsCm(), "mS/cm")),
                            List.of(), out.ec25MsCm().doubleValue(), "mS/cm");
                }),
                step("dosing_advice", c -> {
                    if (out.stockAMl() != null) {
                        c.step("dosing_advice", "Stock A = Stock B = (EC_target - EC) * V_L * k_AB",
                                Map.of("V_L", TraceValue.of(in.volumeL(), "L"),
                                        "EC_target", TraceValue.of(out.targetEcMid().doubleValue(), "mS/cm"),
                                        "k_AB", TraceValue.of(in.abMlPerLPerMsCm(), "mL/L/mS·cm")),
                                List.of(FLAG_EC_LOW), out.stockAMl().doubleValue(), "mL",
                                "advisory only: add Stock A and Stock B separately into circulating water; never mix concentrates neat");
                    } else if (out.drainReplaceL() != null) {
                        c.step("dosing_advice", "drain-and-replace at constant V_L: V_replace = V_L * (EC - EC_target) / (EC - EC_source)",
                                Map.of("V_L", TraceValue.of(in.volumeL(), "L"),
                                        "EC_source", TraceValue.of(in.sourceWaterEcMsCm(), "mS/cm"),
                                        "EC_target", TraceValue.of(out.targetEcMid().doubleValue(), "mS/cm")),
                                List.of(FLAG_EC_HIGH), out.drainReplaceL().doubleValue(), "L",
                                "drain and replace at constant reservoir volume V_L");
                    } else if (out.flags().contains(FLAG_SOURCE_EC_HIGH)) {
                        c.skipV2("dosing_advice", "source water EC >= target EC; dilution with this water source cannot reach target EC");
                    } else if (out.flags().contains(FLAG_EC_LOW) || out.flags().contains(FLAG_EC_HIGH)) {
                        c.skipV2("dosing_advice", "missing reservoir volume, stock A/B factor, or source_water_ec_ms_cm");
                    } else {
                        c.skipV2("dosing_advice", "EC within target band");
                    }
                }));
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        HydroOutput res = out != null ? out : compute(in);
        Map<String, Object> outputs = new LinkedHashMap<>();
        outputs.put("ec25MsCm", res.ec25MsCm());
        outputs.put("targetEcMid", res.targetEcMid());
        outputs.put("stockAMl", res.stockAMl());
        outputs.put("stockBMl", res.stockBMl());
        outputs.put("drainReplaceL", res.drainReplaceL());
        outputs.put("dilutionMethod", "drain_and_replace_constant_volume");
        outputs.put("phDirection", res.phDirection());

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
