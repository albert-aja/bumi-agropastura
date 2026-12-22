package com.bumi.agropastura.gis.satellite;

import com.bumi.agropastura.gis.satellite.VegetationIndexCalculator.BandPixel;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VegetationIndexCalculatorTest {

    @Test
    void compute_validPixels_matchesSentinel2FormulasAndAutoScalesDn() {
        // Float reflectance 0..1
        var rFloat = VegetationIndexCalculator.compute(List.of(
                new BandPixel(0.03, 0.07, 0.05, 0.40, 4)
        ));
        assertEquals("valid", rFloat.observationQuality());
        assertEquals(0.7778, rFloat.ndviMean().doubleValue(), 1e-4);
        assertEquals(-0.7021, rFloat.ndwiMean().doubleValue(), 1e-4);
        assertNotNull(rFloat.eviMean());
        assertNotNull(rFloat.suggestedFCover());

        // Integer DN 0..10000 produces identical indices
        var rDn = VegetationIndexCalculator.compute(List.of(
                new BandPixel(300, 700, 500, 4000, 4)
        ));
        assertEquals(rFloat.ndviMean(), rDn.ndviMean());
        assertEquals(rFloat.ndwiMean(), rDn.ndwiMean());
        assertEquals(rFloat.eviMean(), rDn.eviMean());
    }

    @Test
    void compute_cloudyPixels_emitsNullIndicesAndNeverSuggestsFCover() {
        var cloudy = VegetationIndexCalculator.compute(List.of(
                new BandPixel(0.55, 0.56, 0.57, 0.58, 9), // high prob cloud
                new BandPixel(0.50, 0.52, 0.53, 0.55, 8), // medium prob cloud
                new BandPixel(0.04, 0.06, 0.07, 0.30, 3)  // cloud shadow
        ));
        assertEquals("cloudy_masked", cloudy.observationQuality());
        assertNull(cloudy.ndviMean());
        assertNull(cloudy.ndwiMean());
        assertNull(cloudy.eviMean());
        assertNull(cloudy.suggestedFCover());
        assertEquals(100.0, cloudy.cloudMaskedPct().doubleValue(), 1e-2);
    }

    @Test
    void compute_partialCloudAndEmptyMissing() {
        var partial = VegetationIndexCalculator.compute(List.of(
                new BandPixel(0.03, 0.07, 0.05, 0.35, 4),
                new BandPixel(0.55, 0.56, 0.57, 0.58, 9)
        ));
        assertEquals("partial_cloud", partial.observationQuality());
        assertNotNull(partial.ndviMean());
        assertEquals(50.0, partial.cloudMaskedPct().doubleValue(), 1e-2);

        var empty = VegetationIndexCalculator.compute(List.of());
        assertEquals("missing", empty.observationQuality());
        assertNull(empty.ndviMean());
    }

    @Test
    void parseBandSamplesCsv_groupsPixelsByZoneCode() {
        String csv = """
                zone_code,b02,b03,b04,b08,scl
                Z-CORN-01,0.03,0.07,0.05,0.40,4
                Z-CORN-01,0.50,0.52,0.55,0.58,9
                Z-NAPIER-01,0.03,0.08,0.04,0.42,4
                """;
        var map = VegetationIndexCalculator.parseBandSamplesCsv(csv.getBytes(StandardCharsets.UTF_8));
        assertEquals(2, map.size());
        assertEquals(2, map.get("Z-CORN-01").size());
        assertEquals(1, map.get("Z-NAPIER-01").size());
    }
}
