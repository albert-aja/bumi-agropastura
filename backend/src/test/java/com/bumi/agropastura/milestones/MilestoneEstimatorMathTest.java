package com.bumi.agropastura.milestones;

import static org.junit.jupiter.api.Assertions.*;

import com.bumi.agropastura.engine.modules.aqua.AquaGrowthModule.GrowthConfig;
import com.bumi.agropastura.engine.modules.aqua.AquaGrowthModule.WeightBand;
import com.bumi.agropastura.milestones.MilestoneDtos.MilestoneEstimateDto;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MilestoneEstimatorMathTest {

    private static final LocalDate AS_OF = LocalDate.of(2026, 12, 31);

    private static final GrowthConfig AQUA_CFG = new GrowthConfig(30, Map.of(
            "CATFISH", List.of(
                    new WeightBand(1.0, 5.0, 8.0, 5.0),
                    new WeightBand(5.0, 20.0, 6.0, 3.5),
                    new WeightBand(20.0, 50.0, 4.0, 2.5),
                    new WeightBand(50.0, 100.0, 3.0, 1.8),
                    new WeightBand(100.0, null, 2.5, 1.2)),
            "VANNAMEI", List.of(
                    new WeightBand(1.0, 3.0, 7.0, 5.0),
                    new WeightBand(3.0, 7.0, 5.0, 3.5),
                    new WeightBand(7.0, 12.0, 4.0, 2.5),
                    new WeightBand(12.0, 20.0, 3.0, 1.8),
                    new WeightBand(20.0, null, 2.2, 1.2))));

    // ------------------------------------------------------------------ Oil palm next round

    @Test
    void oilPalmNextRound_classifiesOverdueDueSoonUpcomingAndMissing() {
        UUID id = UUID.randomUUID();

        MilestoneEstimateDto overdue = MilestoneEstimatorMath.estimateOilPalmNextRound(
                id, "B-01", "North", AS_OF.minusDays(14), 10, AS_OF, true);
        assertEquals(AS_OF.minusDays(4), overdue.estimatedDate());
        assertEquals(-4, overdue.daysRemaining());
        assertEquals("overdue", overdue.status());
        assertTrue(overdue.isPlaceholder());

        MilestoneEstimateDto dueSoon = MilestoneEstimatorMath.estimateOilPalmNextRound(
                id, "B-02", "East", AS_OF.minusDays(8), 10, AS_OF, false);
        assertEquals(AS_OF.plusDays(2), dueSoon.estimatedDate());
        assertEquals(2, dueSoon.daysRemaining());
        assertEquals("due_soon", dueSoon.status());

        MilestoneEstimateDto upcoming = MilestoneEstimatorMath.estimateOilPalmNextRound(
                id, "B-03", "South", AS_OF.minusDays(3), 10, AS_OF, false);
        assertEquals(AS_OF.plusDays(7), upcoming.estimatedDate());
        assertEquals(7, upcoming.daysRemaining());
        assertEquals("upcoming", upcoming.status());

        MilestoneEstimateDto noHistory = MilestoneEstimatorMath.estimateOilPalmNextRound(
                id, "B-04", "New", null, 10, AS_OF, false);
        assertNull(noHistory.estimatedDate());
        assertNull(noHistory.daysRemaining());
        assertEquals("missing_data", noHistory.status());
        assertEquals("no_harvest_history", noHistory.missingReason());

        MilestoneEstimateDto noTrait = MilestoneEstimatorMath.estimateOilPalmNextRound(
                id, "B-05", "NoRot", AS_OF.minusDays(5), null, AS_OF, false);
        assertNull(noTrait.estimatedDate());
        assertEquals("no_rotation_trait", noTrait.missingReason());
    }

    // ------------------------------------------------------------------ Crop harvest (GDD)

    @Test
    void cropHarvest_projectsForwardFromRemainingGddAndHandlesReadyAndMissing() {
        UUID zId = UUID.randomUUID();

        // Remaining = 1150 - 1000 = 150; mean = 15.0 => ceil(150/15) = 10 days from AS_OF - 1 => AS_OF + 9
        MilestoneEstimateDto ok = MilestoneEstimatorMath.estimateCropHarvest(
                zId, "Z-01", "Corn", "Corn", 1150.0, new BigDecimal("1000"),
                AS_OF.minusDays(1), List.of(new BigDecimal("14"), new BigDecimal("15"), new BigDecimal("16")),
                AS_OF, true);
        assertEquals(AS_OF.plusDays(9), ok.estimatedDate());
        assertEquals(9, ok.daysRemaining());
        assertEquals("upcoming", ok.status());
        assertTrue(ok.isPlaceholder());
        assertNotNull(ok.basisSummary());

        // Already open harvest window
        MilestoneEstimateDto ready = MilestoneEstimatorMath.estimateCropHarvest(
                zId, "Z-01", "Corn", "Corn", 1150.0, new BigDecimal("1200"),
                AS_OF.minusDays(1), List.of(), AS_OF, false);
        assertEquals(AS_OF, ready.estimatedDate());
        assertEquals(0, ready.daysRemaining());
        assertEquals("ready", ready.status());

        // Stale GDD (>14d old) -> null
        MilestoneEstimateDto stale = MilestoneEstimatorMath.estimateCropHarvest(
                zId, "Z-01", "Corn", "Corn", 1150.0, new BigDecimal("500"),
                AS_OF.minusDays(15), List.of(new BigDecimal("14"), new BigDecimal("15"), new BigDecimal("16")),
                AS_OF, false);
        assertNull(stale.estimatedDate());
        assertEquals("no_recent_gdd", stale.missingReason());

        // Too few recent days (<3) -> null
        MilestoneEstimateDto sparse = MilestoneEstimatorMath.estimateCropHarvest(
                zId, "Z-01", "Corn", "Corn", 1150.0, new BigDecimal("500"),
                AS_OF, List.of(new BigDecimal("14"), new BigDecimal("15")), AS_OF, false);
        assertNull(sparse.estimatedDate());
        assertEquals("no_recent_gdd", sparse.missingReason());

        // Zero GDD rate -> null
        MilestoneEstimateDto zeroRate = MilestoneEstimatorMath.estimateCropHarvest(
                zId, "Z-01", "Corn", "Corn", 1150.0, new BigDecimal("500"),
                AS_OF, List.of(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO), AS_OF, false);
        assertNull(zeroRate.estimatedDate());
        assertEquals("zero_gdd_rate", zeroRate.missingReason());

        // Missing harvest_window_gdd -> null
        MilestoneEstimateDto noTarget = MilestoneEstimatorMath.estimateCropHarvest(
                zId, "Z-01", "Corn", "Corn", null, new BigDecimal("500"),
                AS_OF, List.of(new BigDecimal("14"), new BigDecimal("15"), new BigDecimal("16")), AS_OF, false);
        assertNull(noTarget.estimatedDate());
        assertEquals("no_harvest_gdd_trait", noTarget.missingReason());
    }

    // ------------------------------------------------------------------ Poultry milestones

    @Test
    void poultryMilestones_layerBroilerAndMissingDatesOrTraits() {
        UUID gId = UUID.randomUUID();

        // Layer with placedOn & hatchSetOn
        List<MilestoneEstimateDto> layer = MilestoneEstimatorMath.estimatePoultryMilestones(
                gId, "LYR-1", "Layer A", "Layer Poultry", "egg",
                AS_OF.minusDays(100), AS_OF.minusDays(7),
                126, 182, 560, 21, AS_OF, true, true);
        assertEquals(4, layer.size());
        assertEquals(AS_OF.plusDays(26), byCode(layer, "poultry_point_of_lay").estimatedDate());
        assertEquals(AS_OF.plusDays(82), byCode(layer, "poultry_peak_lay").estimatedDate());
        assertEquals(AS_OF.plusDays(460), byCode(layer, "poultry_culling").estimatedDate());
        assertEquals(AS_OF.plusDays(14), byCode(layer, "poultry_hatch").estimatedDate());

        // Broiler: culling + hatch only (no lay milestones)
        List<MilestoneEstimateDto> broiler = MilestoneEstimatorMath.estimatePoultryMilestones(
                gId, "BRL-1", "Broiler A", "Broiler Poultry", "meat",
                AS_OF.minusDays(30), null,
                null, null, 35, 21, AS_OF, true, true);
        assertEquals(2, broiler.size());
        assertEquals(AS_OF.plusDays(5), byCode(broiler, "poultry_culling").estimatedDate());
        assertEquals("due_soon", byCode(broiler, "poultry_culling").status());
        assertNull(byCode(broiler, "poultry_hatch").estimatedDate());
        assertEquals("missing_hatch_set_on", byCode(broiler, "poultry_hatch").missingReason());

        // Unassigned poultry flock -> never guesses global profile, stays null
        List<MilestoneEstimateDto> unassigned = MilestoneEstimatorMath.estimatePoultryMilestones(
                gId, "UNK-1", "Unassigned Flock", null, null,
                AS_OF.minusDays(20), null,
                null, null, null, null, AS_OF, false, true);
        assertEquals(1, unassigned.size());
        assertNull(unassigned.get(0).estimatedDate());
        assertEquals("no_poultry_trait", unassigned.get(0).missingReason());

        // Missing placedOn -> dates stay null
        List<MilestoneEstimateDto> noPlaced = MilestoneEstimatorMath.estimatePoultryMilestones(
                gId, "LYR-2", "No Placed", "Layer Poultry", "egg",
                null, null, 126, 182, 560, 21, AS_OF, true, false);
        assertEquals(3, noPlaced.size());
        assertTrue(noPlaced.stream().allMatch(m -> m.estimatedDate() == null));
        assertTrue(noPlaced.stream().allMatch(m -> "missing_placed_on".equals(m.missingReason())));

        // Placed at age 30d -> age-based milestones shift 30d earlier; hatch stays on hatchSetOn + incubationDays
        List<MilestoneEstimateDto> olderFlock = MilestoneEstimatorMath.estimatePoultryMilestones(
                gId, "LYR-3", "Older Pullets", "Layer Poultry", "egg",
                AS_OF.minusDays(100), 30, AS_OF.minusDays(7),
                126, 182, 560, 21, AS_OF, true, true);
        assertEquals(4, olderFlock.size());
        assertEquals(AS_OF.minusDays(4), byCode(olderFlock, "poultry_point_of_lay").estimatedDate());
        assertEquals("overdue", byCode(olderFlock, "poultry_point_of_lay").status());
        assertEquals(AS_OF.plusDays(52), byCode(olderFlock, "poultry_peak_lay").estimatedDate());
        assertEquals(AS_OF.plusDays(430), byCode(olderFlock, "poultry_culling").estimatedDate());
        assertEquals(AS_OF.plusDays(14), byCode(olderFlock, "poultry_hatch").estimatedDate());
        assertTrue(byCode(olderFlock, "poultry_peak_lay").basisSummary().contains("30d"));
    }

    // ------------------------------------------------------------------ Pond target size

    @Test
    void pondTargetSize_multiBandCompoundingAndGuardrails() {
        UUID wId = UUID.randomUUID();

        // CATFISH starting at 40g -> band [20,50) @2.5%/d, [50,100) @1.8%/d, [100,null) @1.2%/d -> target 125g
        MilestoneEstimateDto catfish = MilestoneEstimatorMath.estimatePondTargetSize(
                wId, "POND-1", "Catfish Pond", "AQ-01", "CATFISH", true,
                new BigDecimal("125"), AS_OF.minusDays(2), new BigDecimal("40"), AQUA_CFG, AS_OF, true);
        assertNotNull(catfish);
        assertNotNull(catfish.estimatedDate());
        assertTrue(catfish.daysRemaining() > 0 && catfish.daysRemaining() < 90);
        assertEquals("upcoming", catfish.status());
        assertTrue(catfish.isPlaceholder());

        // Already at or above target
        MilestoneEstimateDto ready = MilestoneEstimatorMath.estimatePondTargetSize(
                wId, "POND-1", "Catfish Pond", "AQ-01", "CATFISH", true,
                new BigDecimal("125"), AS_OF.minusDays(1), new BigDecimal("130"), AQUA_CFG, AS_OF, false);
        assertEquals(AS_OF, ready.estimatedDate());
        assertEquals(0, ready.daysRemaining());
        assertEquals("ready", ready.status());

        // Stale sample (>30d) -> null
        MilestoneEstimateDto stale = MilestoneEstimatorMath.estimatePondTargetSize(
                wId, "POND-1", "Catfish Pond", "AQ-01", "CATFISH", true,
                new BigDecimal("125"), AS_OF.minusDays(31), new BigDecimal("40"), AQUA_CFG, AS_OF, false);
        assertNull(stale.estimatedDate());
        assertEquals("no_recent_sample", stale.missingReason());

        // Missing target harvest weight -> null
        MilestoneEstimateDto noTarget = MilestoneEstimatorMath.estimatePondTargetSize(
                wId, "POND-2", "Grouper Cage", "AQ-02", "KERAPU", true,
                null, AS_OF, new BigDecimal("200"), AQUA_CFG, AS_OF, false);
        assertNull(noTarget.estimatedDate());
        assertEquals("no_target_size_trait", noTarget.missingReason());

        // Missing growth config (KERAPU has no bands in 080)
        MilestoneEstimateDto noCfg = MilestoneEstimatorMath.estimatePondTargetSize(
                wId, "POND-2", "Grouper Cage", "AQ-02", "KERAPU", true,
                new BigDecimal("500"), AS_OF, new BigDecimal("200"), AQUA_CFG, AS_OF, false);
        assertNull(noCfg.estimatedDate());
        assertEquals("no_growth_config", noCfg.missingReason());

        // Non-fed species omitted
        assertNull(MilestoneEstimatorMath.estimatePondTargetSize(
                wId, "RAFT-1", "Seaweed Raft", "AQ-03", "COTTONII", false,
                null, null, null, AQUA_CFG, AS_OF, false));
    }

    // ------------------------------------------------------------------ Forecast filter & sort

    @Test
    void filterAndSortForForecast_keepsOverduePalmDropsOldPoultryAndSortsMissingLast() {
        UUID id = UUID.randomUUID();
        MilestoneEstimateDto overduePalm = MilestoneEstimatorMath.estimateOilPalmNextRound(
                id, "B-01", "Palm", AS_OF.minusDays(35), 10, AS_OF, true); // 25d overdue -> kept
        MilestoneEstimateDto oldPol = new MilestoneEstimateDto(
                "poultry", "poultry_point_of_lay", "herd", id, "L-01", "Layer", null,
                AS_OF.minusDays(20), -20, "overdue", null, true, null); // >14d ago -> dropped
        MilestoneEstimateDto farCrop = new MilestoneEstimateDto(
                "crop", "crop_harvest", "zone", id, "Z-02", "Far", null,
                AS_OF.plusDays(120), 120, "upcoming", null, true, null); // >90d -> dropped
        MilestoneEstimateDto soonPond = new MilestoneEstimateDto(
                "aquaculture", "pond_target_size", "water_unit", id, "P-01", "Pond", null,
                AS_OF.plusDays(15), 15, "upcoming", null, true, null);
        MilestoneEstimateDto missing = new MilestoneEstimateDto(
                "poultry", "poultry_culling", "herd", id, "L-02", "NoDate", null,
                null, null, "missing_data", "missing_placed_on", true, null);

        List<MilestoneEstimateDto> res = MilestoneEstimatorMath.filterAndSortForForecast(
                List.of(missing, farCrop, soonPond, oldPol, overduePalm), AS_OF, 90);
        assertEquals(3, res.size());
        assertEquals("oil_palm_next_round", res.get(0).milestoneCode());
        assertEquals("pond_target_size", res.get(1).milestoneCode());
        assertEquals("missing_data", res.get(2).status());
    }

    private static MilestoneEstimateDto byCode(List<MilestoneEstimateDto> list, String code) {
        return list.stream().filter(m -> code.equals(m.milestoneCode())).findFirst().orElseThrow();
    }
}
