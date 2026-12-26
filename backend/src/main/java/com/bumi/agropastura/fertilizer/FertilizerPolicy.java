package com.bumi.agropastura.fertilizer;

import java.math.BigDecimal;
import java.util.UUID;

/** QA release limits and nitrogen loss. {@code id} is null for the built-in default. */
record FertilizerPolicy(UUID id, int minDaysSolid, int minDaysLiquid, BigDecimal maxTemperatureC,
                        BigDecimal maxMoisturePct, BigDecimal maxCnRatio, BigDecimal nLossPctSolid,
                        BigDecimal nLossPctLiquid) {

    /** Starting values, not sourced figures; an agronomist must confirm them. */
    static final FertilizerPolicy DEFAULT = new FertilizerPolicy(null, 21, 14, BigDecimal.valueOf(40),
            BigDecimal.valueOf(50), BigDecimal.valueOf(25), BigDecimal.valueOf(30), BigDecimal.valueOf(15));

    BigDecimal nLossPct(String form) {
        return form.equals("solid") ? nLossPctSolid : nLossPctLiquid;
    }
}
