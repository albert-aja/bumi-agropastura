package com.bumi.agropastura.fertilizer;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Cost and mass arithmetic only. Readiness rules live in {@link QaPolicy}, never here. */
final class FertilizerMath {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private FertilizerMath() {
    }

    /** Bulk drawn to fill the packs; bagging loss is a share of what is drawn. Rounds up. */
    static BigDecimal bulkNeeded(int packs, BigDecimal netPerPack, BigDecimal lossPct) {
        return netPerPack.multiply(BigDecimal.valueOf(packs)).multiply(HUNDRED)
                .divide(HUNDRED.subtract(lossPct), 4, RoundingMode.CEILING);
    }

    static BigDecimal perUnit(BigDecimal total, BigDecimal quantity) {
        return total.divide(quantity, 4, RoundingMode.HALF_UP);
    }

    static BigDecimal percent(BigDecimal part, BigDecimal whole) {
        return part.multiply(HUNDRED).divide(whole, 4, RoundingMode.HALF_UP);
    }

    /** What is left after a percentage is lost. */
    static BigDecimal afterLoss(BigDecimal kg, BigDecimal lossPct) {
        return share(kg, HUNDRED.subtract(lossPct));
    }

    static BigDecimal share(BigDecimal quantity, BigDecimal pct) {
        return quantity.multiply(pct).divide(HUNDRED, 4, RoundingMode.HALF_UP);
    }
}
