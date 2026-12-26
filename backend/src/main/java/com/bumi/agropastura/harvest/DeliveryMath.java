package com.bumi.agropastura.harvest;

import com.fasterxml.jackson.annotation.JsonValue;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Pure payment calculations for fresh fruit bunch deliveries. Blank values stay null, never zero. */
public final class DeliveryMath {

    private DeliveryMath() {}

    public enum PayStatus {
        NO_TICKET("no_ticket"),
        NO_DEDUCTION("no_deduction"),
        NO_PRICE("no_price"),
        PRICED("priced");

        private final String json;

        PayStatus(String json) {
            this.json = json;
        }

        @JsonValue
        public String json() {
            return json;
        }
    }

    /** First match wins: no ticket, no deduction, no price, priced. */
    public static PayStatus status(BigDecimal netKg, BigDecimal deductionKg, BigDecimal pricePerKg) {
        if (netKg == null) return PayStatus.NO_TICKET;
        if (deductionKg == null) return PayStatus.NO_DEDUCTION;
        if (pricePerKg == null) return PayStatus.NO_PRICE;
        return PayStatus.PRICED;
    }

    public static BigDecimal payableKg(BigDecimal netKg, BigDecimal deductionKg) {
        if (netKg == null || deductionKg == null) return null;
        return netKg.subtract(deductionKg);
    }

    public static BigDecimal amount(BigDecimal payableKg, BigDecimal pricePerKg) {
        if (payableKg == null || pricePerKg == null) return null;
        return payableKg.multiply(pricePerKg).setScale(2, RoundingMode.HALF_UP);
    }
}
