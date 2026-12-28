package com.bumi.agropastura.engine.modules.costing;

import static org.junit.jupiter.api.Assertions.*;

import com.bumi.agropastura.engine.modules.costing.CostingBatchModule.CostingInput;
import com.bumi.agropastura.engine.modules.costing.CostingBatchModule.CostingOutput;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class CostingBatchGoldenTest {

    @Test
    void computesTotal_separateByProduct_breakeven_andGuardrailFlags() {
        CostingOutput out = CostingBatchModule.compute(new CostingInput(
                1000000.0, 500000.0, 200000.0, 100000.0, 150000.0, 50000.0, 0.0,
                200.0,
                1800000.0,
                300000.0, // by-product MUST NOT discount primary cost!
                10500.0,  // below breakeven of 10000 * 1.10 = 11000
                10.0,
                "IDR",
                List.of()));

        assertFalse(out.incomplete());
        assertEquals(new BigDecimal("2000000.00"), out.totalCost());
        assertEquals(new BigDecimal("10000.0000"), out.unitCostPerKg());
        assertEquals(new BigDecimal("11000.0000"), out.breakevenPricePerKg());
        assertEquals(new BigDecimal("300000.00"), out.byProductRevenue());
        assertEquals(new BigDecimal("-200000.00"), out.marginAmount());
        assertTrue(out.flags().contains(CostingBatchModule.FLAG_QUOTE_BELOW_BREAKEVEN));
        assertTrue(out.flags().contains(CostingBatchModule.FLAG_NEGATIVE_MARGIN));
    }

    @Test
    void zeroOutput_skipsUnitCostWithoutDivideByZero() {
        CostingOutput out = CostingBatchModule.compute(new CostingInput(
                500000.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                0.0, null, null, null, 0.0, "IDR", List.of()));

        assertFalse(out.incomplete());
        assertEquals(new BigDecimal("500000.00"), out.totalCost());
        assertNull(out.unitCostPerKg());
        assertNull(out.breakevenPricePerKg());
    }

    @Test
    void missingCostOrReason_returnsIncompleteNeverZero() {
        CostingOutput out = CostingBatchModule.compute(new CostingInput(
                null, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                100.0, 1000000.0, null, null, 0.0, "IDR",
                List.of("unpriced_equipment_logs")));

        assertTrue(out.incomplete());
        assertNull(out.totalCost());
        assertNull(out.unitCostPerKg());
        assertNull(out.breakevenPricePerKg());
        assertTrue(out.missing().contains("unpriced_equipment_logs"));
        assertTrue(out.missing().contains("stock_cost"));
    }
}
