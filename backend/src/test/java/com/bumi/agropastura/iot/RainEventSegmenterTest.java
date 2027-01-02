package com.bumi.agropastura.iot;

import com.bumi.agropastura.iot.RainEventSegmenter.RainInterval;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RainEventSegmenterTest {

    private final OffsetDateTime t0 = OffsetDateTime.of(2027, 1, 2, 1, 0, 0, 0, ZoneOffset.UTC);

    @Test
    void mergesWithinDryGapAndSplitsBeyondDryGap() {
        List<RainInterval> intervals = List.of(
                new RainInterval(t0, t0.plusMinutes(15), 2.5, "iot_sensor"),
                // 30-min dry pause (<= 60 min) -> same event
                new RainInterval(t0.plusMinutes(45), t0.plusMinutes(60), 5.0, "iot_sensor"),
                // 90-min dry pause (> 60 min) -> second event
                new RainInterval(t0.plusMinutes(150), t0.plusMinutes(165), 1.0, "iot_sensor")
        );
        var events = RainEventSegmenter.segment(intervals, 60, false);
        assertEquals(2, events.size());

        var e1 = events.get(0);
        assertEquals(t0, e1.startedAt());
        assertEquals(t0.plusMinutes(60), e1.endedAt());
        assertEquals(60L, e1.durationMin());
        assertEquals(7.5, e1.totalMm());
        assertEquals(20.0, e1.peakIntensityMmHr()); // 5.0 mm / 0.25 hr
        assertEquals("iot_sensor", e1.source());
        assertFalse(e1.includesSimulated());

        var e2 = events.get(1);
        assertEquals(15L, e2.durationMin());
        assertEquals(1.0, e2.totalMm());
        assertEquals(4.0, e2.peakIntensityMmHr());
    }

    @Test
    void filtersOrTagsSimulatedAndSkipsMissingOrZero() {
        List<RainInterval> intervals = List.of(
                new RainInterval(t0, t0.plusMinutes(15), null, "iot_sensor"),
                new RainInterval(t0.plusMinutes(15), t0.plusMinutes(30), 0.0, "iot_sensor"),
                new RainInterval(t0.plusMinutes(30), t0.plusMinutes(45), 3.0, "simulated")
        );
        assertTrue(RainEventSegmenter.segment(intervals, 60, false).isEmpty());

        var withSim = RainEventSegmenter.segment(intervals, 60, true);
        assertEquals(1, withSim.size());
        assertEquals("simulated", withSim.get(0).source());
        assertTrue(withSim.get(0).includesSimulated());
    }

    @Test
    void returnsEmptyListForNullOrEmptyInput() {
        assertTrue(RainEventSegmenter.segment(null, 60, true).isEmpty());
        assertTrue(RainEventSegmenter.segment(List.of(), 60, false).isEmpty());
    }

    @Test
    void tagsMixedSourceWhenLiveAndSimulatedShareSpell() {
        List<RainInterval> intervals = List.of(
                new RainInterval(t0, t0.plusMinutes(15), 2.0, "iot_sensor"),
                new RainInterval(t0.plusMinutes(20), t0.plusMinutes(35), 4.0, "simulated")
        );
        var events = RainEventSegmenter.segment(intervals, 60, true);
        assertEquals(1, events.size());
        assertEquals("mixed", events.get(0).source());
        assertTrue(events.get(0).includesSimulated());
    }
}
