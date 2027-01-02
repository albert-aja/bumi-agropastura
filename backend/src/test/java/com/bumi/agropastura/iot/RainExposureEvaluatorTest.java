package com.bumi.agropastura.iot;

import com.bumi.agropastura.iot.RainEventSegmenter.RainInterval;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RainExposureEvaluatorTest {

    private final OffsetDateTime t0 = OffsetDateTime.of(2027, 1, 2, 4, 0, 0, 0, ZoneOffset.UTC);

    @Test
    void triggersCueOnSustainedLiveRainOutsideOrUnknownShelter() {
        List<RainInterval> rain = List.of(
                new RainInterval(t0.minusMinutes(30), t0.minusMinutes(15), 2.5, "iot_sensor"),
                new RainInterval(t0.minusMinutes(15), t0, 3.5, "iot_sensor")
        );
        var outside = RainExposureEvaluator.evaluate(true, t0, false, true, rain, 15, false);
        assertTrue(outside.rainingOutsideCue());
        assertEquals(6.0, outside.rainMmWindow());
        assertEquals("iot_sensor", outside.rainSource());

        var noShelterMapped = RainExposureEvaluator.evaluate(true, t0, false, null, rain, 15, false);
        assertTrue(noShelterMapped.rainingOutsideCue());
        assertNull(noShelterMapped.outsideShelter());
    }

    @Test
    void suppressesCueInsideShelterOrWhenStaleOrMissingOrNonAnimal() {
        List<RainInterval> rain = List.of(
                new RainInterval(t0.minusMinutes(30), t0, 4.0, "iot_sensor")
        );
        assertFalse(RainExposureEvaluator.evaluate(true, t0, false, false, rain, 15, false).rainingOutsideCue());
        assertFalse(RainExposureEvaluator.evaluate(true, t0, true, true, rain, 15, false).rainingOutsideCue());
        assertFalse(RainExposureEvaluator.evaluate(true, null, false, true, rain, 15, false).rainingOutsideCue());
        assertFalse(RainExposureEvaluator.evaluate(false, t0, false, true, rain, 15, false).rainingOutsideCue());
    }

    @Test
    void respectsDebounceAndExcludesSimulatedByDefault() {
        List<RainInterval> brief = List.of(
                new RainInterval(t0.minusMinutes(10), t0, 1.5, "iot_sensor")
        );
        assertFalse(RainExposureEvaluator.evaluate(true, t0, false, true, brief, 15, false).rainingOutsideCue());

        List<RainInterval> sim = List.of(
                new RainInterval(t0.minusMinutes(30), t0, 5.0, "simulated")
        );
        assertFalse(RainExposureEvaluator.evaluate(true, t0, false, true, sim, 15, false).rainingOutsideCue());
        var allowedSim = RainExposureEvaluator.evaluate(true, t0, false, true, sim, 15, true);
        assertTrue(allowedSim.rainingOutsideCue());
        assertEquals("simulated", allowedSim.rainSource());
    }
}
