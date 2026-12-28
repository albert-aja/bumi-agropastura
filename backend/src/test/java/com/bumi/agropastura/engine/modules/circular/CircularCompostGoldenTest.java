package com.bumi.agropastura.engine.modules.circular;

import static org.junit.jupiter.api.Assertions.*;

import com.bumi.agropastura.engine.modules.circular.CircularCompostModule.*;
import com.bumi.agropastura.engine.modules.flora.NutrientUnitConverter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CircularCompostGoldenTest {

    private static final Map<String, FeedstockDefault> DEFAULTS = Map.of(
            "cattle_manure", new FeedstockDefault(0.55, 0.15, 0.45, 20.0),
            "crop_residue", new FeedstockDefault(0.60, 0.10, 0.80, 60.0));

    @Test
    void measuredLines_oxideConversion_curingNLoss_andFieldLossMatchFloraNpk() {
        CompostInput in = new CompostInput(
                0.25, 55.0, 3, 15.0, 35.0, 40.0, 65.0, 0.15, DEFAULTS,
                List.of(new BomFeedLine("l1", "internal_manure", "cattle_manure",
                        1000.0, 1.0, 1.0, 1.0, NutrientUnitConverter.OXIDE, 25.0, 52.0)),
                List.of(
                        new QaSample(LocalDate.of(2026, 12, 1), 58.0, 50.0, null),
                        new QaSample(LocalDate.of(2026, 12, 2), 60.0, 54.0, null),
                        new QaSample(LocalDate.of(2026, 12, 3), 56.0, 48.0, null)));

        CompostOutput out = CircularCompostModule.compute(in);
        assertFalse(out.incomplete());
        assertFalse(out.estimated());
        assertEquals(new BigDecimal("10.0000"), out.inputNKg());
        assertEquals(new BigDecimal("4.3640"), out.inputPKg());
        assertEquals(new BigDecimal("8.3010"), out.inputKKg());
        assertEquals(new BigDecimal("7.5000"), out.curedNKg());
        // N after 15% field loss = 7.5 * 0.85 = 6.3750 kg
        assertEquals(new BigDecimal("6.3750"), out.nOrgAfterFieldLossKg());
        assertTrue(out.thermophilicOk());
        assertEquals(3, out.thermophilicDays());
        assertTrue(out.flags().isEmpty());
    }

    @Test
    void unmeasuredWithFeedstockDefault_setsEstimatedFlag_andQaShortFlags() {
        CompostInput in = new CompostInput(
                0.25, 55.0, 3, 15.0, 35.0, 40.0, 65.0, 0.15, DEFAULTS,
                List.of(new BomFeedLine("l1", "internal_residue", "crop_residue",
                        500.0, null, null, null, null, null, null)),
                List.of(new QaSample(LocalDate.of(2026, 12, 1), 49.0, 30.0, null)));

        CompostOutput out = CircularCompostModule.compute(in);
        assertFalse(out.incomplete());
        assertTrue(out.estimated());
        assertTrue(out.flags().contains(CircularCompostModule.FLAG_MANURE_ESTIMATED));
        assertTrue(out.flags().contains(CircularCompostModule.FLAG_CN_IMBALANCE));
        assertTrue(out.flags().contains(CircularCompostModule.FLAG_THERMOPHILIC_SHORT));
        assertTrue(out.flags().contains(CircularCompostModule.FLAG_MOISTURE_OUT_OF_BAND));
    }

    @Test
    void unmeasuredWithoutDefault_returnsIncompleteNeverZero() {
        CompostInput in = new CompostInput(
                0.25, 55.0, 3, 15.0, 35.0, 40.0, 65.0, 0.15, DEFAULTS,
                List.of(new BomFeedLine("l1", "purchased_booster", null,
                        200.0, null, null, null, null, null, null)),
                List.of());

        CompostOutput out = CircularCompostModule.compute(in);
        assertTrue(out.incomplete());
        assertNull(out.curedNKg());
        assertTrue(out.missing().contains("bom_line_npk"));
        assertTrue(out.missing().contains("cn_ratio"));
    }
}
