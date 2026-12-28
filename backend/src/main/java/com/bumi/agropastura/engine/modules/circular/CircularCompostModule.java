package com.bumi.agropastura.engine.modules.circular;

import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.modules.flora.NutrientUnitConverter;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.engine.trace.TraceValue;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * circular.compost@1: scientific compost nutrient, C:N, moisture & thermophilic QA balance.
 * Boundary rule: advisory only for a fertilizer_batch; NEVER posts a second nutrient credit
 * to blocks/zones (avoiding double-counting with flora.npk@1). Pure engine: zero DB/clock/network.
 */
public class CircularCompostModule extends TelemetryModule {

    public static final String KEY = "circular.compost";
    public static final String SUBJECT = "fertilizer_batch";

    public static final String FLAG_CN_IMBALANCE = "COMPOST_CN_IMBALANCE";
    public static final String FLAG_THERMOPHILIC_SHORT = "COMPOST_THERMOPHILIC_SHORT";
    public static final String FLAG_MANURE_ESTIMATED = "MANURE_NUTRIENT_ESTIMATED";
    public static final String FLAG_MOISTURE_OUT_OF_BAND = "COMPOST_MOISTURE_OUT_OF_BAND";

    public record FeedstockDefault(double nPct, double pPct, double kPct, Double cnRatio) {}

    public record BomFeedLine(
            String lineId,
            String sourceKind,
            String feedstockType,
            Double massKg,
            Double nPct,
            Double pPct,
            Double kPct,
            String pkBasis,
            Double cnRatio,
            Double moisturePct) {}

    public record QaSample(LocalDate loggedOn, Double temperatureC, Double moisturePct, Double cnRatio) {}

    public record CompostInput(
            double volatilizationNLossFraction,
            double thermophilicMinTempC,
            int thermophilicMinDays,
            double cnTargetMin,
            double cnTargetMax,
            double moistureMinPct,
            double moistureMaxPct,
            double nFieldVolatilizationLoss,
            Map<String, FeedstockDefault> feedstockDefaults,
            List<BomFeedLine> bomLines,
            List<QaSample> qaLogs) {}

    public record CompostOutput(
            BigDecimal totalMassKg,
            BigDecimal inputNKg,
            BigDecimal inputPKg,
            BigDecimal inputKKg,
            BigDecimal curedNKg,
            BigDecimal curedPKg,
            BigDecimal curedKKg,
            BigDecimal estNPct,
            BigDecimal estPPct,
            BigDecimal estKPct,
            BigDecimal nOrgAfterFieldLossKg,
            BigDecimal blendedCnRatio,
            BigDecimal meanMoisturePct,
            int thermophilicDays,
            boolean thermophilicOk,
            boolean estimated,
            List<String> flags,
            List<String> missing,
            boolean incomplete) {}

    private final CompostInput in;
    private CompostOutput out;

    public CircularCompostModule(CompostInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    public static CompostOutput compute(CompostInput in) {
        List<String> missing = new ArrayList<>();
        Set<String> flags = new HashSet<>();
        boolean estimated = false;

        if (in.bomLines() == null || in.bomLines().isEmpty()) {
            return new CompostOutput(null, null, null, null, null, null, null, null, null, null,
                    null, null, null, 0, false, false, List.of(), List.of("bom_lines"), true);
        }

        Map<String, FeedstockDefault> defaults = in.feedstockDefaults() == null ? Map.of() : in.feedstockDefaults();
        double totalMass = 0.0;
        double nIn = 0.0, pIn = 0.0, kIn = 0.0;
        double cnWeightedSum = 0.0, cnMass = 0.0;
        double moistSum = 0.0;
        int moistCount = 0;

        for (BomFeedLine l : in.bomLines()) {
            if (l.massKg() == null || l.massKg() <= 0) {
                missing.add("bom_line_mass_kg");
                continue;
            }
            double mass = l.massKg();
            totalMass += mass;

            FeedstockDefault def = l.feedstockType() == null ? null : defaults.get(l.feedstockType());
            Double nPct = l.nPct();
            Double pPct = l.pPct();
            Double kPct = l.kPct();
            String basis = (l.pkBasis() == null || l.pkBasis().isBlank()) ? NutrientUnitConverter.ELEMENT : l.pkBasis();

            if (nPct == null || pPct == null || kPct == null) {
                if (def != null) {
                    if (nPct == null) nPct = def.nPct();
                    if (pPct == null) pPct = def.pPct();
                    if (kPct == null) kPct = def.kPct();
                    basis = NutrientUnitConverter.ELEMENT;
                    estimated = true;
                    flags.add(FLAG_MANURE_ESTIMATED);
                } else {
                    missing.add("bom_line_npk");
                    continue;
                }
            }

            double elemP = NutrientUnitConverter.elementalP(pPct, basis);
            double elemK = NutrientUnitConverter.elementalK(kPct, basis);
            nIn += mass * (nPct / 100.0);
            pIn += mass * (elemP / 100.0);
            kIn += mass * (elemK / 100.0);

            Double cn = l.cnRatio();
            if (cn == null && def != null && def.cnRatio() != null) {
                cn = def.cnRatio();
                estimated = true;
                flags.add(FLAG_MANURE_ESTIMATED);
            }
            if (cn != null && cn > 0) {
                cnWeightedSum += mass * cn;
                cnMass += mass;
            }
            if (l.moisturePct() != null) {
                moistSum += l.moisturePct();
                moistCount++;
            }
        }

        // QA log thermophilic check & moisture/CN fallback
        Set<LocalDate> hotDays = new HashSet<>();
        Double latestQaCn = null;
        if (in.qaLogs() != null) {
            for (QaSample s : in.qaLogs()) {
                if (s.loggedOn() != null && s.temperatureC() != null && s.temperatureC() >= in.thermophilicMinTempC()) {
                    hotDays.add(s.loggedOn());
                }
                if (s.moisturePct() != null) {
                    moistSum += s.moisturePct();
                    moistCount++;
                }
                if (s.cnRatio() != null && s.cnRatio() > 0) {
                    latestQaCn = s.cnRatio();
                }
            }
        }

        int thermophilicDays = hotDays.size();
        boolean thermophilicOk = thermophilicDays >= in.thermophilicMinDays();
        if (!thermophilicOk) {
            flags.add(FLAG_THERMOPHILIC_SHORT);
        }

        BigDecimal blendedCn = null;
        if (cnMass > 0) {
            blendedCn = bd(cnWeightedSum / cnMass, 2);
        } else if (latestQaCn != null) {
            blendedCn = bd(latestQaCn, 2);
        } else {
            missing.add("cn_ratio");
        }
        if (blendedCn != null) {
            double cnVal = blendedCn.doubleValue();
            if (cnVal < in.cnTargetMin() || cnVal > in.cnTargetMax()) {
                flags.add(FLAG_CN_IMBALANCE);
            }
        }

        BigDecimal meanMoist = moistCount > 0 ? bd(moistSum / moistCount, 2) : null;
        if (meanMoist != null) {
            double m = meanMoist.doubleValue();
            if (m < in.moistureMinPct() || m > in.moistureMaxPct()) {
                flags.add(FLAG_MOISTURE_OUT_OF_BAND);
            }
        }

        if (!missing.isEmpty() || totalMass <= 0.0) {
            List<String> uniqMissing = missing.stream().distinct().toList();
            return new CompostOutput(
                    totalMass > 0 ? bd(totalMass, 3) : null,
                    null, null, null, null, null, null, null, null, null, null,
                    blendedCn, meanMoist, thermophilicDays, thermophilicOk, estimated,
                    flags.stream().sorted().toList(), uniqMissing, true);
        }

        double nLoss = Math.max(0.0, Math.min(1.0, in.volatilizationNLossFraction()));
        double nCured = nIn * (1.0 - nLoss);
        double fieldLoss = Math.max(0.0, Math.min(1.0, in.nFieldVolatilizationLoss()));
        double nAfterFieldLoss = nCured * (1.0 - fieldLoss);

        return new CompostOutput(
                bd(totalMass, 3),
                bd(nIn, 4), bd(pIn, 4), bd(kIn, 4),
                bd(nCured, 4), bd(pIn, 4), bd(kIn, 4),
                bd((nCured / totalMass) * 100.0, 4),
                bd((pIn / totalMass) * 100.0, 4),
                bd((kIn / totalMass) * 100.0, 4),
                bd(nAfterFieldLoss, 4),
                blendedCn, meanMoist,
                thermophilicDays, thermophilicOk, estimated,
                flags.stream().sorted().toList(), List.of(), false);
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(
                step("feedstock_npk", this::stepFeedstock),
                step("curing_balance", this::stepCuring),
                step("thermophilic_qa", this::stepQa));
    }

    private void stepFeedstock(CalculationContext c) {
        out = compute(in);
        if (out.incomplete()) {
            c.skipV2("feedstock_npk", "missing: " + String.join(", ", out.missing()));
            return;
        }
        c.step("feedstock_npk", "N_in = sum(mass * n_pct / 100); P/K converted to elemental",
                Map.of("total_mass_kg", TraceValue.of(out.totalMassKg().doubleValue(), "kg")),
                out.flags(), out.inputNKg().doubleValue(), "kg N");
    }

    private void stepCuring(CalculationContext c) {
        if (out.incomplete()) {
            c.skipV2("curing_balance", "incomplete feedstock inputs");
            return;
        }
        c.step("curing_balance", "N_cured = N_in * (1 - volatilization_n_loss_fraction); P/K conserved",
                Map.of("n_loss_fraction", TraceValue.of(in.volatilizationNLossFraction(), "-"),
                        "n_field_loss", TraceValue.of(in.nFieldVolatilizationLoss(), "-")),
                out.flags(), out.nOrgAfterFieldLossKg().doubleValue(), "kg N");
    }

    private void stepQa(CalculationContext c) {
        if (out.incomplete()) {
            c.skipV2("thermophilic_qa", "incomplete inputs");
            return;
        }
        c.step("thermophilic_qa", "distinct QA days >= thermophilic_min_temp_c",
                Map.of("min_temp_c", TraceValue.of(in.thermophilicMinTempC(), "degC"),
                        "min_days", TraceValue.of((double) in.thermophilicMinDays(), "d")),
                out.flags(), (double) out.thermophilicDays(), "d");
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        CompostOutput res = out != null ? out : compute(in);
        Map<String, Object> outputs = new LinkedHashMap<>();
        outputs.put("totalMassKg", res.totalMassKg());
        outputs.put("inputNKg", res.inputNKg());
        outputs.put("inputPKg", res.inputPKg());
        outputs.put("inputKKg", res.inputKKg());
        outputs.put("curedNKg", res.curedNKg());
        outputs.put("curedPKg", res.curedPKg());
        outputs.put("curedKKg", res.curedKKg());
        outputs.put("estNPct", res.estNPct());
        outputs.put("estPPct", res.estPPct());
        outputs.put("estKPct", res.estKPct());
        outputs.put("nOrgAfterFieldLossKg", res.nOrgAfterFieldLossKg());
        outputs.put("blendedCnRatio", res.blendedCnRatio());
        outputs.put("meanMoisturePct", res.meanMoisturePct());
        outputs.put("thermophilicDays", res.thermophilicDays());
        outputs.put("thermophilicOk", res.thermophilicOk());

        Map<String, Object> flags = new LinkedHashMap<>();
        flags.put("alertCodes", res.flags());

        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", !res.incomplete());
        completeness.put("missing", res.missing());
        completeness.put("resultQuality",
                res.incomplete() ? "incomplete" : (res.estimated() ? "estimated" : "measured"));

        return new TelemetryResult(
                res.incomplete() ? TelemetryResult.INCOMPLETE : TelemetryResult.ACCEPTED,
                outputs, flags, completeness, Set.of());
    }

    private static BigDecimal bd(double v, int scale) {
        return Double.isFinite(v) ? BigDecimal.valueOf(v).setScale(scale, RoundingMode.HALF_UP) : null;
    }
}
