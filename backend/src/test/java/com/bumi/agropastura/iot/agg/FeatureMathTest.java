package com.bumi.agropastura.iot.agg;

import com.bumi.agropastura.iot.agg.FeatureMath.ChannelSpec;
import com.bumi.agropastura.iot.agg.FeatureMath.FeatureValues;
import com.bumi.agropastura.iot.agg.FeatureMath.Sample;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FeatureMathTest {

    static final UUID DEV = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    static final Instant H = Instant.parse("2026-03-01T00:00:00Z");
    static final Set<String> MIN_MAX_MEAN = Set.of("min", "max", "mean");

    /** Samples every 300 s starting at H with the given values (null = missing sample). */
    static List<Sample> samples(Double... values) {
        List<Sample> out = new ArrayList<>();
        for (int i = 0; i < values.length; i++) out.add(new Sample(i + 1, DEV, H.plusSeconds(300L * i), values[i]));
        return out;
    }

    static ChannelSpec spec(Set<String> agg, Double threshold) {
        return new ChannelSpec("temp_c", "°C", agg, threshold, 300);
    }

    @Test
    void fullHour_measured() {
        FeatureValues v = FeatureMath.compute(samples(10d, 11d, 12d, 13d, 14d, 15d, 16d, 17d, 18d, 19d, 20d, 21d),
                spec(MIN_MAX_MEAN, null), 12, 0.8);
        assertEquals("measured", v.quality());
        assertEquals(10.0, v.min());
        assertEquals(21.0, v.max());
        assertEquals(15.5, v.mean());
        assertNull(v.sum());
        assertNull(v.timeAboveMin());
        assertEquals(1.0, v.completeness());
        assertEquals(12, v.sampleCount());
        assertEquals(12.0, v.expectedCount());
    }

    @Test
    void sparseHour_isMissing_notZero() {
        FeatureValues v = FeatureMath.compute(samples(10d, 11d, 12d, 13d, 14d, 15d, 16d, 17d, 18d),
                spec(MIN_MAX_MEAN, null), 12, 0.8);
        assertEquals("missing", v.quality());
        assertEquals(0.75, v.completeness());
        assertNull(v.mean());
        assertNull(v.min());
        assertNull(v.max());
        assertNull(v.sum());
        assertNull(v.timeAboveMin());
    }

    @Test
    void sumOnlyWhenRequested() {
        FeatureValues v = FeatureMath.compute(samples(1d, 0d, 2d, 0d, 0d, 0.5, 0d, 0d, 0d, 0d, 0d, 1.5),
                new ChannelSpec("rain_mm", "mm", Set.of("sum"), null, 300), 12, 0.8);
        assertEquals("measured", v.quality());
        assertNull(v.min());
        assertNull(v.max());
        assertNull(v.mean());
        assertNull(v.timeAboveMin());
        assertEquals(5.0, v.sum());
    }

    @Test
    void timeAboveThreshold() {
        FeatureValues v = FeatureMath.compute(samples(10d, 60d, 20d, 70d, 50d, 30d, 80d, 40d, 90d, 0d, 10d, 20d),
                spec(Set.of("mean", "time_above"), 50d), 12, 0.8);
        assertEquals("measured", v.quality());
        assertEquals(20.0, v.timeAboveMin());   // 60, 70, 80, 90 are above 50 (50 itself is not)
        assertNotNull(v.mean());
        assertNull(v.min());
    }

    @Test
    void missingSamplesLowerCompleteness() {
        FeatureValues v = FeatureMath.compute(samples(10d, null, 12d, 13d, null, 15d, 16d, 17d, null, 19d, 20d, 21d),
                spec(MIN_MAX_MEAN, null), 12, 0.8);
        assertEquals(0.75, v.completeness());
        assertEquals("missing", v.quality());
        assertEquals(9, v.sampleCount());
        assertNull(v.mean());
    }

    @Test
    void noExpectedSamples_isMissing() {
        FeatureValues v = FeatureMath.compute(samples(10d), spec(MIN_MAX_MEAN, null), 0, 0.8);
        assertEquals("missing", v.quality());
        assertNull(v.mean());
        assertFalse(Double.isNaN(v.completeness()) || Double.isInfinite(v.completeness()));
    }

    @Test
    void silent_isMissing_completenessZero() {
        FeatureValues v = FeatureMath.compute(List.of(), spec(MIN_MAX_MEAN, null), 12, 0.8);
        assertEquals("missing", v.quality());
        assertEquals(0.0, v.completeness());
        assertEquals(0, v.sampleCount());
        assertNull(v.min());
    }

    @Test
    void completenessIsCappedAtOne() {
        FeatureValues v = FeatureMath.compute(samples(1d, 2d, 3d), spec(MIN_MAX_MEAN, null), 2, 0.8);
        assertEquals(1.0, v.completeness());
        assertEquals("measured", v.quality());
    }

    @Test
    void timeAboveWithoutThreshold_isNull() {
        FeatureValues v = FeatureMath.compute(samples(10d, 60d), spec(Set.of("time_above"), null), 2, 0.8);
        assertEquals("measured", v.quality());
        assertNull(v.timeAboveMin());
    }
}
