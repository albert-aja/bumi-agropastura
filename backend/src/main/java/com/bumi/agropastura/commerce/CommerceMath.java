package com.bumi.agropastura.commerce;

import com.bumi.agropastura.service.ConflictException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
/** Pure validators and totals, offline-tested. */
final class CommerceMath {

    private CommerceMath() {}

    record WeighbridgeCalc(BigDecimal netKg, BigDecimal payableKg) {}

    static WeighbridgeCalc computeWeighbridgeNet(BigDecimal grossKg, BigDecimal tareKg, BigDecimal deductionKg) {
        if (grossKg == null || grossKg.signum() <= 0) {
            throw new IllegalArgumentException("grossKg must be > 0");
        }
        if (tareKg == null || tareKg.signum() < 0) {
            throw new IllegalArgumentException("tareKg must be >= 0");
        }
        if (tareKg.compareTo(grossKg) >= 0) {
            throw new IllegalArgumentException("tareKg must be < grossKg");
        }
        BigDecimal net = grossKg.subtract(tareKg).setScale(3, RoundingMode.HALF_UP);
        BigDecimal ded = deductionKg == null ? BigDecimal.ZERO : deductionKg.setScale(3, RoundingMode.HALF_UP);
        if (ded.signum() < 0) {
            throw new IllegalArgumentException("deductionKg must be >= 0");
        }
        if (ded.compareTo(net) > 0) {
            throw new IllegalArgumentException("deductionKg cannot exceed netKg");
        }
        return new WeighbridgeCalc(net, net.subtract(ded).setScale(3, RoundingMode.HALF_UP));
    }

    static BigDecimal computeOrderLineTotal(BigDecimal quantity, BigDecimal unitPriceIdr) {
        if (quantity == null || quantity.signum() <= 0) {
            throw new IllegalArgumentException("quantity must be > 0");
        }
        if (unitPriceIdr == null) {
            return null;
        }
        if (unitPriceIdr.signum() < 0) {
            throw new IllegalArgumentException("unitPriceIdr must be >= 0");
        }
        return quantity.multiply(unitPriceIdr).setScale(2, RoundingMode.HALF_UP);
    }

    static BigDecimal computeInvoiceTotals(BigDecimal subtotalIdr, BigDecimal taxIdr) {
        if (subtotalIdr == null || subtotalIdr.signum() < 0) {
            throw new IllegalArgumentException("subtotalIdr must be >= 0");
        }
        BigDecimal sub = subtotalIdr.setScale(2, RoundingMode.HALF_UP);
        BigDecimal tax = taxIdr == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : taxIdr.setScale(2, RoundingMode.HALF_UP);
        if (tax.signum() < 0) {
            throw new IllegalArgumentException("taxIdr must be >= 0");
        }
        return sub.add(tax).setScale(2, RoundingMode.HALF_UP);
    }

    static List<UUID> selectExportableInvoiceIds(List<UUID> candidateIds, Set<UUID> alreadyExportedIds) {
        if (candidateIds == null || candidateIds.isEmpty()) {
            throw new ConflictException("no unexported issued invoices match");
        }
        LinkedHashSet<UUID> selected = new LinkedHashSet<>();
        for (UUID id : candidateIds) {
            if (id != null && (alreadyExportedIds == null || !alreadyExportedIds.contains(id))) {
                selected.add(id);
            }
        }
        if (selected.isEmpty()) {
            throw new ConflictException("selected invoices have already been exported");
        }
        return List.copyOf(selected);
    }
}
