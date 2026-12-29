package com.bumi.agropastura.platform.jobs;

import com.bumi.agropastura.platform.ModuleDescriptor;
import com.bumi.agropastura.platform.ModuleRegistry;
import com.bumi.agropastura.platform.jobs.CascadePlanner.CascadeDecision;
import com.bumi.agropastura.platform.jobs.CascadePlanner.ResultChange;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CascadePlannerTest {

    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID ZONE = UUID.fromString("e0000000-0000-0000-0000-000000000001");
    static final ModuleRegistry WATER_ONLY = new ModuleRegistry(List.of(
            new ModuleDescriptor("water_balance", 1, "zone", List.of(), Set.of())));

    private static LocalDate d(int month, int day) {
        return LocalDate.of(2026, month, day);
    }

    private static ResultChange change(String module, LocalDate date, LocalDate origin, boolean accepted,
                                       boolean changed, LocalDate latest, String reason) {
        return new ResultChange(module, "zone", ZONE, FARM, date, origin, accepted, changed, latest, reason);
    }

    @Test
    void unchanged_stopsTheCascade() {
        CascadeDecision dec = CascadePlanner.plan(
                change("water_balance", d(3, 2), d(3, 1), true, false, d(3, 5), "cascade"), WATER_ONLY, 60);
        assertEquals(List.of(), dec.jobs());
        assertFalse(dec.capExceeded());
        assertNull(dec.staleFrom());
    }

    @Test
    void incompleteFromNightly_stops() {
        for (String reason : List.of("nightly", "manual", "dependency")) {
            CascadeDecision dec = CascadePlanner.plan(
                    change("water_balance", d(3, 3), d(3, 3), false, false, d(3, 5), reason), WATER_ONLY, 60);
            assertEquals(List.of(), dec.jobs(), reason);
            assertFalse(dec.capExceeded(), reason);
        }
    }

    @Test
    void incompleteInsideCascade_propagatesToNextDay() {
        ModuleRegistry withDependent = new ModuleRegistry(List.of(
                new ModuleDescriptor("water_balance", 1, "zone", List.of(), Set.of()),
                new ModuleDescriptor("b", 1, "zone", List.of("water_balance"), Set.of())));
        for (String reason : List.of("cascade", "late_data")) {
            CascadeDecision dec = CascadePlanner.plan(
                    change("water_balance", d(3, 3), d(3, 1), false, false, d(3, 5), reason), withDependent, 60);
            assertEquals(List.of(new JobRequest(FARM, "water_balance", "zone", ZONE, d(3, 4), d(3, 1), "cascade")),
                    dec.jobs(), reason + ": next day only, no dependency jobs");
        }
        // ... but it still ends at the last calculated day
        assertEquals(List.of(), CascadePlanner.plan(
                change("water_balance", d(3, 5), d(3, 1), false, false, d(3, 5), "cascade"), WATER_ONLY, 60).jobs());
    }

    @Test
    void changed_enqueuesNextDay_withSameOrigin() {
        CascadeDecision dec = CascadePlanner.plan(
                change("water_balance", d(3, 2), d(3, 2), true, true, d(3, 5), "late_data"), WATER_ONLY, 60);
        assertEquals(List.of(new JobRequest(FARM, "water_balance", "zone", ZONE, d(3, 3), d(3, 2), "cascade")),
                dec.jobs());
        assertFalse(dec.capExceeded());
    }

    @Test
    void lastCalculatedDay_endsTheCascade() {
        CascadeDecision dec = CascadePlanner.plan(
                change("water_balance", d(3, 5), d(3, 2), true, true, d(3, 5), "cascade"), WATER_ONLY, 60);
        assertEquals(List.of(), dec.jobs());
        assertFalse(dec.capExceeded());
    }

    @Test
    void dependents_getADependencyJobForTheSameDate() {
        ModuleRegistry r = new ModuleRegistry(List.of(
                new ModuleDescriptor("a", 1, "zone", List.of(), Set.of()),
                new ModuleDescriptor("b", 1, "zone", List.of("a"), Set.of())));
        CascadeDecision dec = CascadePlanner.plan(change("a", d(3, 2), d(3, 2), true, true, d(3, 2), "manual"), r, 60);
        assertEquals(List.of(new JobRequest(FARM, "b", "zone", ZONE, d(3, 2), d(3, 2), "dependency")), dec.jobs());
    }

    @Test
    void cap_isMeasuredFromOrigin() {
        LocalDate origin = d(1, 1);
        CascadeDecision within = CascadePlanner.plan(
                change("water_balance", d(3, 1), origin, true, true, d(4, 30), "cascade"), WATER_ONLY, 60);
        assertEquals(List.of(new JobRequest(FARM, "water_balance", "zone", ZONE, d(3, 2), origin, "cascade")),
                within.jobs());
        assertFalse(within.capExceeded());

        CascadeDecision over = CascadePlanner.plan(
                change("water_balance", d(3, 2), origin, true, true, d(4, 30), "cascade"), WATER_ONLY, 60);
        assertEquals(List.of(), over.jobs());
        assertTrue(over.capExceeded());
        assertEquals(d(3, 3), over.staleFrom());

        // the cap applies to an incomplete link of the chain too
        CascadeDecision overIncomplete = CascadePlanner.plan(
                change("water_balance", d(3, 2), origin, false, false, d(4, 30), "cascade"), WATER_ONLY, 60);
        assertTrue(overIncomplete.capExceeded());
        assertEquals(d(3, 3), overIncomplete.staleFrom());
    }

    @Test
    void waterBalanceV2_enqueuesFloraYieldForActiveBatches_butV1DoesNot() {
        UUID batch1 = UUID.fromString("f0000000-0000-0000-0000-000000000001");
        UUID batch2 = UUID.fromString("f0000000-0000-0000-0000-000000000002");
        ModuleRegistry reg = new ModuleRegistry(List.of(
                new ModuleDescriptor("water_balance", 1, "zone", List.of(), Set.of()),
                new ModuleDescriptor("water_balance", 2, "zone", List.of(), Set.of()),
                new ModuleDescriptor("flora.yield", 1, "batch", List.of("water_balance"), Set.of())));

        CascadeDecision v2 = CascadePlanner.plan(
                change("water_balance", d(3, 2), d(3, 2), true, true, d(3, 2), "nightly"),
                reg, 60, 2, List.of(batch1, batch2));
        assertEquals(List.of(
                new JobRequest(FARM, "flora.yield", "batch", batch1, d(3, 2), d(3, 2), "dependency"),
                new JobRequest(FARM, "flora.yield", "batch", batch2, d(3, 2), d(3, 2), "dependency")),
                v2.jobs());

        CascadeDecision v1 = CascadePlanner.plan(
                change("water_balance", d(3, 2), d(3, 2), true, true, d(3, 2), "nightly"),
                reg, 60, 1, List.of(batch1, batch2));
        assertEquals(List.of(), v1.jobs());
    }
}
