package com.bumi.agropastura.inventory;

import java.math.BigDecimal;

/** How much to adjust a counted lot by. */
public final class StockCountMath {

    private StockCountMath() {
    }

    /**
     * With nothing stored since the count, the book at count time is used. A later movement may be a
     * real later one or an earlier one that synced late, and the ledger cannot tell, so the supervisor
     * says which: {@code after_count} compares with the book at count time, {@code before_count}
     * with the book now.
     */
    public static BigDecimal correction(BigDecimal counted, BigDecimal bookAtCount, BigDecimal bookNow,
                                        String movementTiming) {
        return counted.subtract("before_count".equals(movementTiming) ? bookNow : bookAtCount);
    }
}
