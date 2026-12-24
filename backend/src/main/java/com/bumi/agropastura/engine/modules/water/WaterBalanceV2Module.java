package com.bumi.agropastura.engine.modules.water;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.CalculationModule;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.modules.flora.SalinityModule;
import com.bumi.agropastura.engine.modules.water.WaterBalanceModule.Result;
import com.bumi.agropastura.engine.modules.water.WaterBalanceV2Input.Line;
import com.bumi.agropastura.engine.modules.water.WaterBalanceV2Input.Reading;
import com.bumi.agropastura.engine.trace.TraceValue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Consumer;

import static com.bumi.agropastura.engine.CalculationContext.r;

/**
 * {@code water_balance@2}, daily, per zone (mm). Spec: calculation-layer design, section 5.1.
 *
 * <pre>
 * ETc     = ET0 * min(Ks * Kcb * HM + Ke, Kc_max)            (dual Kc, FAO-56)
 * W       = M_open + R_eff + I_applied - ETc
 * M_close = W - D - surface_excess                           in [0, FC]
 * </pre>
 *
 * Rainfall, ET0 (or the Hargreaves inputs) and the opening are required: without them the run is INCOMPLETE and later
 * steps are traced as skipped. Every other missing input skips only the steps that need it; a fallback is traced,
 * flagged and lowers the result quality to 'estimated'. Nothing is keyed on a crop, stage or soil name.
 */
public class WaterBalanceV2Module implements CalculationModule {

    public static final String HEAT_STRESS = "HEAT_STRESS";
    public static final String LOW_MOISTURE_WARN = "LOW_MOISTURE_WARN";
    public static final String CRITICAL_DEFICIT = "CRITICAL_DEFICIT";
    public static final String SATURATION_RISK = "SATURATION_RISK";
    public static final String SUSPECT_CLOG_OR_LEAK = "SUSPECT_CLOG_OR_LEAK";
    public static final String MOISTURE_DROP_ANOMALY = "MOISTURE_DROP_ANOMALY";
    public static final String ET0_HARGREAVES = "ET0_HARGREAVES";
    public static final String KE_SINGLE_KC_FALLBACK = "KE_SINGLE_KC_FALLBACK";

    /** Codes only version 1 raises; closed by the first accepted v2 run of a zone. */
    public static final Set<String> V1_ONLY_CODES =
            Set.of("WATER_STRESS", "BELOW_WILTING_POINT", "WATERLOGGING_RISK", "SENSOR_DRIFT");
    /** Codes only version 2 raises; a re-run of a version-1 date must not resolve them. */
    public static final Set<String> V2_ONLY_CODES = Set.of(LOW_MOISTURE_WARN, CRITICAL_DEFICIT, SATURATION_RISK,
            SUSPECT_CLOG_OR_LEAK, MOISTURE_DROP_ANOMALY, ET0_HARGREAVES, KE_SINGLE_KC_FALLBACK);

    private final WaterBalanceV2Input in;
    private final List<Map<String, Object>> recommendations = new ArrayList<>();

    public WaterBalanceV2Module(WaterBalanceV2Input in) {
        valid(in.wiltingPointMm() >= 0 && in.fieldCapacityMm() > in.wiltingPointMm(), "field capacity must exceed wilting point");
        valid(in.depletionFraction() >= 0 && in.depletionFraction() <= 1, "depletion fraction must be in [0, 1]");
        valid(in.runoffFactor() >= 0 && in.runoffFactor() <= 1, "runoff factor must be in [0, 1]");
        valid(in.areaM2() > 0, "area must be > 0");
        valid(in.irrigationEfficiency() > 0 && in.irrigationEfficiency() <= 1, "irrigation efficiency must be in (0, 1]");
        valid(in.rewMm() == null || in.tewMm() == null || in.tewMm() > in.rewMm(), "TEW must exceed REW");
        valid(in.wettedFraction() == null || in.wettedFraction() > 0 && in.wettedFraction() <= 1, "f_w must be in (0, 1]");
        valid(in.wettedFractionOpen() == null || in.wettedFractionOpen() > 0 && in.wettedFractionOpen() <= 1,
                "carried f_w must be in (0, 1]");
        valid(in.fCover() == null || in.fCover() >= 0 && in.fCover() <= 1, "f_cover must be in [0, 1]");
        this.in = in;
    }

    private static void valid(boolean ok, String message) {
        if (!ok) throw new IllegalArgumentException(message);
    }

    @Override
    public String name() {
        return "water_balance";
    }

    @Override
    public int traceVersion() {
        return 2;
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(
                step("input_completeness", this::completeness), step("et0_method", this::et0),
                step("heat_multiplier", this::heat), step("surface_evaporation", this::evaporation),
                step("water_stress", this::stress), step("crop_et", this::cropEt),
                step("effective_rain", this::effectiveRain), step("irrigation_three_way", this::irrigation),
                step("drainage", this::drainage), step("closing_moisture", this::closing),
                step("recommendation", this::recommendation), step("sensor_residual", this::sensor),
                step("hydraulic_check", this::hydraulic));
    }

    public CalculationContext newContext() {
        recommendations.clear();
        return new CalculationContext()
                .putIfKnown("rain", known(in.rainfall())).putIfKnown("tmax", known(in.tempMax()))
                .putIfKnown("open", in.openingMm()).putIfKnown("planned", in.plannedIrrigationMm());
    }

    // ------------------------------------------------------------------ 1 inputs

    private void completeness(CalculationContext c) {
        List<String> missing = new ArrayList<>();
        List<String> optional = new ArrayList<>();
        Map<String, String> nonMeasured = new LinkedHashMap<>();
        Map<String, TraceValue> tin = new LinkedHashMap<>();

        reading("rainfall_mm", in.rainfall(), "mm", missing, nonMeasured, tin);
        boolean hargreaves = known(in.et0()) == null && hargreavesPossible();
        reading("et0_mm", in.et0(), "mm", hargreaves ? optional : missing, nonMeasured, tin);
        reading("temp_max_c", in.tempMax(), "°C", optional, nonMeasured, tin);
        reading("temp_min_c", in.tempMin(), "°C", optional, nonMeasured, tin);
        reading("rh_mean_pct", in.rhMean(), "%", optional, nonMeasured, tin);
        reading("soil_moisture_mm", in.sensor(), "mm", optional, nonMeasured, tin);
        if (in.zoneMeterDataMissing()) optional.add("zone_meter_volume_l");

        tin.put("opening_storage", new TraceValue(in.openingMm(), "mm", in.openingBasis(), null));
        if (in.openingMm() == null) missing.add("opening_storage");
        else nonMeasured.put("opening_storage:" + in.openingBasis(), "carried");

        // a plan with nothing logged is unknowable: it may or may not have run
        if (in.plannedIrrigationMm() != null && in.plannedIrrigationMm() > 0 && in.actualIrrigationMm() == null) {
            missing.add("irrigation_actual");
        } else if (meterDown() && !in.irrigationCutoff()) {
            missing.add("irrigation_actual"); // unknown, not 0; at a cutoff stage water is not counted either way
        }
        c.flag("missingInputs", missing);
        c.flag("optionalMissing", optional);
        c.flag("inputQuality", nonMeasured);

        List<String> raised = new ArrayList<>();
        if (!missing.isEmpty()) {
            c.halt("incomplete inputs: " + String.join(", ", missing));
            c.flag("incomplete", true);
            raise(c, raised, "DATA_INCOMPLETE", AlertDraft.WARNING,
                    "Calculation incomplete, missing: " + String.join(", ", missing) + ".",
                    Map.of("missing", missing, "date", String.valueOf(in.calcDate())));
        } else if (in.openingGapDays() != null && in.openingGapDays() > in.maxOpeningGapDays()) {
            c.flag("openingStale", true);
            raise(c, raised, "OPENING_STALE", AlertDraft.WARNING, "Opening storage is " + in.openingGapDays()
                            + " day(s) old, above the gap limit " + in.maxOpeningGapDays() + ".",
                    Map.of("gapDays", in.openingGapDays(), "limitDays", in.maxOpeningGapDays(),
                            "basis", String.valueOf(in.openingBasis())));
        }
        c.step("input_completeness", "count of required inputs missing: rainfall, ET0 or Hargreaves inputs, M_open, "
                        + "actual irrigation when one was planned or the zone meter was down", tin, raised, missing.size(), "count",
                missing.isEmpty() ? null : "missing: " + String.join(", ", missing));
    }

    private static void reading(String name, Reading rd, String unit, List<String> ifMissing,
                                Map<String, String> nonMeasured, Map<String, TraceValue> tin) {
        Double v = known(rd);
        tin.put(name, new TraceValue(v, unit, rd == null ? null : rd.source(), v == null ? "missing" : rd.quality()));
        if (v == null) ifMissing.add(name);
        else if (rd.quality() != null && !"measured".equals(rd.quality())) nonMeasured.put(name, rd.quality());
    }

    // ------------------------------------------------------------------ 2 ET0

    private boolean hargreavesPossible() {
        Double hi = known(in.tempMax()), lo = known(in.tempMin());
        return hi != null && lo != null && hi >= lo && in.latitudeDeg() != null;
    }

    /** FAO-56 eq. 21 as mm/day of evaporation (x 0.408). Polar day and night are clamped, never NaN. */
    public static double extraterrestrialRadiationMm(double latitudeDeg, int dayOfYear) {
        double phi = Math.toRadians(latitudeDeg);
        double angle = 2 * Math.PI * dayOfYear / 365;
        double dr = 1 + 0.033 * Math.cos(angle);
        double decl = 0.409 * Math.sin(angle - 1.39);
        double ws = Math.acos(Math.max(-1, Math.min(1, -Math.tan(phi) * Math.tan(decl))));
        double mj = 24 * 60 / Math.PI * 0.0820 * dr
                * (ws * Math.sin(phi) * Math.sin(decl) + Math.cos(phi) * Math.cos(decl) * Math.sin(ws));
        return Math.max(0, 0.408 * mj);
    }

    public static double hargreavesEt0Mm(double raMm, double tMax, double tMin) {
        return Math.max(0, 0.0023 * raMm * ((tMax + tMin) / 2 + 17.8) * Math.sqrt(tMax - tMin));
    }

    private void et0(CalculationContext c) {
        Double imported = known(in.et0());
        if (imported != null) {
            c.put("et0", imported);
            c.step("et0_method", "ET0 as reported (FAO-56 Penman-Monteith)",
                    Map.of("ET0", new TraceValue(imported, "mm", in.et0().source(), in.et0().quality())), List.of(),
                    r(imported), "mm");
            return;
        }
        double hi = known(in.tempMax()), lo = known(in.tempMin());
        double ra = extraterrestrialRadiationMm(in.latitudeDeg(), in.calcDate().getDayOfYear());
        c.step("extraterrestrial_radiation", "FAO-56 eq. 21, x 0.408 to mm/day",
                inputs("latitude", tv(in.latitudeDeg(), "°"), "day_of_year", tv(in.calcDate().getDayOfYear(), "d")),
                List.of(), r(ra), "mm");
        double et0 = hargreavesEt0Mm(ra, hi, lo);
        c.put("et0", et0);
        c.flag("et0Hargreaves", true);
        List<String> raised = new ArrayList<>();
        raise(c, raised, ET0_HARGREAVES, AlertDraft.INFO, "ET0 was missing; it was estimated from temperature (Hargreaves).",
                Map.of("et0Mm", r(et0), "date", String.valueOf(in.calcDate())));
        c.step("et0_method", "ET0 = 0.0023 * Ra * (T_mean + 17.8) * sqrt(T_max - T_min)",
                inputs("Ra", tv(r(ra), "mm"), "T_max", tv(hi, "°C"), "T_min", tv(lo, "°C")), raised, r(et0), "mm",
                "fallback: Hargreaves");
    }

    // ------------------------------------------------------------------ 3 heat multiplier

    private void heat(CalculationContext c) {
        List<String> raised = new ArrayList<>();
        double heat = 0;
        if (!c.has("tmax")) {
            c.skipV2("heat_term", "temp_max_c missing");
        } else if (in.heatThresholdC() == null) {
            c.skipV2("heat_term", "no heat threshold in the crop profile");
        } else {
            double t = c.get("tmax");
            if (t > in.heatThresholdC()) {
                raise(c, raised, HEAT_STRESS, AlertDraft.WARNING, "Max temperature " + r(t) + " degC above crop threshold "
                        + r(in.heatThresholdC()) + " degC.", Map.of("tempMaxC", t, "thresholdC", in.heatThresholdC()));
            }
            if (c.flags().containsKey("et0Hargreaves")) {
                c.skipV2("heat_term", "ET0 is Hargreaves, which is temperature-driven: heat would be counted twice");
            } else {
                heat = in.alphaHeat() * Math.max(0, t - in.heatThresholdC());
                c.step("heat_term", "alpha_heat * max(0, T_max - T_thresh)", inputs("alpha_heat", tv(in.alphaHeat(), "1/°C"),
                        "T_max", tv(t, "°C"), "T_thresh", tv(in.heatThresholdC(), "°C")), List.of(), r(heat), "-");
            }
        }
        double exposure = 0;
        if (in.exposureIndex() == null) {
            c.skipV2("exposure_term", "no exposure index for the zone");
        } else {
            exposure = in.alphaExp() * (in.exposureIndex() - 1);
            c.step("exposure_term", "alpha_exp * (ExposureIndex - 1)", inputs("alpha_exp", tv(in.alphaExp(), "-"),
                    "ExposureIndex", tv(in.exposureIndex(), "-")), List.of(), r(exposure), "-");
        }
        double hm = Math.max(0, 1 + heat + exposure);
        c.put("hm", hm);
        c.step("heat_multiplier", "HM = 1 + heat_term + exposure_term",
                inputs("heat_term", tv(r(heat), "-"), "exposure_term", tv(r(exposure), "-")), raised, r(hm), "-");
    }

    // ------------------------------------------------------------------ 4 surface evaporation

    private boolean dualKc() {
        return in.kcb() != null && in.kcMax() != null;
    }

    /** The zone has a meter without a usable value and nobody logged an irrigation. */
    private boolean meterDown() {
        return in.zoneMeterDataMissing() && in.actualIrrigationMm() == null;
    }

    private boolean irrigatedToday() {
        return !in.irrigationCutoff() && in.actualIrrigationMm() != null && in.actualIrrigationMm() > 0;
    }

    private boolean rainToday() {
        return known(in.rainfall()) != null && known(in.rainfall()) > 0;
    }

    /** f_w of the line(s) on an irrigated day, 1.0 on a rain-only day, else that of the last wetting; null = unknown. */
    private Double wetted() {
        if (irrigatedToday()) return in.wettedFraction();
        return rainToday() ? Double.valueOf(1.0) : in.wettedFractionOpen();
    }

    /** f_w the next dry day evaporates over: rain wetted the whole surface, also on an irrigated day. */
    private Double wettedClose() {
        return rainToday() ? Double.valueOf(1.0) : wetted();
    }

    private void evaporation(CalculationContext c) {
        if (!dualKc()) {
            c.flag("singleKc", true);
            c.skipV2("surface_evaporation", "single_kc: the crop has no dual-Kc parameters for this stage");
            return;
        }
        String unknown = in.surfaceDepletionOpenMm() == null ? "De_open unknown"
                : in.rewMm() == null || in.tewMm() == null ? "REW/TEW unknown for the soil"
                : in.fCover() == null ? "f_cover unknown for the zone"
                : wetted() == null ? (irrigatedToday() ? "wetted fraction of the irrigation line unknown"
                : "wetted fraction of the last wetting unknown") : null;
        if (unknown != null) {
            double ke = Math.max(0, in.kc() - in.kcb());
            c.put("ke", ke);
            c.flag("keFallback", true);
            List<String> raised = new ArrayList<>();
            raise(c, raised, KE_SINGLE_KC_FALLBACK, AlertDraft.INFO,
                    "Soil evaporation taken from the single crop coefficient: " + unknown + ".", Map.of("reason", unknown));
            c.step("surface_evaporation", "Ke = max(0, Kc - Kcb)", inputs("Kc", tv(in.kc(), "-"), "Kcb", tv(in.kcb(), "-")),
                    raised, r(ke), "-", "fallback: " + unknown);
            return;
        }
        double de = in.surfaceDepletionOpenMm(), rew = in.rewMm(), tew = in.tewMm();
        double kr = de <= rew ? 1 : Math.max(0, (tew - de) / (tew - rew));
        c.step("evaporation_reduction", "Kr = 1 if De_open <= REW else (TEW - De_open) / (TEW - REW)",
                inputs("De_open", tv(de, "mm"), "REW", tv(rew, "mm"), "TEW", tv(tew, "mm")), List.of(), r(kr), "-");
        double few = Math.min(1 - in.fCover(), wetted());
        c.put("few", few);
        c.step("exposed_wetted_fraction", "few = min(1 - f_cover, f_w)",
                inputs("f_cover", tv(in.fCover(), "-"), "f_w", tv(wetted(), "-")), List.of(), r(few), "-",
                irrigatedToday() ? null : rainToday() ? "rain only: f_w = 1" : "dry day: f_w of the last wetting");
        double ke = Math.max(0, Math.min(kr * (in.kcMax() - in.kcb()), few * in.kcMax()));
        c.put("ke", ke);
        c.step("surface_evaporation", "Ke = min(Kr * (Kc_max - Kcb), few * Kc_max)", inputs("Kr", tv(r(kr), "-"),
                "few", tv(r(few), "-"), "Kcb", tv(in.kcb(), "-"), "Kc_max", tv(in.kcMax(), "-")), List.of(), r(ke), "-");
    }

    // ------------------------------------------------------------------ 5 water stress

    private double taw() {
        return in.fieldCapacityMm() - in.wiltingPointMm();
    }

    private void stress(CalculationContext c) {
        double taw = taw(), raw = in.depletionFraction() * taw;
        double dr = in.fieldCapacityMm() - c.get("open");
        double ks;
        if (dr <= raw) ks = 1;
        else if (raw >= taw) ks = 0;    // p = 1: no linear range left, and no division by zero
        else ks = Math.max(0, Math.min(1, (taw - dr) / ((1 - in.depletionFraction()) * taw)));
        c.put("ks", ks);
        c.step("water_stress", "Ks = 1 if Dr <= RAW else (TAW - Dr) / ((1 - p) * TAW); Dr = FC - M_open",
                inputs("M_open", new TraceValue(c.get("open"), "mm", in.openingBasis(), null),
                        "FC", tv(in.fieldCapacityMm(), "mm"), "WP", tv(in.wiltingPointMm(), "mm"),
                        "p", tv(in.depletionFraction(), "-")), List.of(), r(ks), "-");
    }

    // ------------------------------------------------------------------ 6 crop ET

    private void cropEt(CalculationContext c) {
        double et0 = c.get("et0"), hm = c.get("hm");
        if (!dualKc()) {
            double etc = et0 * in.kc() * hm;
            c.put("etc", etc);
            c.step("crop_et", "ET_c = ET0 * Kc * HM", inputs("ET0", tv(r(et0), "mm"), "Kc", tv(in.kc(), "-"),
                    "HM", tv(r(hm), "-")), List.of(), r(etc), "mm", "single_kc");
            return;
        }
        double ks = c.get("ks"), ke = c.get("ke"), kcbAdj = in.kcb() * hm;
        double tAct = et0 * ks * kcbAdj, tPot = et0 * kcbAdj;
        double etc = et0 * Math.min(ks * kcbAdj + ke, in.kcMax());
        c.put("tAct", tAct).put("tPot", tPot).put("etc", etc);
        c.step("transpiration_actual", "T_act = ET0 * Ks * Kcb * HM", inputs("ET0", tv(r(et0), "mm"), "Ks", tv(r(ks), "-"),
                "Kcb", tv(in.kcb(), "-"), "HM", tv(r(hm), "-")), List.of(), r(tAct), "mm");
        c.step("transpiration_potential", "T_pot = ET0 * Kcb * HM", inputs("ET0", tv(r(et0), "mm"),
                "Kcb", tv(in.kcb(), "-"), "HM", tv(r(hm), "-")), List.of(), r(tPot), "mm");
        c.step("crop_et", "ET_c = ET0 * min(Ks * Kcb_adj + Ke, Kc_max)", inputs("ET0", tv(r(et0), "mm"),
                "Ks", tv(r(ks), "-"), "Kcb_adj", tv(r(kcbAdj), "-"), "Ke", tv(r(ke), "-"),
                "Kc_max", tv(in.kcMax(), "-")), List.of(), r(etc), "mm");
    }

    // ------------------------------------------------------------------ 7 rain

    private void effectiveRain(CalculationContext c) {
        double rain = c.get("rain"), ic = 0;
        if (in.interceptionCapacityMm() == null || in.fCover() == null) {
            c.skipV2("interception", in.fCover() == null ? "f_cover unknown for the zone"
                    : "no interception capacity for the crop");
        } else {
            ic = Math.min(rain, in.interceptionCapacityMm() * in.fCover());
            c.put("ic", ic);
            c.step("interception", "I_c = min(rain, interception_capacity * f_cover)", inputs("rain", tv(rain, "mm"),
                    "interception_capacity", tv(in.interceptionCapacityMm(), "mm"), "f_cover", tv(in.fCover(), "-")),
                    List.of(), r(ic), "mm");
        }
        double eff = (rain - ic) * (1 - in.runoffFactor());
        c.put("rEff", eff).put("rainRunoff", rain - ic - eff);
        c.step("effective_rain", "R_eff = (rain - I_c) * (1 - runoff_factor)", inputs("rain", tv(rain, "mm"),
                "I_c", tv(r(ic), "mm"), "runoff_factor", tv(in.runoffFactor(), "-")), List.of(), r(eff), "mm");
    }

    // ------------------------------------------------------------------ 8 irrigation

    private void irrigation(CalculationContext c) {
        Double planned = in.plannedIrrigationMm();
        boolean known = in.actualIrrigationMm() != null;
        double actual = known ? in.actualIrrigationMm() : 0;
        // unknown is only reachable when nothing was planned: no meter = none, a meter that was down = cutoff stage
        if (!known && !meterDown()) c.flag("irrigationAssumedNone", true);
        double applied = in.irrigationCutoff() ? 0 : actual * in.irrigationEfficiency();
        c.put("applied", applied);
        if (!meterDown()) c.put("actual", actual);

        List<String> raised = new ArrayList<>();
        if (in.irrigationCutoff() && actual > 0) {
            raise(c, raised, "IRRIGATION_AFTER_CUTOFF", AlertDraft.WARNING, "Irrigation recorded at stage '" + in.stage()
                    + "' where water is cut off; not counted.", Map.of("stage", in.stage(), "ignoredMm", r(actual)));
        }
        if (planned != null && planned > 0 && Math.abs(actual - planned) > planned * in.planDeviationFraction()) {
            raise(c, raised, "IRRIGATION_DEVIATES_FROM_PLAN", AlertDraft.INFO, "Actual irrigation " + r(actual)
                            + " mm differs from plan " + r(planned) + " mm.",
                    Map.of("plannedMm", r(planned), "actualMm", r(actual), "toleranceFraction", in.planDeviationFraction()));
        }
        c.step("irrigation_three_way", "I_applied = cutoff ? 0 : actual * eta; planned is reference only",
                inputs("planned", tv(planned == null ? null : r(planned), "mm"),
                        "actual", new TraceValue(known ? r(actual) : null, "mm", in.actualIrrigationSource(), null),
                        "eta", tv(in.irrigationEfficiency(), "-"), "cutoff", tv(in.irrigationCutoff() ? 1 : 0, "bool")),
                raised, r(applied), "mm", known ? null
                        : meterDown() ? "zone meter down: irrigation unknown, not counted at a stage with irrigation cutoff"
                        : "no plan, no events and no zone meter: assumed no irrigation");
    }

    // ------------------------------------------------------------------ 9 drainage

    private void drainage(CalculationContext c) {
        double supply = c.get("open") + c.get("rEff") + c.get("applied");
        double etc = c.get("etc");
        if (etc > supply) {
            // more than the soil holds cannot leave it; without this limit the balance would not close
            double share = supply / etc;
            c.put("etc", supply);
            if (c.has("tAct")) c.put("tAct", c.get("tAct") * share);
            c.put("eShare", share);
            c.flag("etLimitedByWater", true);
            c.step("crop_et_limit", "ET_c = min(ET_c, M_open + R_eff + I_applied); T_act and E scaled alike",
                    inputs("ET_c", tv(r(etc), "mm"), "available", tv(r(supply), "mm")), List.of(), r(supply), "mm");
            etc = supply;
        }
        double w = supply - etc;
        c.put("w", w);
        c.step("water_before_drainage", "W = M_open + R_eff + I_applied - ET_c", inputs("M_open", tv(r(c.get("open")), "mm"),
                "R_eff", tv(r(c.get("rEff")), "mm"), "I_applied", tv(r(c.get("applied")), "mm"), "ET_c", tv(r(etc), "mm")),
                List.of(), r(w), "mm");
        double excess = Math.max(0, w - in.fieldCapacityMm());
        double d = Math.min(in.maxDailyDrainageMm(), excess);
        double surface = excess - d;
        c.put("d", d).put("surface", surface);
        c.step("drainage", "D = min(max_daily_drainage, max(0, W - FC))", inputs("W", tv(r(w), "mm"),
                "FC", tv(in.fieldCapacityMm(), "mm"), "max_daily_drainage", tv(in.maxDailyDrainageMm(), "mm")),
                List.of(), r(d), "mm");
        List<String> raised = new ArrayList<>();
        if (surface > 0) {
            raise(c, raised, SATURATION_RISK, AlertDraft.WARNING, "Soil full: " + r(surface)
                            + " mm could not drain and stays on or runs off the surface.",
                    Map.of("surfaceExcessMm", r(surface), "maxDailyDrainageMm", in.maxDailyDrainageMm()));
        }
        c.step("surface_excess", "surface_excess = max(0, W - FC) - D", inputs("excess", tv(r(excess), "mm"),
                "D", tv(r(d), "mm")), raised, r(surface), "mm");
    }

    // ------------------------------------------------------------------ 10 closing

    private void closing(CalculationContext c) {
        double m = Math.min(in.fieldCapacityMm(), Math.max(0, c.get("w") - c.get("d") - c.get("surface")));
        double threshold = in.fieldCapacityMm() - in.depletionFraction() * taw();
        boolean critical = m < in.wiltingPointMm() || c.get("ks") < in.ksCritical();
        boolean low = m < threshold;
        c.put("close", m).put("threshold", threshold);
        c.putText("status", critical ? WaterBalanceModule.CRITICAL : low ? WaterBalanceModule.STRESS : WaterBalanceModule.OK);

        Map<String, Object> det = new LinkedHashMap<>();
        det.put("closingMm", r(m));
        det.put("thresholdMm", r(threshold));
        det.put("wiltingPointMm", in.wiltingPointMm());
        det.put("ks", r(c.get("ks")));
        det.put("ksCritical", in.ksCritical());
        List<String> raised = new ArrayList<>();
        if (low) raise(c, raised, LOW_MOISTURE_WARN, AlertDraft.WARNING, "Soil water " + r(m)
                + " mm is below the stress threshold " + r(threshold) + " mm.", det);
        if (critical) raise(c, raised, CRITICAL_DEFICIT, AlertDraft.CRITICAL, "Critical water deficit: soil water " + r(m)
                + " mm, wilting point " + r(in.wiltingPointMm()) + " mm, Ks " + r(c.get("ks")) + ".", det);
        c.step("closing_moisture", "M_close = max(0, W - D - surface_excess)", inputs("W", tv(r(c.get("w")), "mm"),
                "D", tv(r(c.get("d")), "mm"), "surface_excess", tv(r(c.get("surface")), "mm"),
                "threshold", tv(r(threshold), "mm"), "WP", tv(in.wiltingPointMm(), "mm")), raised, r(m), "mm");
        closeSurface(c);
    }

    private void closeSurface(CalculationContext c) {
        if (!dualKc()) {
            c.skipV2("surface_depletion_close", "single_kc: De is not tracked");
            return;
        }
        if (wettedClose() != null) c.put("fwClose", wettedClose());
        if (in.tewMm() == null) {
            c.skipV2("surface_depletion_close", "TEW unknown for the soil");
            return;
        }
        // f_w unknown: depth over the whole area is a lower bound of the wetting (f_w <= 1)
        double fw = wetted() == null ? 1 : wetted();
        double wetting = c.get("rEff") + c.get("applied") / fw;
        double tew = in.tewMm();
        if (c.flags().containsKey("keFallback")) {
            if (wetting < tew) {
                c.skipV2("surface_depletion_close", "De unknown and wetting " + r(wetting) + " mm < TEW " + r(tew) + " mm");
                return;
            }
            c.put("deClose", 0);
            c.step("surface_depletion_close", "De = 0 after a wetting >= TEW", inputs("wetting", tv(r(wetting), "mm"),
                    "TEW", tv(tew, "mm")), List.of(), 0, "mm");
            return;
        }
        double few = c.get("few"), e = c.get("et0") * c.get("ke") * (c.has("eShare") ? c.get("eShare") : 1);
        double evap = few > 0 ? e / few : 0;  // few = 0 -> Ke = 0: nothing evaporates from exposed soil
        double de = Math.min(tew, Math.max(0, in.surfaceDepletionOpenMm() - wetting) + evap);
        c.put("deClose", de);
        c.step("surface_depletion_close", "FAO-56 eq. 77: De = min(TEW, max(0, De_open - R_eff - I_applied/f_w) + E/few)",
                inputs("De_open", tv(in.surfaceDepletionOpenMm(), "mm"), "R_eff", tv(r(c.get("rEff")), "mm"),
                        "I_applied", tv(r(c.get("applied")), "mm"), "f_w", tv(fw, "-"), "E", tv(r(e), "mm"),
                        "few", tv(r(few), "-"), "TEW", tv(tew, "mm")), List.of(), r(de), "mm");
    }

    // ------------------------------------------------------------------ 11 recommendation (for tomorrow)

    private void recommendation(CalculationContext c) {
        if (in.irrigationCutoff()) {
            c.put("rec", 0);
            c.step("recommendation", "0 at a stage with irrigation cutoff", Map.of(), List.of(), 0, "mm",
                    "advisory only; no actuator is commanded");
            return;
        }
        double target = in.wiltingPointMm() + in.targetFraction() * taw();
        double projected = c.get("close");
        Double fc = known(in.et0Forecast());
        if (fc == null) {
            c.skipV2("projected_moisture", "no forecast ET0 for tomorrow");
        } else {
            projected -= fc * in.kc();
            c.step("projected_moisture", "M_close - ET0_fc * Kc", inputs("M_close", tv(r(c.get("close")), "mm"),
                    "ET0_fc", new TraceValue(fc, "mm", in.et0Forecast().source(), in.et0Forecast().quality()),
                    "Kc", tv(in.kc(), "-")), List.of(), r(projected), "mm");
        }
        double deficit = Math.max(0, target - projected);
        c.step("deficit", "Deficit = max(0, WP + target_fraction * TAW - M)", inputs("WP", tv(in.wiltingPointMm(), "mm"),
                "target_fraction", tv(in.targetFraction(), "-"), "TAW", tv(r(taw()), "mm"), "M", tv(r(projected), "mm")),
                List.of(), r(deficit), "mm");
        double lr = leaching(c);
        double rec = deficit / (1 - lr);
        c.put("rec", rec);
        c.step("recommendation", "I_rec = Deficit / (1 - LR)", inputs("Deficit", tv(r(deficit), "mm"),
                "LR", tv(r(lr), "-")), List.of(), r(rec), "mm", "advisory only; no actuator is commanded");
        for (Line l : in.lines()) {
            double flow = l.flowLMin(); // the zone runs alone: nobody knows yet what else will run tomorrow
            if (flow <= 0) continue;
            double minutes = rec * in.areaM2() / (flow * in.irrigationEfficiency());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("lineId", l.id().toString());
            row.put("lineCode", l.code());
            row.put("flowLMin", r(flow));
            row.put("durationMin", r(minutes));
            row.put("assumes", "zone_runs_alone");
            recommendations.add(row);
            c.step("duration[" + l.code() + "]", "minutes = I_rec * Area / (line_flow * eta)", inputs(
                    "I_rec", tv(r(rec), "mm"), "Area", tv(in.areaM2(), "m²"), "line_flow", tv(l.flowLMin(), "L/min"),
                    "eta", tv(in.irrigationEfficiency(), "-")), List.of(), r(minutes), "min",
                    "with the full line flow; it takes longer while other zones run on the line");
        }
    }

    private double leaching(CalculationContext c) {
        if (in.waterEcDsM() == null || in.ecThresholdDsM() == null) {
            c.skipV2("leaching_requirement", "no irrigation water EC or no crop EC_e threshold");
            return 0;
        }
        OptionalDouble possible = SalinityModule.leachingRequirement(in.waterEcDsM(), in.ecThresholdDsM());
        if (possible.isEmpty()) {
            c.flag("leachingNotPossible", true);
            c.skipV2("leaching_requirement", "irrigation water is too saline for this crop (LR >= 1)");
            return 0;
        }
        double lr = possible.getAsDouble();
        c.put("lr", lr);
        c.step("leaching_requirement", "LR = EC_w / (5 * EC_e_threshold - EC_w)", inputs("EC_w",
                tv(in.waterEcDsM(), "dS/m"), "EC_e_threshold", tv(in.ecThresholdDsM(), "dS/m")), List.of(), r(lr), "-");
        return lr;
    }

    // ------------------------------------------------------------------ 12 sensor

    private void sensor(CalculationContext c) {
        Double now = known(in.sensor()), before = known(in.sensorPrevious());
        if (now == null) {
            c.skipV2("sensor_residual", "no end-of-day soil moisture");
            return;
        }
        double m = c.get("close");
        c.put("delta", now - m);
        c.step("sensor_residual", "M_measured - M_close", inputs("M_measured", new TraceValue(now, "mm",
                in.sensor().source(), in.sensor().quality()), "M_close", tv(r(m), "mm")), List.of(), r(now - m), "mm");
        if (before == null) {
            c.skipV2("moisture_drop", "no end-of-day soil moisture for the previous day");
            return;
        }
        if (!Objects.equals(in.sensor().source(), in.sensorPrevious().source())) {
            c.skipV2("moisture_drop", "the two days come from different sources: an offset is not a drop");
            return;
        }
        double excess = (before - now) - (c.get("open") - m);
        c.put("dropExcess", excess);
        List<String> raised = new ArrayList<>();
        if (excess > in.dropToleranceMm()) {
            raise(c, raised, MOISTURE_DROP_ANOMALY, AlertDraft.WARNING, "Soil moisture fell " + r(excess)
                            + " mm more than the water balance explains: check for a leak path or a sensor fault.",
                    Map.of("sensorDropMm", r(before - now), "modelDropMm", r(c.get("open") - m), "excessMm", r(excess),
                            "toleranceMm", in.dropToleranceMm()));
        }
        c.step("moisture_drop", "(sensor_prev - sensor) - (M_open - M_close)", inputs("sensor_prev", tv(before, "mm"),
                "sensor", tv(now, "mm"), "M_open", tv(r(c.get("open")), "mm"), "M_close", tv(r(m), "mm"),
                "drop_tolerance", tv(in.dropToleranceMm(), "mm")), raised, r(excess), "mm");
    }

    // ------------------------------------------------------------------ 13 hydraulics

    private void hydraulic(CalculationContext c) {
        if (in.meteredVolumeL() == null) {
            c.skipV2("hydraulic_check", "no zone meter volume");
        } else if (in.deferredToLine()) {
            c.skipV2("hydraulic_check", "deferred to hydraulics.line, which judges the line(s) used today");
        } else if (in.expectedVolumeL() == null || in.expectedVolumeL() <= 0) {
            c.skipV2("hydraulic_check", "no logged irrigation minutes to compare the zone meter with");
        } else {
            double byLine = in.lineCoveredVolumeL() == null ? 0 : in.lineCoveredVolumeL();
            // the whole day is compared: a small rest would only show the tolerance of the two meters
            double metered = in.meteredVolumeL(), expected = byLine + in.expectedVolumeL(), q = metered / expected;
            if (in.faultyLineVolumeL() != null && in.faultyLineVolumeL() > 0 && q >= in.qLow()) {
                // too little water even without the faulty line is a clog elsewhere; anything else proves nothing
                c.skipV2("hydraulic_check", "another line of the zone has a fault: how much of the metered volume it gave is unknown");
                return;
            }
            c.put("q", q);
            List<String> raised = new ArrayList<>();
            if (q < in.qLow() || q > in.qHigh()) {
                raise(c, raised, SUSPECT_CLOG_OR_LEAK, AlertDraft.WARNING, "Zone meter shows " + r(q * 100)
                                + "% of the expected volume: suspect a " + (q < in.qLow() ? "clog" : "leak") + ".",
                        Map.of("meteredL", r(metered), "expectedL", r(expected), "qRatio", r(q)));
            }
            c.step("hydraulic_check", "Q_ratio = metered / (judged_by_line + line_flow * running_share * minutes)",
                    inputs("metered", tv(r(metered), "L"), "judged_by_line", tv(r(byLine), "L"),
                    "expected_rest", tv(r(in.expectedVolumeL()), "L"),
                    "q_low", tv(in.qLow(), "-"), "q_high", tv(in.qHigh(), "-")), raised, r(q), "-");
        }
    }

    // ------------------------------------------------------------------ result

    /** Same shape as version 1 (status, closing, outputs, flags, completeness) with added output keys. */
    public Result resultOf(CalculationContext c) {
        boolean ok = !c.isHalted();
        Map<String, Object> out = new LinkedHashMap<>();
        // names shared with version 1
        put(out, "etcMm", c, "etc");
        put(out, "effectiveRainMm", c, "rEff");
        put(out, "rainRunoffMm", c, "rainRunoff");
        put(out, "drainageMm", c, "d");
        put(out, "surplusRunoffMm", c, "surface");
        if (c.has("surface")) out.put("totalRunoffMm", r(c.get("rainRunoff") + c.get("surface")));
        put(out, "thresholdMm", c, "threshold");
        put(out, "recommendedIrrigationMm", c, "rec");
        // added by version 2
        put(out, "et0Mm", c, "et0");
        put(out, "heatMultiplier", c, "hm");
        put(out, "ks", c, "ks");
        put(out, "ke", c, "ke");
        put(out, "tActMm", c, "tAct");
        put(out, "tPotMm", c, "tPot");
        put(out, "interceptionMm", c, "ic");
        put(out, "surfaceDepletionCloseMm", c, "deClose");
        put(out, "surfaceWettedFraction", c, "fwClose");
        put(out, "leachingRequirement", c, "lr");
        if (ok) {
            out.put("recommendationForDate", in.calcDate().plusDays(1).toString());
            out.put("recommendations", List.copyOf(recommendations));
            if (known(in.sensor()) != null) out.put("sensorMoistureMm", r(known(in.sensor())));
        }
        put(out, "moistureDeltaVsSensorMm", c, "delta");
        put(out, "moistureDropExcessMm", c, "dropExcess");
        put(out, "qRatio", c, "q");

        Map<String, Object> flags = new LinkedHashMap<>(c.flags());
        flags.put("irrigationCutoff", in.irrigationCutoff());
        flags.put("stage", in.stage());
        if (ok) flags.put("waterStatus", c.text("status"));
        flags.put("alertCodes", c.alerts().stream().map(AlertDraft::code).distinct().toList());

        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", ok);
        completeness.put("missing", c.flags().getOrDefault("missingInputs", List.of()));
        completeness.put("optionalMissing", c.flags().getOrDefault("optionalMissing", List.of()));
        completeness.put("nonMeasured", c.flags().getOrDefault("inputQuality", Map.of()));
        if (ok) completeness.put("resultQuality", estimated(c) ? "estimated" : "measured");

        return new Result(ok ? WaterBalanceModule.ACCEPTED : WaterBalanceModule.INCOMPLETE,
                in.openingMm() == null ? null : r(in.openingMm()), ok ? r(c.get("close")) : null,
                ok ? c.text("status") : null,
                in.plannedIrrigationMm() == null ? null : r(in.plannedIrrigationMm()),
                c.has("actual") ? r(c.get("actual")) : null, c.has("applied") ? r(c.get("applied")) : null,
                out, flags, completeness);
    }

    /** De at the end of the day, null when unknown or when the run is incomplete. */
    public Double surfaceDepletionCloseMm(CalculationContext c) {
        return !c.isHalted() && c.has("deClose") ? r(c.get("deClose")) : null;
    }

    /** f_w of the last wetting up to the end of the day, null when unknown, single_kc or incomplete. */
    public Double surfaceWettedFraction(CalculationContext c) {
        return !c.isHalted() && c.has("fwClose") ? r(c.get("fwClose")) : null;
    }

    /**
     * Codes this run could not decide because their input was missing. Not firing proves nothing for them, so a live
     * alert with such a code must not be auto-resolved by this run.
     */
    public Set<String> undecidedCodes(CalculationContext c) {
        Set<String> s = new HashSet<>();
        if (!c.has("tmax") || in.heatThresholdC() == null) s.add(HEAT_STRESS);
        if (!c.has("dropExcess")) s.add(MOISTURE_DROP_ANOMALY);
        if (!c.has("q")) s.add(SUSPECT_CLOG_OR_LEAK);
        if (meterDown()) s.add("IRRIGATION_AFTER_CUTOFF");
        return s;
    }

    private boolean estimated(CalculationContext c) {
        return c.flags().containsKey("et0Hargreaves") || c.flags().containsKey("keFallback")
                || c.flags().containsKey("singleKc") || guessed(in.rainfall()) || guessed(in.et0());
    }

    private static boolean guessed(Reading rd) {
        return known(rd) != null && ("estimated".equals(rd.quality()) || "carried_forward".equals(rd.quality()));
    }

    // ------------------------------------------------------------------ helpers

    private static Double known(Reading rd) {
        return rd == null ? null : rd.known();
    }

    private static void put(Map<String, Object> out, String name, CalculationContext c, String key) {
        if (c.has(key)) out.put(name, r(c.get(key)));
    }

    private static void raise(CalculationContext c, List<String> raised, String code, String severity, String message,
                              Map<String, Object> details) {
        c.alert(new AlertDraft(code, severity, message, details));
        raised.add(code);
    }

    private static TraceValue tv(Number v, String unit) {
        return new TraceValue(v == null ? null : v.doubleValue(), unit, null, null);
    }

    /** name, value, name, value ... in trace order. */
    private static Map<String, TraceValue> inputs(Object... pairs) {
        Map<String, TraceValue> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) m.put((String) pairs[i], (TraceValue) pairs[i + 1]);
        return m;
    }

    private static FormulaStep step(String name, Consumer<CalculationContext> body) {
        return new FormulaStep() {
            public String name() { return name; }
            public void apply(CalculationContext ctx) { body.accept(ctx); }
        };
    }
}
