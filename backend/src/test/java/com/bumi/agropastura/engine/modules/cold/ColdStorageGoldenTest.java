package com.bumi.agropastura.engine.modules.cold;

import static org.junit.jupiter.api.Assertions.*;

import com.bumi.agropastura.engine.modules.cold.ColdHeatLoadModule.*;
import com.bumi.agropastura.engine.modules.cold.ColdStorageModule.*;
import com.bumi.agropastura.engine.modules.cold.ColdUnitCostModule.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class ColdStorageGoldenTest {

    @Test
    void heatLoad_computesPsychrometricInfiltration_latentPulldown_andCapacityFlags() {
        HeatLoadInput in = new HeatLoadInput(
                100.0,
                List.of(new SurfaceSpec("wall", 0.35, 120.0), new SurfaceSpec("roof", 0.30, 50.0)),
                -2.0,
                85.0,
                30.0,
                75.0,
                false,
                4000.0,
                18.0,
                10.0,
                300.0,
                12.0,
                4.0,
                1.25,
                101.325,
                List.of(new ProductEntry("lot-1", 500.0, 20.0, 3.5, 1.9, 235.0, -1.5)));

        HeatLoadOutput out = ColdHeatLoadModule.compute(in);
        assertFalse(out.incomplete());
        // Q_trans = (0.35*120 + 0.30*50) * (30 - (-2)) = (42 + 15) * 32 = 1824.00 W
        assertEquals(new BigDecimal("1824.00"), out.qTransW());
        assertTrue(out.qInfW().doubleValue() > 100.0, "psychrometric infiltration must be multiplied by 1000 J/kJ");
        assertTrue(out.qProductDayKwh().doubleValue() > 40.0, "must include latent freezing load");
        assertTrue(out.flags().contains(ColdHeatLoadModule.FLAG_CAPACITY_SHORT));
        assertTrue(out.flags().contains(ColdHeatLoadModule.FLAG_PULLDOWN_SHORT));
    }

    @Test
    void storage_computesMkt_suppressesDefrost_andEnforcesNoDoubleShrink() {
        LocalDate today = LocalDate.of(2026, 12, 28);
        StorageInput in = new StorageInput(
                today,
                0.0, 4.0, 85.0,
                ColdStorageModule.DEFAULT_DELTA_H_KJ_MOL,
                30.0,
                0.8,
                false,
                List.of(new DefrostWindow(LocalTime.of(3, 0), 60)),
                List.of(
                        new HourlyReading(LocalTime.of(2, 0), 2.0, 88.0, 0.0),
                        new HourlyReading(LocalTime.of(3, 30), 7.0, 88.0, 0.0), // inside defrost window
                        new HourlyReading(LocalTime.of(4, 0), 2.0, 88.0, 0.0)),
                List.of(
                        // Entered today -> NO shrink today
                        new ActiveLot("lot-new", today, 200.0, 0.002, 14, 0.0, 4.0, 85.0),
                        // Entered 12 days ago -> shrink = 100 * 0.002 = 0.200 kg + aging warn (12 >= floor(14*0.8)=11)
                        new ActiveLot("lot-old", today.minusDays(12), 100.0, 0.002, 14, 0.0, 4.0, 85.0)));

        StorageOutput out = ColdStorageModule.compute(in);
        assertFalse(out.incomplete());
        assertEquals(1, out.defrostExcursionHours());
        assertEquals(0, out.nonDefrostExcursionHours());
        assertTrue(out.flags().contains(ColdStorageModule.FLAG_DEFROST_NORMAL));
        assertFalse(out.flags().contains(ColdStorageModule.FLAG_TEMP_OUT_OF_BAND));
        assertTrue(out.flags().contains(ColdStorageModule.FLAG_HOLD_AGING_WARN));
        assertTrue(out.mktC().doubleValue() > 3.6, "MKT must weight higher excursion temperature more heavily");
        assertEquals(new BigDecimal("0.200"), out.totalShrinkKg());
        LotShrinkPosting newPost = out.shrinkPostings().stream().filter(p -> p.lotId().equals("lot-new")).findFirst().orElseThrow();
        assertEquals(new BigDecimal("0.000"), newPost.shrinkKg());
    }

    @Test
    void unitCost_allocatesMassDay_handlesEmptyRoom_andReturnsIncompleteWhenMissing() {
        UnitCostOutput alloc = ColdUnitCostModule.compute(new UnitCostInput(
                100.0, 1500.0, 50000.0, 100000.0, "IDR",
                List.of(new LotMass("a", 300.0), new LotMass("b", 100.0))));
        assertFalse(alloc.incomplete());
        assertEquals(new BigDecimal("300000.00"), alloc.totalDailyCost());
        assertEquals(new BigDecimal("750.0000"), alloc.avgCostPerKgDay());
        assertEquals(new BigDecimal("225000.00"), alloc.lotAllocations().get(0).allocatedCost());
        assertEquals(new BigDecimal("75000.00"), alloc.lotAllocations().get(1).allocatedCost());

        UnitCostOutput empty = ColdUnitCostModule.compute(new UnitCostInput(
                20.0, 1500.0, 50000.0, 0.0, "IDR", List.of()));
        assertFalse(empty.incomplete());
        assertEquals(new BigDecimal("80000.00"), empty.totalDailyCost());
        assertTrue(empty.lotAllocations().isEmpty());
        assertTrue(empty.flags().contains(ColdUnitCostModule.FLAG_ROOM_EMPTY));

        UnitCostOutput missing = ColdUnitCostModule.compute(new UnitCostInput(
                null, 1500.0, 0.0, 0.0, "IDR", List.of()));
        assertTrue(missing.incomplete());
        assertTrue(missing.missing().contains("kwh_day"));
    }

    @Test
    void storage_unconfiguredBandSkipsOutOfBandJudgmentForFreezerAndProduceRoom() {
        LocalDate today = LocalDate.of(2026, 12, 28);
        // Freezer at -18 C with no configured target band -> must NOT be judged against 0-4 C
        StorageInput freezer = new StorageInput(
                today,
                null, null, null,
                ColdStorageModule.DEFAULT_DELTA_H_KJ_MOL,
                30.0,
                0.8,
                false,
                List.of(),
                List.of(new HourlyReading(LocalTime.of(10, 0), -18.0, 80.0, 0.0)),
                List.of());
        StorageOutput freezerOut = ColdStorageModule.compute(freezer);
        assertFalse(freezerOut.incomplete());
        assertEquals(0, freezerOut.nonDefrostExcursionHours());
        assertEquals(0, freezerOut.defrostExcursionHours());
        assertFalse(freezerOut.flags().contains(ColdStorageModule.FLAG_TEMP_OUT_OF_BAND));
        assertTrue(freezerOut.missing().contains("target_temp_band"));
        assertNotNull(freezerOut.mktC());

        // Produce room at 12 C with no configured target band -> must NOT be judged against 0-4 C
        StorageInput produce = new StorageInput(
                today,
                null, null, null,
                ColdStorageModule.DEFAULT_DELTA_H_KJ_MOL,
                30.0,
                0.8,
                false,
                List.of(),
                List.of(new HourlyReading(LocalTime.of(10, 0), 12.0, 90.0, 0.0)),
                List.of());
        StorageOutput produceOut = ColdStorageModule.compute(produce);
        assertFalse(produceOut.incomplete());
        assertEquals(0, produceOut.nonDefrostExcursionHours());
        assertEquals(0, produceOut.defrostExcursionHours());
        assertFalse(produceOut.flags().contains(ColdStorageModule.FLAG_TEMP_OUT_OF_BAND));
        assertTrue(produceOut.missing().contains("target_temp_band"));
        assertNotNull(produceOut.mktC());
    }
}
