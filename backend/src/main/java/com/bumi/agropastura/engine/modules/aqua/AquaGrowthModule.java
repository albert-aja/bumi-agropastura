package com.bumi.agropastura.engine.modules.aqua;

import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.engine.trace.TraceValue;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * aqua.growth@1: daily biomass estimate and advisory feed amount for one aquaculture cohort.
 * Estimates are strictly advisory and never enter Task 6 FCR.
 * Missing inputs stay null with explicit reasons — never guessed, zero-coerced, NaN or Infinity.
 */
public class AquaGrowthModule extends TelemetryModule {

    public static final String KEY = "aqua.growth";
    public static final String SUBJECT = "aqua_cohort";
    public static final int DEFAULT_MAX_SAMPLE_AGE_DAYS = 30;

    public record WeightBand(double minG, Double maxG, double feedPctBwDay, double dailyGrowthPct) {
        public boolean matches(double weightG) {
            return weightG >= minG && (maxG == null || weightG < maxG);
        }
    }

    public record GrowthConfig(int maxSampleAgeDays, Map<String, List<WeightBand>> profiles) {
        @SuppressWarnings("unchecked")
        public static GrowthConfig from(Map<String, Object> c) {
            int maxAge = c.get("max_sample_age_days") instanceof Number n
                    ? n.intValue()
                    : DEFAULT_MAX_SAMPLE_AGE_DAYS;
            Map<String, List<WeightBand>> profiles = new LinkedHashMap<>();
            if (c.get("profiles") instanceof Map<?, ?> rawProfiles) {
                for (Map.Entry<?, ?> entry : rawProfiles.entrySet()) {
                    String code = String.valueOf(entry.getKey());
                    List<WeightBand> bands = new ArrayList<>();
                    if (entry.getValue() instanceof List<?> rawList) {
                        for (Object item : rawList) {
                            if (item instanceof Map<?, ?> rawBand) {
                                Map<String, Object> m = (Map<String, Object>) rawBand;
                                double minG = ((Number) m.get("min_g")).doubleValue();
                                Double maxG = m.get("max_g") instanceof Number mx ? mx.doubleValue() : null;
                                double feedPct = ((Number) m.get("feed_pct_bw_day")).doubleValue();
                                double growthPct = ((Number) m.get("daily_growth_pct")).doubleValue();
                                bands.add(new WeightBand(minG, maxG, feedPct, growthPct));
                            }
                        }
                    }
                    profiles.put(code, List.copyOf(bands));
                }
            }
            return new GrowthConfig(maxAge, Map.copyOf(profiles));
        }

        public List<WeightBand> bandsFor(String profileCode) {
            return profileCode == null ? List.of() : profiles.getOrDefault(profileCode, List.of());
        }
    }

    public record GrowthInput(
            String profileCode,
            boolean usesFeed,
            LocalDate asOfDate,
            LocalDate sampledOn,
            BigDecimal sampleAvgWeightG,
            Long aliveCount,
            boolean waterUnsafe,
            BigDecimal availableFeedKg,
            boolean inventoryEnabled,
            GrowthConfig config) {}

    public record GrowthOutput(
            BigDecimal estimatedAvgWeightG,
            BigDecimal estimatedBiomassKg,
            BigDecimal feedAdviceKg,
            BigDecimal feedStockDays,
            List<String> missing) {}

    private final GrowthInput in;
    private GrowthOutput out;

    public AquaGrowthModule(GrowthInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    /** Pure computation exposed for direct unit tests and service reuse. */
    public static GrowthOutput compute(GrowthInput in) {
        List<String> missing = new ArrayList<>();
        if (!in.usesFeed()) {
            return new GrowthOutput(null, null, null, null, List.of());
        }
        List<WeightBand> bands = in.config().bandsFor(in.profileCode());
        if (bands.isEmpty()) {
            missing.add("no_config");
            return new GrowthOutput(null, null, null, null, List.copyOf(missing));
        }
        if (in.sampledOn() == null || in.sampleAvgWeightG() == null) {
            missing.add("no_sample");
            return new GrowthOutput(null, null, null, null, List.copyOf(missing));
        }
        long ageDays = ChronoUnit.DAYS.between(in.sampledOn(), in.asOfDate());
        if (ageDays > in.config().maxSampleAgeDays()) {
            missing.add("no_recent_sample");
            return new GrowthOutput(null, null, null, null, List.copyOf(missing));
        }
        long growDays = Math.max(0L, ageDays);
        double sampleG = in.sampleAvgWeightG().doubleValue();
        WeightBand sampleBand = findBand(bands, sampleG);
        if (sampleBand == null) {
            missing.add("no_config");
            return new GrowthOutput(null, null, null, null, List.copyOf(missing));
        }

        double estWeight = sampleG * Math.pow(1.0 + sampleBand.dailyGrowthPct() / 100.0, growDays);
        BigDecimal estWeightG = BigDecimal.valueOf(estWeight).setScale(2, RoundingMode.HALF_UP);

        BigDecimal estBiomassKg = null;
        if (in.aliveCount() == null) {
            missing.add("count_incomplete");
        } else {
            estBiomassKg = BigDecimal.valueOf(in.aliveCount())
                    .multiply(BigDecimal.valueOf(estWeight))
                    .divide(BigDecimal.valueOf(1000), 2, RoundingMode.HALF_UP);
        }

        BigDecimal feedAdviceKg = null;
        if (in.waterUnsafe()) {
            missing.add("check_water_first");
        } else if (estBiomassKg != null) {
            WeightBand adviceBand = findBand(bands, estWeight);
            if (adviceBand == null) {
                missing.add("no_config");
            } else {
                feedAdviceKg = estBiomassKg
                        .multiply(BigDecimal.valueOf(adviceBand.feedPctBwDay()))
                        .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
            }
        }

        BigDecimal feedStockDays = null;
        if (in.inventoryEnabled() && in.availableFeedKg() != null
                && feedAdviceKg != null && feedAdviceKg.signum() > 0) {
            feedStockDays = in.availableFeedKg().divide(feedAdviceKg, 1, RoundingMode.HALF_UP);
        }

        return new GrowthOutput(estWeightG, estBiomassKg, feedAdviceKg, feedStockDays, List.copyOf(missing));
    }

    private static WeightBand findBand(List<WeightBand> bands, double weightG) {
        for (WeightBand b : bands) {
            if (b.matches(weightG)) return b;
        }
        return null;
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(step("growth_estimate", ctx -> {
            out = compute(in);
            if (out.estimatedAvgWeightG() != null) ctx.put("estimatedAvgWeightG", out.estimatedAvgWeightG().doubleValue());
            if (out.estimatedBiomassKg() != null) ctx.put("estimatedBiomassKg", out.estimatedBiomassKg().doubleValue());
            if (out.feedAdviceKg() != null) ctx.put("feedAdviceKg", out.feedAdviceKg().doubleValue());
            if (out.feedStockDays() != null) ctx.put("feedStockDays", out.feedStockDays().doubleValue());
            Map<String, TraceValue> inputs = new LinkedHashMap<>();
            if (in.sampleAvgWeightG() != null) inputs.put("sampleAvgWeightG", TraceValue.of(in.sampleAvgWeightG().doubleValue(), "g"));
            if (in.aliveCount() != null) inputs.put("aliveCount", TraceValue.of(in.aliveCount(), "head"));
            if (in.availableFeedKg() != null) inputs.put("availableFeedKg", TraceValue.of(in.availableFeedKg().doubleValue(), "kg"));
            ctx.step("growth_estimate",
                    "sample_avg_weight_g * (1 + daily_growth_pct / 100)^days",
                    inputs,
                    out.missing(),
                    out.estimatedAvgWeightG() == null ? null : out.estimatedAvgWeightG().doubleValue(),
                    "g");
        }));
    }

    @Override
    public TelemetryResult resultOf(CalculationContext ctx) {
        GrowthOutput result = out != null ? out : compute(in);
        Map<String, Object> outputs = new LinkedHashMap<>();
        outputs.put("estimatedAvgWeightG", result.estimatedAvgWeightG());
        outputs.put("estimatedBiomassKg", result.estimatedBiomassKg());
        outputs.put("feedAdviceKg", result.feedAdviceKg());
        outputs.put("feedStockDays", result.feedStockDays());
        outputs.put("estimate", true);
        outputs.put("missing", result.missing());

        Map<String, Object> flags = new LinkedHashMap<>();
        flags.put("waterUnsafe", in.waterUnsafe());
        flags.put("usesFeed", in.usesFeed());

        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("missing", result.missing());
        completeness.put("complete", result.missing().isEmpty());

        String acceptance = result.missing().isEmpty() ? TelemetryResult.ACCEPTED : TelemetryResult.INCOMPLETE;
        return new TelemetryResult(acceptance, outputs, flags, completeness, Set.of());
    }
}
