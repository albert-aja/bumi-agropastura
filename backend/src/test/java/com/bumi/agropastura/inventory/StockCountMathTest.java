package com.bumi.agropastura.inventory;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class StockCountMathTest {

    static BigDecimal n(int v) {
        return BigDecimal.valueOf(v);
    }

    @Test
    void comparesWithTheBookAtCountTime() {
        assertThat(StockCountMath.correction(n(47), n(50), n(50), null)).isEqualByComparingTo("-3");
        assertThat(StockCountMath.correction(n(50), n(50), n(50), null)).isZero();
        assertThat(StockCountMath.correction(n(0), n(50), n(50), null)).isEqualByComparingTo("-50");
    }

    @Test
    void aLaterMovementFollowsTheSupervisorsChoice() {
        assertThat(StockCountMath.correction(n(47), n(50), n(40), "after_count")).isEqualByComparingTo("-3");
        assertThat(StockCountMath.correction(n(47), n(50), n(40), "before_count")).isEqualByComparingTo("7");
    }
}
