package com.bumi.agropastura.livestock;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class LivestockMathTest {

    static final LocalDate DAY = LocalDate.of(2026, 1, 1);

    @Test
    void dueDateFollowsSpeciesGestation() {
        assertThat(LivestockMath.expectedDue("cattle", DAY)).isEqualTo(DAY.plusDays(283));
        assertThat(LivestockMath.expectedDue("goat", DAY)).isEqualTo(DAY.plusDays(150));
        assertThat(LivestockMath.expectedDue("chicken", DAY)).isNull();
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
