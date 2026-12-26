package com.bumi.agropastura.harvest;

import com.bumi.agropastura.harvest.DeliveryMath.PayStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class DeliveryMathTest {

    static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    @Test
    void pays() {
        BigDecimal payable = DeliveryMath.payableKg(bd("5720"), bd("150"));
        assertEquals(0, bd("5570").compareTo(payable));
        assertEquals(bd("13925000.00"), DeliveryMath.amount(payable, bd("2500")));
        assertEquals(PayStatus.PRICED, DeliveryMath.status(bd("5720"), bd("150"), bd("2500")));
    }

    @Test
    void roundsHalfUp() {
        assertEquals(bd("2.50"), DeliveryMath.amount(bd("1.001"), bd("2.5000")));
    }

    @Test
    void roundsHalfUp_atHalf() {
        assertEquals(bd("2.51"), DeliveryMath.amount(bd("1"), bd("2.5050")));
    }

    @Test
    void zeroCutIsKnown() {
        BigDecimal payable = DeliveryMath.payableKg(bd("5000"), bd("0"));
        assertEquals(0, bd("5000").compareTo(payable));
        assertEquals(bd("10000000.00"), DeliveryMath.amount(payable, bd("2000")));
        assertEquals(PayStatus.PRICED, DeliveryMath.status(bd("5000"), bd("0"), bd("2000")));
    }

    @Test
    void blankCut_hasNoPay() {
        assertEquals(PayStatus.NO_DEDUCTION, DeliveryMath.status(bd("5000"), null, bd("2000")));
        assertNull(DeliveryMath.payableKg(bd("5000"), null));
        assertNull(DeliveryMath.amount(null, bd("2000")));
    }

    @Test
    void noPrice() {
        assertEquals(PayStatus.NO_PRICE, DeliveryMath.status(bd("5000"), bd("0"), null));
        assertEquals(0, bd("5000").compareTo(DeliveryMath.payableKg(bd("5000"), bd("0"))));
        assertNull(DeliveryMath.amount(bd("5000"), null));
    }

    @Test
    void noTicket() {
        assertEquals(PayStatus.NO_TICKET, DeliveryMath.status(null, null, bd("2000")));
    }
}
