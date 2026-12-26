package com.bumi.agropastura.commerce;

import com.bumi.agropastura.service.ConflictException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Pure offline math and validation tests for H5 Selling (Slices 14-16). */
class CommerceMathTest {

    @Test
    void weighbridgeNet_computesNetAndPayableKg() {
        var calc = CommerceService.computeWeighbridgeNet(
                new BigDecimal("18500.500"), new BigDecimal("7200.250"), new BigDecimal("150.000"));
        assertEquals(new BigDecimal("11300.250"), calc.netKg());
        assertEquals(new BigDecimal("11150.250"), calc.payableKg());
    }

    @Test
    void weighbridgeNet_allowsZeroTareAndNullDeduction() {
        var calc = CommerceService.computeWeighbridgeNet(new BigDecimal("500"), BigDecimal.ZERO, null);
        assertEquals(new BigDecimal("500.000"), calc.netKg());
        assertEquals(new BigDecimal("500.000"), calc.payableKg());
    }

    @Test
    void weighbridgeNet_rejectsInvalidTareOrExcessDeduction() {
        assertThrows(IllegalArgumentException.class, () ->
                CommerceService.computeWeighbridgeNet(new BigDecimal("100"), new BigDecimal("100"), BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () ->
                CommerceService.computeWeighbridgeNet(new BigDecimal("100"), new BigDecimal("120"), BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () ->
                CommerceService.computeWeighbridgeNet(new BigDecimal("100"), new BigDecimal("40"), new BigDecimal("61")));
        assertThrows(IllegalArgumentException.class, () ->
                CommerceService.computeWeighbridgeNet(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
    }

    @Test
    void orderLineTotal_keepsNullWhenPriceMissing() {
        assertNull(CommerceService.computeOrderLineTotal(new BigDecimal("12.5"), null));
        assertEquals(new BigDecimal("31250.63"),
                CommerceService.computeOrderLineTotal(new BigDecimal("12.5"), new BigDecimal("2500.05")));
        assertThrows(IllegalArgumentException.class, () ->
                CommerceService.computeOrderLineTotal(BigDecimal.ZERO, new BigDecimal("100")));
        assertThrows(IllegalArgumentException.class, () ->
                CommerceService.computeOrderLineTotal(new BigDecimal("1"), new BigDecimal("-5")));
    }

    @Test
    void invoiceTotals_sumsSubtotalAndTaxOrRejectsNegative() {
        assertEquals(new BigDecimal("1110000.00"),
                CommerceService.computeInvoiceTotals(new BigDecimal("1000000"), new BigDecimal("110000")));
        assertEquals(new BigDecimal("500000.00"),
                CommerceService.computeInvoiceTotals(new BigDecimal("500000"), null));
        assertThrows(IllegalArgumentException.class, () ->
                CommerceService.computeInvoiceTotals(null, BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () ->
                CommerceService.computeInvoiceTotals(new BigDecimal("100"), new BigDecimal("-1")));
    }

    @Test
    void exportSelection_deduplicatesAndBlocksAlreadyExported() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();

        List<UUID> picked = CommerceService.selectExportableInvoiceIds(List.of(a, b, a, c), Set.of(b));
        assertEquals(List.of(a, c), picked);

        assertThrows(ConflictException.class, () ->
                CommerceService.selectExportableInvoiceIds(List.of(b), Set.of(b)));
        assertThrows(ConflictException.class, () ->
                CommerceService.selectExportableInvoiceIds(List.of(), Set.of()));
    }
}
