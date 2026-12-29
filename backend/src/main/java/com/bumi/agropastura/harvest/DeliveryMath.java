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

    /** Explicit IDR withholding tax wins; otherwise computes from percentage of gross amount. */
    public static BigDecimal withholdingTax(BigDecimal grossAmount, BigDecimal withholdingTaxIdr,
                                            BigDecimal withholdingTaxPct) {
        if (grossAmount == null) return null;
        if (withholdingTaxIdr != null) return withholdingTaxIdr.setScale(2, RoundingMode.HALF_UP);
        if (withholdingTaxPct != null) {
            return grossAmount.multiply(withholdingTaxPct)
                    .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        }
        return null;
    }

    /** Expected net payout after optional freight & withholding-tax deductions. Missing deductions stay unapplied. */
    public static BigDecimal netPayout(BigDecimal grossAmount, BigDecimal freightDeductionIdr,
                                       BigDecimal taxDeductionIdr) {
        if (grossAmount == null) return null;
        BigDecimal net = grossAmount;
        if (freightDeductionIdr != null) net = net.subtract(freightDeductionIdr);
        if (taxDeductionIdr != null) net = net.subtract(taxDeductionIdr);
        return net.setScale(2, RoundingMode.HALF_UP);
    }

    /** Advisory settlement match status from variance (received - expected). */
    public static String settlementStatus(BigDecimal varianceIdr) {
        int cmp = varianceIdr.compareTo(BigDecimal.ZERO);
        if (cmp == 0) return "matched";
        return cmp < 0 ? "short" : "over";
    }

    /** Net effective price per kg (total net payout / total net kg). Null when missing or denominator <= 0. */
    public static BigDecimal effectivePricePerKg(BigDecimal totalNetPayout, BigDecimal totalNetKg) {
        if (totalNetPayout == null || totalNetKg == null || totalNetKg.signum() <= 0) return null;
        return totalNetPayout.divide(totalNetKg, 4, RoundingMode.HALF_UP);
    }

    /** Advisory ISPO/RSPO peat water-table depth threshold (default 40.0 cm below surface). */
    public static boolean isPeatDepthAdvisory(BigDecimal depthCm, BigDecimal thresholdCm) {
        if (depthCm == null || thresholdCm == null) return false;
        return depthCm.compareTo(thresholdCm) > 0;
    }
}
