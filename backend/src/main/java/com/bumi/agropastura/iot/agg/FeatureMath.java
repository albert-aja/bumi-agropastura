package com.bumi.agropastura.iot.agg;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Pure aggregation of one channel's samples over one period. Missing stays missing: a period whose completeness is
 * below the threshold (or that expects no samples) gets quality {@code missing} and every value field null, never 0.
 */
public final class FeatureMath {

    private FeatureMath() {}

    /** One raw reading; {@code value == null} is a missing sample. */
    public record Sample(long readingId, UUID deviceId, Instant ts, Double value) {}

    /** Channel definition from the device type: which aggregations to fill, and the time_above threshold. */
    public record ChannelSpec(String channel, String unit, Set<String> agg, Double threshold, int sampleIntervalS) {}

    /** Aggregated values; null fields are either not requested by {@code agg} or unknown (quality missing). */
    public record FeatureValues(Double min, Double max, Double mean, Double sum, Double timeAboveMin, int sampleCount,
                                double expectedCount, double completeness, String quality) {}

    public static FeatureValues compute(List<Sample> samples, ChannelSpec spec, double expectedCount,
                                        double minCompleteness) {
        int usable = 0;
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY, sum = 0;
        int above = 0;
        for (Sample s : samples) {
            Double v = s.value();
            if (v == null || v.isNaN() || v.isInfinite()) continue;
            usable++;
            min = Math.min(min, v);
            max = Math.max(max, v);
            sum += v;
            if (spec.threshold() != null && v > spec.threshold()) above++;
        }
        if (expectedCount <= 0) {
            return new FeatureValues(null, null, null, null, null, usable, Math.max(0, expectedCount), 0.0, "missing");
        }
        double completeness = Math.min(1.0, usable / expectedCount);
        if (usable == 0 || completeness < minCompleteness) {
            return new FeatureValues(null, null, null, null, null, usable, expectedCount, completeness, "missing");
        }
        Set<String> agg = spec.agg();
        return new FeatureValues(
                agg.contains("min") ? min : null,
                agg.contains("max") ? max : null,
                agg.contains("mean") ? sum / usable : null,
                agg.contains("sum") ? sum : null,
                agg.contains("time_above") && spec.threshold() != null
                        ? above * (double) spec.sampleIntervalS() / 60.0 : null,
                usable, expectedCount, completeness, "measured");
    }
}
