package com.bumi.agropastura.engine.modules.cold;

import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.engine.trace.TraceValue;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * cold.storage@1: Mean Kinetic Temperature (MKT), defrost-window suppression,
 * humidity/door/aging checks, and no-double-shrink compounding ledger advisory.
 * Advisory only: zero chiller/defrost control. Pure engine: zero DB/clock/network.
 */
public class ColdStorageModule extends TelemetryModule {

    public static final String KEY = "cold.storage";
    public static final String SUBJECT = "cold_room";

    public static final String FLAG_TEMP_OUT_OF_BAND = "TEMP_OUT_OF_BAND";
    public static final String FLAG_DEFROST_NORMAL = "DEFROST_CYCLE_NORMAL";
    public static final String FLAG_HUMIDITY_LOW = "HUMIDITY_LOW_SHRINK_RISK";
    public static final String FLAG_DOOR_OPEN_SPIKE = "DOOR_OPEN_SPIKE";
    public static final String FLAG_HOLD_AGING_WARN = "HOLD_AGING_WARN";
    public static final String FLAG_TELEMETRY_STALE = "TELEMETRY_STALE";

    public static final double DEFAULT_DELTA_H_KJ_MOL = 83.144;
    public static final double R_KJ_MOL_K = 0.0083144626;

    public record DefrostWindow(LocalTime startTime, int durationMin) {
        public boolean contains(LocalTime time) {
            if (startTime == null || durationMin <= 0) return false;
            int start = startTime.getHour() * 60 + startTime.getMinute();
            int end = start + durationMin;
            int t = time.getHour() * 60 + time.getMinute();
            if (end <= 1440) {
                return t >= start && t < end;
            }
            return t >= start || t < (end - 1440);
        }
    }

    public record HourlyReading(LocalTime time, Double tempC, Double rhPct, Double doorOpenMin) {}

    public record ActiveLot(
            String lotId,
            LocalDate entryDate,
            double balanceOpenKg,
            double dailyStorageShrinkPct,
            Integer maxHoldDays,
            Double tempMinC,
            Double tempMaxC,
            Double rhMinPct) {}

    public record LotShrinkPosting(String lotId, BigDecimal shrinkKg, long holdDays, boolean agingWarn) {}

    public record StorageInput(
            LocalDate calcDate,
            Double designTempMinC,
            Double designTempMaxC,
            Double designRhMinPct,
            double deltaHKjMol,
            double doorOpenSpikeMin,
            double holdAgingWarnRatio,
            boolean telemetryStale,
            List<DefrostWindow> defrostWindows,
            List<HourlyReading> readings,
            List<ActiveLot> activeLots) {}

    public record StorageOutput(
            BigDecimal mktC,
            BigDecimal tempMinObservedC,
            BigDecimal tempMaxObservedC,
            BigDecimal rhMeanPct,
            BigDecimal doorOpenTotalMin,
            int defrostExcursionHours,
            int nonDefrostExcursionHours,
            BigDecimal totalShrinkKg,
            List<LotShrinkPosting> shrinkPostings,
            List<String> flags,
            List<String> missing,
            boolean incomplete) {}

    private final StorageInput in;
    private StorageOutput out;

    public ColdStorageModule(StorageInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    /** Mean Kinetic Temperature (Celsius) over Celsius readings. */
    public static double meanKineticTempC(List<Double> tempsC, double deltaHKjMol) {
        double ratio = deltaHKjMol / R_KJ_MOL_K;
        double sumExp = 0.0;
        for (double tc : tempsC) {
            double tk = tc + 273.15;
            sumExp += Math.exp(-ratio / tk);
        }
        double meanExp = sumExp / tempsC.size();
        double mktK = ratio / (-Math.log(meanExp));
        return mktK - 273.15;
    }

    public static StorageOutput compute(StorageInput in) {
        Double tempMin = effectiveTempMin(in);
        Double tempMax = effectiveTempMax(in);
        Double rhMin = effectiveRhMin(in);
        double deltaH = in.deltaHKjMol() > 0 ? in.deltaHKjMol() : DEFAULT_DELTA_H_KJ_MOL;
        double doorLimit = in.doorOpenSpikeMin() > 0 ? in.doorOpenSpikeMin() : 30.0;
        double agingRatio = in.holdAgingWarnRatio() > 0 ? in.holdAgingWarnRatio() : 0.8;

        List<Double> temps = new ArrayList<>();
        double rhSum = 0.0;
        int rhCount = 0;
        double doorMinTotal = 0.0;
        int defrostExcursions = 0;
        int nonDefrostExcursions = 0;
        double obsMin = Double.POSITIVE_INFINITY;
        double obsMax = Double.NEGATIVE_INFINITY;

        if (in.readings() != null) {
            for (HourlyReading r : in.readings()) {
                if (r.tempC() != null) {
                    temps.add(r.tempC());
                    obsMin = Math.min(obsMin, r.tempC());
                    obsMax = Math.max(obsMax, r.tempC());
                    boolean outOfBand = (tempMin != null && r.tempC() < tempMin)
                            || (tempMax != null && r.tempC() > tempMax);
                    if (outOfBand) {
                        if (inDefrost(r.time(), in.defrostWindows())) {
                            defrostExcursions++;
                        } else {
                            nonDefrostExcursions++;
                        }
                    }
                }
                if (r.rhPct() != null) {
                    rhSum += r.rhPct();
                    rhCount++;
                }
                if (r.doorOpenMin() != null && r.doorOpenMin() > 0) {
                    doorMinTotal += r.doorOpenMin();
                }
            }
        }

        // Strict no-double-shrink compounding: strictly AFTER entry date
        List<LotShrinkPosting> postings = new ArrayList<>();
        BigDecimal totalShrink = BigDecimal.ZERO.setScale(3, RoundingMode.HALF_UP);
        boolean anyAgingWarn = false;
        if (in.activeLots() != null) {
            for (ActiveLot lot : in.activeLots()) {
                if (lot.balanceOpenKg() <= 0 || lot.entryDate() == null) continue;
                long holdDays = ChronoUnit.DAYS.between(lot.entryDate(), in.calcDate());
                boolean agingWarn = lot.maxHoldDays() != null && lot.maxHoldDays() > 0
                        && holdDays >= Math.floor(lot.maxHoldDays() * agingRatio);
                if (agingWarn) anyAgingWarn = true;
                BigDecimal shrink = BigDecimal.ZERO.setScale(3, RoundingMode.HALF_UP);
                if (holdDays >= 1 && lot.dailyStorageShrinkPct() > 0) {
                    shrink = bd(lot.balanceOpenKg() * lot.dailyStorageShrinkPct(), 3);
                    totalShrink = totalShrink.add(shrink);
                }
                postings.add(new LotShrinkPosting(lot.lotId(), shrink, Math.max(0, holdDays), agingWarn));
            }
        }

        List<String> flags = new ArrayList<>();
        if (in.telemetryStale()) flags.add(FLAG_TELEMETRY_STALE);
        if (defrostExcursions > 0) flags.add(FLAG_DEFROST_NORMAL);
        if (nonDefrostExcursions > 0) flags.add(FLAG_TEMP_OUT_OF_BAND);

        BigDecimal rhMean = rhCount > 0 ? bd(rhSum / rhCount, 2) : null;
        if (rhMean != null && rhMin != null && rhMean.doubleValue() < rhMin) {
            flags.add(FLAG_HUMIDITY_LOW);
        }
        if (doorMinTotal > doorLimit) flags.add(FLAG_DOOR_OPEN_SPIKE);
        if (anyAgingWarn) flags.add(FLAG_HOLD_AGING_WARN);

        BigDecimal mkt = temps.isEmpty() ? null : bd(meanKineticTempC(temps, deltaH), 3);
        BigDecimal tMinObs = temps.isEmpty() ? null : bd(obsMin, 2);
        BigDecimal tMaxObs = temps.isEmpty() ? null : bd(obsMax, 2);
        boolean incomplete = temps.isEmpty();
        List<String> missing = new ArrayList<>();
        if (incomplete) missing.add("hourly_temp_c");
        if (tempMin == null && tempMax == null) missing.add("target_temp_band");

        return new StorageOutput(
                mkt, tMinObs, tMaxObs, rhMean, bd(doorMinTotal, 1),
                defrostExcursions, nonDefrostExcursions,
                totalShrink, List.copyOf(postings),
                List.copyOf(flags), List.copyOf(missing), incomplete);
    }

    private static boolean inDefrost(LocalTime t, List<DefrostWindow> windows) {
        if (t == null || windows == null || windows.isEmpty()) return false;
        for (DefrostWindow w : windows) {
            if (w.contains(t)) return true;
        }
        return false;
    }

    private static Double effectiveTempMin(StorageInput in) {
        Double band = in.designTempMinC();
        if (in.activeLots() != null) {
            for (ActiveLot l : in.activeLots()) {
                if (l.tempMinC() != null) band = band == null ? l.tempMinC() : Math.max(band, l.tempMinC());
            }
        }
        return band;
    }

    private static Double effectiveTempMax(StorageInput in) {
        Double band = in.designTempMaxC();
        if (in.activeLots() != null) {
            for (ActiveLot l : in.activeLots()) {
                if (l.tempMaxC() != null) band = band == null ? l.tempMaxC() : Math.min(band, l.tempMaxC());
            }
        }
        return band;
    }

    private static Double effectiveRhMin(StorageInput in) {
        Double band = in.designRhMinPct();
        if (in.activeLots() != null) {
            for (ActiveLot l : in.activeLots()) {
                if (l.rhMinPct() != null) band = band == null ? l.rhMinPct() : Math.max(band, l.rhMinPct());
            }
        }
        return band;
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(
                step("mean_kinetic_temp", this::stepMkt),
                step("defrost_and_bands", this::stepBands),
                step("storage_shrink", this::stepShrink));
    }

    private void stepMkt(CalculationContext c) {
        out = compute(in);
        if (out.incomplete()) {
            c.skipV2("mean_kinetic_temp", "no hourly temperature readings available");
            return;
        }
        c.step("mean_kinetic_temp", "MKT = (dH/R) / (-ln(mean(exp(-(dH/R)/T_K)))) - 273.15",
                Map.of("delta_h_kj_mol", TraceValue.of(in.deltaHKjMol(), "kJ/mol")),
                out.flags(), out.mktC().doubleValue(), "degC");
    }

    private void stepBands(CalculationContext c) {
        if (out.incomplete()) {
            c.skipV2("defrost_and_bands", "incomplete telemetry");
            return;
        }
        c.step("defrost_and_bands", "excursions inside defrost windows suppressed",
                Map.of("defrost_excursion_hours", TraceValue.of((double) out.defrostExcursionHours(), "h"),
                        "door_open_total_min", TraceValue.of(out.doorOpenTotalMin().doubleValue(), "min")),
                out.flags(), (double) out.nonDefrostExcursionHours(), "h");
    }

    private void stepShrink(CalculationContext c) {
        c.step("storage_shrink", "sum(balance_open_day * daily_storage_shrink_pct) strictly after entry date",
                Map.of("lot_count", TraceValue.of((double) out.shrinkPostings().size(), "-")),
                List.of(), out.totalShrinkKg().doubleValue(), "kg");
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        StorageOutput res = out != null ? out : compute(in);
        Map<String, Object> outputs = new LinkedHashMap<>();
        outputs.put("mktC", res.mktC());
        outputs.put("tempMinObservedC", res.tempMinObservedC());
        outputs.put("tempMaxObservedC", res.tempMaxObservedC());
        outputs.put("rhMeanPct", res.rhMeanPct());
        outputs.put("doorOpenTotalMin", res.doorOpenTotalMin());
        outputs.put("defrostExcursionHours", res.defrostExcursionHours());
        outputs.put("nonDefrostExcursionHours", res.nonDefrostExcursionHours());
        outputs.put("totalShrinkKg", res.totalShrinkKg());

        Map<String, Object> flags = new LinkedHashMap<>();
        flags.put("alertCodes", res.flags());

        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", !res.incomplete());
        completeness.put("missing", res.missing());
        completeness.put("resultQuality", res.incomplete() ? "incomplete" : "measured");

        return new TelemetryResult(
                res.incomplete() ? TelemetryResult.INCOMPLETE : TelemetryResult.ACCEPTED,
                outputs, flags, completeness, Set.of());
    }

    private static BigDecimal bd(double v, int scale) {
        return BigDecimal.valueOf(v).setScale(scale, RoundingMode.HALF_UP);
    }
}
