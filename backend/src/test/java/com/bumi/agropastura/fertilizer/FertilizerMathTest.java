package com.bumi.agropastura.fertilizer;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class FertilizerMathTest {

    static BigDecimal n(String s) {
        return new BigDecimal(s);
    }

    @Test
    void baggingShrinkage_drawsMoreBulkThanPacked() {
        // 20 bags of 25 kg at 4 % loss: 500 kg packed needs 520.8334 kg bulk (rounded up)
        assertThat(FertilizerMath.bulkNeeded(20, n("25"), n("4"))).isEqualByComparingTo("520.8334");
        assertThat(FertilizerMath.bulkNeeded(20, n("25"), n("0"))).isEqualByComparingTo("500");
    }

    @Test
    void unitCost_dividesByUsableOutput() {
        assertThat(FertilizerMath.perUnit(n("1000000"), n("800"))).isEqualByComparingTo("1250");
    }

    @Test
    void nutrientPercent_isInputNutrientOverOutput() {
        // 20 kg N spread over 800 kg of output = 2.5 %
        assertThat(FertilizerMath.percent(n("20"), n("800"))).isEqualByComparingTo("2.5");
    }

    @Test
    void afterLoss_roundsHalfUp() {
        assertThat(FertilizerMath.afterLoss(n("1.6875"), n("30"))).isEqualByComparingTo("1.1813");
        assertThat(FertilizerMath.afterLoss(n("1.6875"), n("0"))).isEqualByComparingTo("1.6875");
    }
}
