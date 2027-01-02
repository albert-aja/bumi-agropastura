package com.bumi.agropastura.iot.actuation;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class ActuationSafetyServiceTest {

    private final ActuationSafetyService safety = new ActuationSafetyService();
    private final OffsetDateTime now = OffsetDateTime.of(2027, 1, 2, 4, 0, 0, 0, ZoneOffset.UTC);

    @Test
    void blocksWhenModuleDisabled() {
        var d = safety.evaluateInterlocks(false, false, false, false,
                new BigDecimal("48"), "measured", now.minusSeconds(10), 300,
                "gt", new BigDecimal("45"), "sprinkler_on",
                null, 600, now.minusSeconds(180), 120, now);
        assertEquals("blocked", d.decision());
        assertEquals("module_disabled", d.blockReason());
        assertFalse(d.shouldTrigger());
    }

    @Test
    void emergencyStopBlocksStartButAllowsStop() {
        var start = safety.evaluateInterlocks(true, true, false, false,
                new BigDecimal("48"), "measured", now.minusSeconds(10), 300,
                "gt", new BigDecimal("45"), "sprinkler_on",
                null, 600, now.minusSeconds(180), 120, now);
        assertEquals("estop_active", start.decision());
        assertFalse(start.shouldTrigger());

        var stop = safety.evaluateInterlocks(true, true, false, false,
                new BigDecimal("48"), "measured", now.minusSeconds(10), 300,
                "gt", new BigDecimal("45"), "sprinkler_off",
                null, 600, now.minusSeconds(180), 120, now);
        assertTrue(stop.shouldTrigger());
    }

    @Test
    void blocksOnPhiAndQuarantineHolds() {
        var phi = safety.evaluateInterlocks(true, false, true, false,
                new BigDecimal("48"), "measured", now.minusSeconds(10), 300,
                "gt", new BigDecimal("45"), "sprinkler_on",
                null, 600, now.minusSeconds(180), 120, now);
        assertEquals("hold_blocked", phi.decision());
        assertEquals("phi_hold", phi.blockReason());

        var q = safety.evaluateInterlocks(true, false, false, true,
                new BigDecimal("48"), "measured", now.minusSeconds(10), 300,
                "gt", new BigDecimal("45"), "pump_on",
                null, 600, now.minusSeconds(180), 120, now);
        assertEquals("hold_blocked", q.decision());
        assertEquals("quarantine_hold", q.blockReason());
    }

    @Test
    void skipsNullMissingSimulatedAndStaleReadings() {
        var missing = safety.evaluateInterlocks(true, false, false, false,
                null, "missing", now.minusSeconds(10), 300,
                "lt", new BigDecimal("10"), "sprinkler_on",
                null, 600, now.minusSeconds(180), 120, now);
        assertEquals("skipped_missing", missing.decision());

        var sim = safety.evaluateInterlocks(true, false, false, false,
                new BigDecimal("48"), "simulated", now.minusSeconds(10), 300,
                "gt", new BigDecimal("45"), "sprinkler_on",
                null, 600, now.minusSeconds(180), 120, now);
        assertEquals("skipped_simulated", sim.decision());

        var stale = safety.evaluateInterlocks(true, false, false, false,
                new BigDecimal("48"), "measured", now.minusSeconds(301), 300,
                "gt", new BigDecimal("45"), "sprinkler_on",
                null, 600, now.minusSeconds(180), 120, now);
        assertEquals("skipped_stale", stale.decision());
    }

    @Test
    void enforcesCooldownAndDebounceBeforeTriggering() {
        var cooldown = safety.evaluateInterlocks(true, false, false, false,
                new BigDecimal("48"), "measured", now.minusSeconds(10), 300,
                "gt", new BigDecimal("45"), "sprinkler_on",
                now.minusSeconds(100), 600, now.minusSeconds(180), 120, now);
        assertEquals("cooldown_active", cooldown.decision());

        var firstBreach = safety.evaluateInterlocks(true, false, false, false,
                new BigDecimal("48"), "measured", now.minusSeconds(10), 300,
                "gt", new BigDecimal("45"), "sprinkler_on",
                null, 600, null, 120, now);
        assertEquals("debounce_pending", firstBreach.decision());

        var partialDebounce = safety.evaluateInterlocks(true, false, false, false,
                new BigDecimal("48"), "measured", now.minusSeconds(10), 300,
                "gt", new BigDecimal("45"), "sprinkler_on",
                null, 600, now.minusSeconds(60), 120, now);
        assertEquals("debounce_pending", partialDebounce.decision());

        var triggered = safety.evaluateInterlocks(true, false, false, false,
                new BigDecimal("48"), "measured", now.minusSeconds(10), 300,
                "gt", new BigDecimal("45"), "sprinkler_on",
                now.minusSeconds(601), 600, now.minusSeconds(120), 120, now);
        assertTrue(triggered.shouldTrigger());
    }

    @Test
    void clampsRuntimeAndReconcilesFeedback() {
        assertEquals(300, safety.clampRuntime(null));
        assertThrows(IllegalArgumentException.class, () -> safety.clampRuntime(0));
        assertThrows(IllegalArgumentException.class, () -> safety.clampRuntime(3601));

        assertEquals("feedback_ok", safety.reconcileOutcome("pump_on", new BigDecimal("1.5")));
        assertEquals("feedback_no_flow", safety.reconcileOutcome("pump_on", BigDecimal.ZERO));
        assertEquals("feedback_no_flow", safety.reconcileOutcome("pump_on", null));
        assertEquals("feedback_stuck_on", safety.reconcileOutcome("pump_off", new BigDecimal("0.8")));
        assertEquals("feedback_ok", safety.reconcileOutcome("pump_off", BigDecimal.ZERO));
    }
}
