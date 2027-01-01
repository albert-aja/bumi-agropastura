package com.bumi.agropastura.livestock;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class LivestockMathTest {

    static final LocalDate DAY = LocalDate.of(2026, 1, 1);

    @Test
    void dueDateFollowsSpeciesGestation() {
        assertThat(LivestockMath.expectedDue("cattle", DAY)).isEqualTo(DAY.plusDays(283));
        assertThat(LivestockMath.expectedDue("goat", DAY)).isEqualTo(DAY.plusDays(150));
        assertThat(LivestockMath.expectedDue("chicken", DAY)).isNull();
        // Dead disallowed species removed from fallback map
        assertThat(LivestockMath.defaultGestationDays("horse")).isNull();
        assertThat(LivestockMath.defaultGestationDays("rabbit")).isNull();
        assertThat(LivestockMath.defaultHeatCycleDays("horse")).isNull();
        // Explicit profile-driven overloads (null stays null, never guessed)
        assertThat(LivestockMath.expectedDueDate(DAY, 290)).isEqualTo(DAY.plusDays(290));
        assertThat(LivestockMath.expectedDueDate(DAY, null)).isNull();
        assertThat(LivestockMath.heatCheckDate(DAY, 22)).isEqualTo(DAY.plusDays(22));
        assertThat(LivestockMath.heatCheckDate(DAY, null)).isNull();
    }

    @Test
    void calendarUsesExplicitNullOestrousCycleAndEmitsNoHeatCheck() {
        UUID dam = UUID.randomUUID();
        var factWithNullCycle = new LivestockMath.MatingFact(
                UUID.randomUUID(), dam, "C-9", "cattle", DAY, DAY.plusDays(290), false, null);
        var events = LivestockMath.breedingCalendar(List.of(factWithNullCycle), DAY.plusDays(5));
        assertThat(events).extracting(e -> e.kind()).containsExactly("due");
        assertThat(events.get(0).date()).isEqualTo(DAY.plusDays(290));
    }

    @Test
    void notPregnantCheckRemovesTheDueDate() {
        var events = LivestockMath.breedingCalendar(List.of(checked("not_pregnant")), DAY);
        assertThat(events).extracting(e -> e.kind()).containsExactly("heat_check");
    }

    @Test
    void pregnantCheckRemovesTheHeatCheck() {
        var events = LivestockMath.breedingCalendar(List.of(checked("pregnant")), DAY);
        assertThat(events).extracting(e -> e.kind()).containsExactly("due");
    }

    @Test
    void uncheckedAndUnsureMatingsKeepBothDates() {
        for (String result : new String[]{null, "unsure"}) {
            var events = LivestockMath.breedingCalendar(List.of(checked(result)), DAY);
            assertThat(events).extracting(e -> e.kind()).containsExactly("heat_check", "due");
        }
    }

    static LivestockMath.MatingFact checked(String result) {
        return new LivestockMath.MatingFact(UUID.randomUUID(), UUID.randomUUID(), "C-1", "cattle", DAY,
                DAY.plusDays(283), false, 21, result);
    }

    static LivestockMath.MatingFact fact(UUID dam, String tag, String species, LocalDate bredOn, boolean delivered) {
        return new LivestockMath.MatingFact(UUID.randomUUID(), dam, tag, species, bredOn,
                LivestockMath.expectedDue(species, bredOn), delivered);
    }

    @Test
    void heatCheckFollowsSpeciesCycle() {
        assertThat(LivestockMath.heatCheck("cattle", DAY)).isEqualTo(DAY.plusDays(21));
        assertThat(LivestockMath.heatCheck("sheep", DAY)).isEqualTo(DAY.plusDays(17));
        assertThat(LivestockMath.heatCheck("chicken", DAY)).isNull();
    }

    @Test
    void calendarListsHeatCheckAndDueInDateOrder() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        var events = LivestockMath.breedingCalendar(List.of(
                fact(a, "C-2", "cattle", DAY.plusDays(5), false),
                fact(b, "G-1", "goat", DAY, false)), DAY.plusDays(6));
        assertThat(events).extracting(e -> e.damTag() + ":" + e.kind()).containsExactly(
                "G-1:heat_check", "C-2:heat_check", "G-1:due", "C-2:due");
        assertThat(events.get(0).date()).isEqualTo(DAY.plusDays(21));
    }

    @Test
    void calendarUsesLatestMatingPerDamOnly() {
        UUID dam = UUID.randomUUID();
        var events = LivestockMath.breedingCalendar(List.of(
                fact(dam, "C-1", "cattle", DAY.plusDays(30), false),
                fact(dam, "C-1", "cattle", DAY, false)), DAY.plusDays(31));
        assertThat(events).hasSize(2);
        assertThat(events).allMatch(e -> e.date().isAfter(DAY.plusDays(30)));
    }

    @Test
    void calendarSkipsDeliveredAndStaleEvents() {
        UUID delivered = UUID.randomUUID();
        UUID old = UUID.randomUUID();
        var events = LivestockMath.breedingCalendar(List.of(
                fact(delivered, "C-1", "cattle", DAY, true),
                fact(old, "G-1", "goat", DAY, false)), DAY.plusDays(100));
        // heat check long past, due date (day 150) still ahead
        assertThat(events).extracting(e -> e.kind()).containsExactly("due");
        // overdue births stay for 60 days, then drop
        assertThat(LivestockMath.breedingCalendar(List.of(fact(old, "G-1", "goat", DAY, false)),
                DAY.plusDays(150 + 61))).isEmpty();
        assertThat(LivestockMath.breedingCalendar(List.of(fact(old, "G-1", "goat", DAY, false)),
                DAY.plusDays(150 + 60))).hasSize(1);
    }

    @Test
    void speciesWithoutCycleOrGestationGetNoEvents() {
        assertThat(LivestockMath.breedingCalendar(List.of(
                fact(UUID.randomUUID(), "H-1", "chicken", DAY, false)), DAY)).isEmpty();
    }

    @Test
    void averageDailyGain() {
        assertThat(LivestockMath.averageDailyGain(new BigDecimal("100"), DAY, new BigDecimal("115"), DAY.plusDays(20)))
                .isEqualByComparingTo("0.75");
        assertThat(LivestockMath.averageDailyGain(BigDecimal.TEN, DAY, BigDecimal.TEN, DAY)).isNull();
    }

    @Test
    void feedConversionNeedsFeedAndGain() {
        assertThat(LivestockMath.feedConversion(new BigDecimal("600"), new BigDecimal("100")))
                .isEqualByComparingTo("6");
        assertThat(LivestockMath.feedConversion(BigDecimal.ZERO, BigDecimal.TEN)).isNull();
        assertThat(LivestockMath.feedConversion(BigDecimal.TEN, new BigDecimal("-1"))).isNull();
    }

    @Test
    void qurbanProjectionUsesAgeAndDailyGain() {
        assertThat(LivestockMath.ageMonths(DAY.minusMonths(12).plusDays(1), DAY)).isEqualTo(11);
        assertThat(LivestockMath.ageMonths(LocalDate.of(2024, 2, 29), LocalDate.of(2025, 2, 28)))
                .isEqualTo(12);
        assertThat(LivestockMath.ageMonths(null, DAY)).isNull();
        assertThat(LivestockMath.projectedWeight(new BigDecimal("300"), new BigDecimal("0.5"), DAY, DAY.plusDays(100)))
                .isEqualByComparingTo("350");
    }
}
