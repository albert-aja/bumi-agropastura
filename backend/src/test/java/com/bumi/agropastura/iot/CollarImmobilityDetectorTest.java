package com.bumi.agropastura.iot;

import com.bumi.agropastura.iot.CollarImmobilityDetector.TimedFix;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CollarImmobilityDetectorTest {

    private final OffsetDateTime t0 = OffsetDateTime.of(2027, 1, 2, 4, 0, 0, 0, ZoneOffset.UTC);

    @Test
    void detectsProlongedStationaryWithinJitter() {
        List<TimedFix> fixes = List.of(
                new TimedFix(t0, -6.20000, 106.80000, 4.0, "iot_sensor"),
                new TimedFix(t0.minusMinutes(60), -6.20002, 106.80002, 5.0, "iot_sensor"),
                new TimedFix(t0.minusMinutes(130), -6.20001, 106.80001, null, "iot_sensor")
        );
        var state = CollarImmobilityDetector.evaluate(true, fixes, 120, 8.0);
        assertTrue(state.immobile());
        assertEquals(130L, state.stationaryMinutes());
        assertEquals(-6.20000, state.lastLat());
        assertEquals(106.80000, state.lastLon());
        assertEquals(4.0, state.accuracyM());
        assertEquals("iot_sensor", state.source());
    }

    @Test
    void movementBeyondJitterResetsStationaryWindow() {
        List<TimedFix> fixes = List.of(
                new TimedFix(t0, -6.20000, 106.80000, null, "simulated"),
                new TimedFix(t0.minusMinutes(45), -6.20001, 106.80001, null, "simulated"),
                // Moved ~110 m north before t0-45m: resets timer
                new TimedFix(t0.minusMinutes(180), -6.19900, 106.80000, null, "simulated")
        );
        var state = CollarImmobilityDetector.evaluate(true, fixes, 120, 8.0);
        assertFalse(state.immobile());
        assertEquals(45L, state.stationaryMinutes());
        assertNull(state.accuracyM());
        assertEquals("simulated", state.source());
    }

    @Test
    void emptyFixesAndNonAnimalTrackersKeepSafeDefaults() {
        var empty = CollarImmobilityDetector.evaluate(true, List.of(), 120, 8.0);
        assertFalse(empty.immobile());
        assertNull(empty.stationaryMinutes());
        assertNull(empty.lastKnownFixAt());
        assertNull(empty.accuracyM());
        assertNull(empty.source());

        List<TimedFix> tractorFixes = List.of(
                new TimedFix(t0, -6.20000, 106.80000, 3.0, "iot_sensor"),
                new TimedFix(t0.minusMinutes(240), -6.20000, 106.80000, 3.0, "iot_sensor")
        );
        var tractor = CollarImmobilityDetector.evaluate(false, tractorFixes, 120, 8.0);
        assertFalse(tractor.immobile());
        assertNull(tractor.stationaryMinutes());
        assertEquals(t0, tractor.lastKnownFixAt());
    }
}
