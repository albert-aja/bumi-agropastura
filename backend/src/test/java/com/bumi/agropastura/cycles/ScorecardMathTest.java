package com.bumi.agropastura.cycles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.bumi.agropastura.cycles.CycleDtos.CycleTargets;
import com.bumi.agropastura.cycles.CycleDtos.Metric;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ScorecardMathTest {

    private static BigDecimal d(String v) {
        return v == null ? null : new BigDecimal(v);
    }

    private static CycleFacts facts(String yield, String survival, String fcr, Set<String> missing) {
        return new CycleFacts("P", "aqua", null, null, LocalDate.of(2027, 3, 1), LocalDate.of(2027, 4, 30),
                d(yield), d(survival), d(fcr), missing, Set.of());
    }

    private static Metric metric(List<Metric> all, String key) {
        return all.stream().filter(m -> m.key().equals(key)).findFirst().orElseThrow();
    }

    private static void same(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " got " + actual);
    }

    @Test
    void lowerIsBetterForFcrAndCost_higherForYieldAndSurvival() {
        List<Metric> m = ScorecardMath.metrics(CycleType.AQUA_COHORT, facts("1100", "90", "1.35", Set.of()),
                new CycleTargets(null, d("1000"), d("90"), d("1.2"), d("18000")), d("17000"), List.of());

        same("0.15", metric(m, "fcr").diff());
        assertEquals("worse", metric(m, "fcr").verdict());
        same("100", metric(m, "yield_kg").diff());
        assertEquals("better", metric(m, "yield_kg").verdict());
        assertEquals("on_target", metric(m, "survival_pct").verdict());
        assertEquals("better", metric(m, "unit_cost_idr").verdict());
    }

    @Test
    void durationCountsBothDaysAndHasNoVerdict() {
        Metric duration = metric(ScorecardMath.metrics(CycleType.AQUA_COHORT, facts(null, null, null, Set.of()),
                new CycleTargets(LocalDate.of(2027, 4, 29), null, null, null, null), null, List.of()),
                "duration_days");

        same("61", duration.actual());
        same("60", duration.planned());
        same("1", duration.diff());
        assertNull(duration.verdict());
    }

    @Test
    void noTargetKeepsTheResultAndNoResultKeepsTheReason() {
        List<Metric> m = ScorecardMath.metrics(CycleType.AQUA_COHORT,
                facts("1100", null, null, Set.of("count_incomplete", "no_gain")),
                new CycleTargets(null, null, d("90"), null, null), null, List.of("no_output"));

        Metric yield = metric(m, "yield_kg");
        same("1100", yield.actual());
        assertNull(yield.planned());
        assertNull(yield.diff());
        assertNull(yield.verdict());

        Metric survival = metric(m, "survival_pct");
        assertNull(survival.actual());
        assertNull(survival.diff());
        assertEquals(List.of("count_incomplete"), survival.missing());
        assertEquals(List.of("no_gain"), metric(m, "fcr").missing());
        assertEquals(List.of("no_output"), metric(m, "unit_cost_idr").missing());
    }

    @Test
    void aCropHasNoSurvivalOrFcr() {
        List<Metric> m = ScorecardMath.metrics(CycleType.BATCH, facts("10", null, null, Set.of()),
                CycleTargets.NONE, null, List.of());

        assertEquals(List.of("duration_days", "yield_kg", "unit_cost_idr"), m.stream().map(Metric::key).toList());
    }
}
