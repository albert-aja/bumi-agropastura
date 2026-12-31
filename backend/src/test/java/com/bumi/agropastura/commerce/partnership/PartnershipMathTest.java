package com.bumi.agropastura.commerce.partnership;

import com.bumi.agropastura.commerce.partnership.PartnershipMath.AdvanceLine;
import com.bumi.agropastura.commerce.partnership.PartnershipMath.ReturnLine;
import com.bumi.agropastura.commerce.partnership.PartnershipMath.SettlementCalc;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PartnershipMathTest {

    @Test
    void computeAdvanceTotal_preservesNullWhenUnitValueMissing() {
        assertNull(PartnershipMath.computeAdvanceTotal(new BigDecimal("10"), null));
        assertEquals(new BigDecimal("350000.00"),
                PartnershipMath.computeAdvanceTotal(new BigDecimal("100"), new BigDecimal("3500")));
    }

    @Test
    void computeBuybackGross_preservesNullWhenPriceMissing() {
        assertNull(PartnershipMath.computeBuybackGross(new BigDecimal("500"), null));
        assertEquals(new BigDecimal("5200000.00"),
                PartnershipMath.computeBuybackGross(new BigDecimal("1000"), new BigDecimal("5200")));
    }

    @Test
    void validateOffspringSplit_checksSumAndBounds() {
        assertDoesNotThrow(() -> PartnershipMath.validateOffspringSplit(2, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> PartnershipMath.validateOffspringSplit(0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> PartnershipMath.validateOffspringSplit(3, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> PartnershipMath.validateOffspringSplit(2, -1, 3));
    }

    @Test
    void intiPlasma_netsBuybackAgainstAdvances_andSupportsNegativeCarryForward() {
        UUID a1 = UUID.randomUUID();
        UUID a2 = UUID.randomUUID();
        UUID r1 = UUID.randomUUID();

        SettlementCalc positive = PartnershipMath.computeSettlement(
                "inti_plasma",
                null,
                List.of(
                        new AdvanceLine(a1, null, new BigDecimal("350000.00")),
                        new AdvanceLine(a2, null, new BigDecimal("850000.00"))),
                List.of(new ReturnLine(r1, null, "harvest_buyback", new BigDecimal("5200000.00"), null, null, null)));
        assertEquals(0, positive.unpricedItemCount());
        assertEquals(new BigDecimal("1200000.00"), positive.totalAdvancesIdr());
        assertEquals(new BigDecimal("5200000.00"), positive.totalGrossReturnsIdr());
        assertEquals(new BigDecimal("4000000.00"), positive.netPartnerEntitlementIdr());
        assertNull(positive.netProfitIdr());

        SettlementCalc negative = PartnershipMath.computeSettlement(
                "inti_plasma",
                null,
                List.of(new AdvanceLine(a1, null, new BigDecimal("2000000.00"))),
                List.of(new ReturnLine(r1, null, "harvest_buyback", new BigDecimal("1500000.00"), null, null, null)));
        assertEquals(new BigDecimal("-500000.00"), negative.netPartnerEntitlementIdr());
    }

    @Test
    void gaduhan_splitsProfitAndOffspring_andKeepsPartnerShareZeroOnLoss() {
        UUID a1 = UUID.randomUUID();
        UUID r1 = UUID.randomUUID();
        UUID r2 = UUID.randomUUID();

        SettlementCalc profit = PartnershipMath.computeSettlement(
                "gaduhan",
                new BigDecimal("50.00"),
                List.of(new AdvanceLine(a1, null, new BigDecimal("1200000.00"))),
                List.of(
                        new ReturnLine(r1, null, "offspring_split", null, 2, 1, 1),
                        new ReturnLine(r2, null, "profit_split", new BigDecimal("5200000.00"), null, null, null)));
        assertEquals(0, profit.unpricedItemCount());
        assertEquals(new BigDecimal("4000000.00"), profit.netProfitIdr());
        assertEquals(new BigDecimal("2000000.00"), profit.partnerShareIdr());
        assertEquals(new BigDecimal("2000000.00"), profit.ownerShareIdr());
        assertEquals(new BigDecimal("2000000.00"), profit.netPartnerEntitlementIdr());
        assertEquals(2, profit.offspringTotalHead());
        assertEquals(1, profit.offspringPartnerHead());
        assertEquals(1, profit.offspringOwnerHead());

        SettlementCalc loss = PartnershipMath.computeSettlement(
                "gaduhan",
                new BigDecimal("50.00"),
                List.of(new AdvanceLine(a1, null, new BigDecimal("3000000.00"))),
                List.of(new ReturnLine(r2, null, "profit_split", new BigDecimal("2000000.00"), null, null, null)));
        assertEquals(new BigDecimal("-1000000.00"), loss.netProfitIdr());
        assertEquals(new BigDecimal("0.00"), loss.partnerShareIdr());
        assertEquals(new BigDecimal("-1000000.00"), loss.ownerShareIdr());
        assertEquals(new BigDecimal("0.00"), loss.netPartnerEntitlementIdr());
    }

    @Test
    void voidedEntriesExcluded_andUnpricedItemsKeepNetNull() {
        UUID a1 = UUID.randomUUID();
        UUID a1Void = UUID.randomUUID();
        UUID a2 = UUID.randomUUID();
        UUID r1 = UUID.randomUUID();

        SettlementCalc afterVoid = PartnershipMath.computeSettlement(
                "inti_plasma",
                null,
                List.of(
                        new AdvanceLine(a1, null, null), // unpriced but voided
                        new AdvanceLine(a1Void, a1, null),
                        new AdvanceLine(a2, null, new BigDecimal("500000.00"))),
                List.of(new ReturnLine(r1, null, "harvest_buyback", new BigDecimal("1500000.00"), null, null, null)));
        assertEquals(1, afterVoid.advanceCount());
        assertEquals(0, afterVoid.unpricedItemCount());
        assertEquals(new BigDecimal("1000000.00"), afterVoid.netPartnerEntitlementIdr());

        SettlementCalc withUnpriced = PartnershipMath.computeSettlement(
                "inti_plasma",
                null,
                List.of(new AdvanceLine(a2, null, null)),
                List.of(new ReturnLine(r1, null, "harvest_buyback", new BigDecimal("1500000.00"), null, null, null)));
        assertEquals(1, withUnpriced.unpricedItemCount());
        assertNull(withUnpriced.totalAdvancesIdr());
        assertEquals(new BigDecimal("1500000.00"), withUnpriced.totalGrossReturnsIdr());
        assertNull(withUnpriced.netPartnerEntitlementIdr());
    }
}
