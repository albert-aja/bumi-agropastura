package com.bumi.agropastura.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.lang.reflect.Method;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ZoneNutrientAndPalmSyncUnitTest {

    @Test
    void zoneTargetedEntryCredits100PercentToTargetZoneAndZeroToSibling() {
        UUID zoneA = UUID.randomUUID();
        UUID zoneB = UUID.randomUUID();

        assertEquals(1.0, FloraNpkService.entryZoneShare(zoneA, zoneA, 0.35), 1e-9);
        assertEquals(0.0, FloraNpkService.entryZoneShare(zoneA, zoneB, 0.65), 1e-9);
    }

    @Test
    void wholeBlockEntryPreservesProportionalAreaShare() {
        UUID zoneA = UUID.randomUUID();
        UUID zoneB = UUID.randomUUID();

        assertEquals(0.35, FloraNpkService.entryZoneShare(null, zoneA, 0.35), 1e-9);
        assertEquals(0.65, FloraNpkService.entryZoneShare(null, zoneB, 0.65), 1e-9);
    }

    @Test
    void derivedPalmCountPrefersNonClearedStandsAndFallsBackWhenNoStandsExist() throws Exception {
        Class<?> cls = Class.forName("com.bumi.agropastura.palm.PalmHarvestService");
        Method m = cls.getDeclaredMethod("effectivePalmCount", int.class, int.class, Integer.class);
        m.setAccessible(true);

        // Stand counts drive derived palm_count when active/immature stands exist
        assertEquals(1420, m.invoke(null, 2, 1420, 1500));
        // Stand count reduced to 0 stays 0 (does not fall back to stale manual count)
        assertEquals(0, m.invoke(null, 1, 0, 1500));
        // No stands -> keep manual blocks.palm_count (or null if uncounted)
        assertEquals(1500, m.invoke(null, 0, 0, 1500));
        assertNull(m.invoke(null, 0, 0, null));
    }
}
