package com.bumi.agropastura.engine.modules.cold;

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
 * cold.heat_load@1: steady-state cold-room refrigeration load & pull-down capacity check.
 * All instantaneous heat loads are in Watts (W); daily totals in kWh/day.
 * Advisory only: zero chiller/compressor control. Pure engine: zero DB/clock/network.
 */
public class ColdHeatLoadModule extends TelemetryModule {

    public static final String KEY = "cold.heat_load";
    public static final String SUBJECT = "cold_room";

    public static final String FLAG_CAPACITY_SHORT = "REFRIGERATION_CAPACITY_SHORT";
    public static final String FLAG_PULLDOWN_SHORT = "PULLDOWN_CAPACITY_SHORT";
    public static final String FLAG_AMBIENT_ESTIMATED = "AMBIENT_ESTIMATED";

    public static final double DEFAULT_AIR_DENSITY = 1.25;
    public static final double DEFAULT_ATM_KPA = 101.325;

    public record SurfaceSpec(String surface, double uWM2K, double areaM2) {}

    public record ProductEntry(
            String lotId,
            double massKg,
            Double entryTempC,
            double cpAboveKjKgK,
            Double cpBelowKjKgK,
            Double latentHeatKjKg,
            Double freezingPointC) {}

    public record HeatLoadInput(
            Double volumeM3,
            List<SurfaceSpec> surfaces,
            Double designTempC,
            Double designRhPct,
            Double ambientTempC,
            Double ambientRhPct,
            boolean ambientEstimated,
            Double installedCapacityW,
            Double compressorRunTimeH,
            double achPerDay,
            double equipLoadW,
            double pulldownHours,
            double defrostHeatKwhDay,
            double airDensityKgM3,
            double atmPressureKpa,
            List<ProductEntry> enteredLots) {}

    public record HeatLoadOutput(
            BigDecimal qTransW,
            BigDecimal qInfW,
            BigDecimal qEquipW,
            BigDecimal qProductDayKwh,
            BigDecimal qProductPeakW,
            BigDecimal qDefrostKwh,
            BigDecimal qDailyKwh,
            BigDecimal requiredCapacityW,
            BigDecimal peakPulldownW,
            BigDecimal installedCapacityW,
            BigDecimal dailyUtilizationPct,
            BigDecimal peakUtilizationPct,
            BigDecimal ambientEnthalpyKjKg,
            BigDecimal roomEnthalpyKjKg,
            List<String> flags,
            List<String> missing,
            boolean incomplete) {}

    private final HeatLoadInput in;
    private HeatLoadOutput out;

    public ColdHeatLoadModule(HeatLoadInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    /** Moist-air specific enthalpy h(T, RH) in kJ/kg dry air (Tetens + ASHRAE linear). */
    public static double moistAirEnthalpyKjKg(double tempC, double rhPct, double atmKpa) {
        double pSat = 0.61078 * Math.exp((17.27 * tempC) / (tempC + 237.3));
        double pV = Math.max(0.0, Math.min(100.0, rhPct) / 100.0) * pSat;
        double denom = Math.max(atmKpa - pV, 0.001);
        double w = 0.62198 * pV / denom;
        return 1.006 * tempC + w * (2501.0 + 1.86 * tempC);
    }

    public static HeatLoadOutput compute(HeatLoadInput in) {
        List<String> missing = new ArrayList<>();
        if (in.volumeM3() == null || in.volumeM3() <= 0) missing.add("volume_m3");
        if (in.designTempC() == null) missing.add("design_temp_c");
        if (in.ambientTempC() == null) missing.add("ambient_temp_c");
        if (in.compressorRunTimeH() == null || in.compressorRunTimeH() < 1 || in.compressorRunTimeH() > 24) {
            missing.add("compressor_run_time_h");
        }
        if (!missing.isEmpty()) {
            return new HeatLoadOutput(null, null, null, null, null, null, null, null, null,
                    bdNullable(in.installedCapacityW(), 2), null, null, null, null,
                    List.of(), List.copyOf(missing), true);
        }

        double tRoom = in.designTempC();
        double tOut = in.ambientTempC();
        double rhRoom = in.designRhPct() == null ? 85.0 : in.designRhPct();
        double rhOut = in.ambientRhPct() == null ? 75.0 : in.ambientRhPct();
        double atm = in.atmPressureKpa() > 0 ? in.atmPressureKpa() : DEFAULT_ATM_KPA;
        double rho = in.airDensityKgM3() > 0 ? in.airDensityKgM3() : DEFAULT_AIR_DENSITY;

        // 1. Transmission heat load (W)
        double qTrans = 0.0;
        if (in.surfaces() != null) {
            for (SurfaceSpec s : in.surfaces()) {
                qTrans += s.uWM2K() * s.areaM2() * Math.max(0.0, tOut - tRoom);
            }
        }

        // 2. Psychrometric infiltration heat load (W): kJ/kg * 1000 -> J/kg
        double hOut = moistAirEnthalpyKjKg(tOut, rhOut, atm);
        double hRoom = moistAirEnthalpyKjKg(tRoom, rhRoom, atm);
        double qInf = (in.achPerDay() * in.volumeM3() * rho * Math.max(0.0, hOut - hRoom) * 1000.0) / 86400.0;

        // 3. Product pull-down (sensible above/below freezing + latent freezing)
        double qProductKj = 0.0;
        if (in.enteredLots() != null) {
            for (ProductEntry p : in.enteredLots()) {
                if (p.massKg() <= 0 || p.entryTempC() == null || p.entryTempC() <= tRoom) continue;
                double tEntry = p.entryTempC();
                Double tFreeze = p.freezingPointC();
                if (tFreeze != null && tRoom < tFreeze && tFreeze < tEntry) {
                    double cpAbove = p.cpAboveKjKgK();
                    double cpBelow = p.cpBelowKjKgK() != null ? p.cpBelowKjKgK() : cpAbove;
                    double latent = p.latentHeatKjKg() != null ? p.latentHeatKjKg() : 0.0;
                    qProductKj += p.massKg() * (
                            cpAbove * (tEntry - tFreeze)
                            + latent
                            + cpBelow * (tFreeze - tRoom));
                } else if (tFreeze != null && tEntry <= tFreeze) {
                    double cpBelow = p.cpBelowKjKgK() != null ? p.cpBelowKjKgK() : p.cpAboveKjKgK();
                    qProductKj += p.massKg() * cpBelow * (tEntry - tRoom);
                } else {
                    qProductKj += p.massKg() * p.cpAboveKjKgK() * (tEntry - tRoom);
                }
            }
        }
        double qProductDayKwh = qProductKj / 3600.0;
        double pulldownH = in.pulldownHours() > 0 ? in.pulldownHours() : 18.0;
        double qProductPeakW = (qProductDayKwh * 1000.0) / pulldownH;

        // 4. Equipment & daily/peak totals
        double qEquip = Math.max(0.0, in.equipLoadW());
        double qDefrostKwh = Math.max(0.0, in.defrostHeatKwhDay());
        double baseW = qTrans + qInf + qEquip;
        double qDailyKwh = (baseW * 24.0) / 1000.0 + qProductDayKwh + qDefrostKwh;
        double requiredW = (qDailyKwh * 1000.0) / in.compressorRunTimeH();
        double peakW = baseW + qProductPeakW;

        List<String> flags = new ArrayList<>();
        if (in.ambientEstimated()) flags.add(FLAG_AMBIENT_ESTIMATED);

        BigDecimal dailyUtil = null;
        BigDecimal peakUtil = null;
        if (in.installedCapacityW() != null && in.installedCapacityW() > 0) {
            dailyUtil = bd((requiredW / in.installedCapacityW()) * 100.0, 2);
            peakUtil = bd((peakW / in.installedCapacityW()) * 100.0, 2);
            if (requiredW > in.installedCapacityW()) flags.add(FLAG_CAPACITY_SHORT);
            if (peakW > in.installedCapacityW()) flags.add(FLAG_PULLDOWN_SHORT);
        }

        return new HeatLoadOutput(
                bd(qTrans, 2), bd(qInf, 2), bd(qEquip, 2),
                bd(qProductDayKwh, 3), bd(qProductPeakW, 2), bd(qDefrostKwh, 3),
                bd(qDailyKwh, 3), bd(requiredW, 2), bd(peakW, 2),
                bdNullable(in.installedCapacityW(), 2), dailyUtil, peakUtil,
                bd(hOut, 2), bd(hRoom, 2),
                List.copyOf(flags), List.of(), false);
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(
                step("transmission_load", this::stepTransmission),
                step("infiltration_load", this::stepInfiltration),
                step("product_pulldown", this::stepProductPulldown),
                step("capacity_check", this::stepCapacity));
    }

    private void stepTransmission(CalculationContext c) {
        out = compute(in);
        if (out.incomplete()) {
            c.skipV2("transmission_load", "missing: " + String.join(", ", out.missing()));
            return;
        }
        c.step("transmission_load", "Q_trans = sum(U_i * A_i * max(0, T_out - T_room))",
                Map.of("T_out", TraceValue.of(in.ambientTempC(), "degC"),
                        "T_room", TraceValue.of(in.designTempC(), "degC")),
                List.of(), out.qTransW().doubleValue(), "W");
    }

    private void stepInfiltration(CalculationContext c) {
        if (out.incomplete()) {
            c.skipV2("infiltration_load", "incomplete inputs");
            return;
        }
        c.step("infiltration_load", "Q_inf = ACH * V * rho * max(0, h_out - h_room) * 1000 / 86400",
                Map.of("h_out", TraceValue.of(out.ambientEnthalpyKjKg().doubleValue(), "kJ/kg"),
                        "h_room", TraceValue.of(out.roomEnthalpyKjKg().doubleValue(), "kJ/kg"),
                        "ach_per_day", TraceValue.of(in.achPerDay(), "1/d")),
                List.of(), out.qInfW().doubleValue(), "W");
    }

    private void stepProductPulldown(CalculationContext c) {
        if (out.incomplete()) {
            c.skipV2("product_pulldown", "incomplete inputs");
            return;
        }
        c.step("product_pulldown", "Q_product_peak = Q_product_day_kwh * 1000 / pulldown_hours",
                Map.of("q_product_day_kwh", TraceValue.of(out.qProductDayKwh().doubleValue(), "kWh/d"),
                        "pulldown_hours", TraceValue.of(in.pulldownHours(), "h")),
                List.of(), out.qProductPeakW().doubleValue(), "W");
    }

    private void stepCapacity(CalculationContext c) {
        if (out.incomplete()) {
            c.skipV2("capacity_check", "incomplete inputs");
            return;
        }
        c.step("capacity_check", "Required_W = Q_daily_kwh * 1000 / compressor_run_time_h",
                Map.of("q_daily_kwh", TraceValue.of(out.qDailyKwh().doubleValue(), "kWh/d"),
                        "peak_pulldown_w", TraceValue.of(out.peakPulldownW().doubleValue(), "W")),
                out.flags(), out.requiredCapacityW().doubleValue(), "W");
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        HeatLoadOutput res = out != null ? out : compute(in);
        Map<String, Object> outputs = new LinkedHashMap<>();
        outputs.put("qTransW", res.qTransW());
        outputs.put("qInfW", res.qInfW());
        outputs.put("qEquipW", res.qEquipW());
        outputs.put("qProductDayKwh", res.qProductDayKwh());
        outputs.put("qProductPeakW", res.qProductPeakW());
        outputs.put("qDefrostKwh", res.qDefrostKwh());
        outputs.put("qDailyKwh", res.qDailyKwh());
        outputs.put("requiredCapacityW", res.requiredCapacityW());
        outputs.put("peakPulldownW", res.peakPulldownW());
        outputs.put("dailyUtilizationPct", res.dailyUtilizationPct());
        outputs.put("peakUtilizationPct", res.peakUtilizationPct());
        outputs.put("ambientEnthalpyKjKg", res.ambientEnthalpyKjKg());
        outputs.put("roomEnthalpyKjKg", res.roomEnthalpyKjKg());

        Map<String, Object> flags = new LinkedHashMap<>();
        flags.put("alertCodes", res.flags());

        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", !res.incomplete());
        completeness.put("missing", res.missing());
        completeness.put("resultQuality", res.incomplete() ? "incomplete" : (in.ambientEstimated() ? "estimated" : "measured"));

        return new TelemetryResult(
                res.incomplete() ? TelemetryResult.INCOMPLETE : TelemetryResult.ACCEPTED,
                outputs, flags, completeness, Set.of());
    }

    private static BigDecimal bd(double v, int scale) {
        return BigDecimal.valueOf(v).setScale(scale, RoundingMode.HALF_UP);
    }

    private static BigDecimal bdNullable(Double v, int scale) {
        return v == null ? null : bd(v, scale);
    }
}
