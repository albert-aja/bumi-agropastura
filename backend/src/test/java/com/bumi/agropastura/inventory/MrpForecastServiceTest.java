package com.bumi.agropastura.inventory;

import com.bumi.agropastura.inventory.MrpForecastDtos.MrpDemandLineDto;
import com.bumi.agropastura.inventory.MrpForecastDtos.MrpForecastDto;
import com.bumi.agropastura.inventory.MrpForecastService.*;
import com.bumi.agropastura.livestock.vaccine.VaccinationDtos.DueRowDto;
import com.bumi.agropastura.livestock.vaccine.VaccinationService;
import com.bumi.agropastura.milestones.MilestoneDtos.MilestoneEstimateDto;
import com.bumi.agropastura.milestones.MilestoneEstimatorService;
import com.bumi.agropastura.service.ModuleConfigService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MrpForecastServiceTest {

    private static final LocalDate AS_OF = LocalDate.of(2026, 12, 30);

    @Test
    void clampHorizon_enforces30To180Range() {
        assertEquals(30, MrpForecastService.clampHorizon(5));
        assertEquals(30, MrpForecastService.clampHorizon(30));
        assertEquals(90, MrpForecastService.clampHorizon(90));
        assertEquals(180, MrpForecastService.clampHorizon(180));
        assertEquals(180, MrpForecastService.clampHorizon(365));
    }

    @Test
    void fertilizer_projectsUnlinkedNutrientDemandWithoutGuessingSku() {
        List<NutrientGap> gaps = List.of(
                new NutrientGap("Block A", "2027-Q1", AS_OF.plusDays(10), AS_OF.plusDays(100),
                        "oxide", new BigDecimal("120"), new BigDecimal("40"), new BigDecimal("80")),
                new NutrientGap("Block B", "2027-Q1", AS_OF.minusDays(5), AS_OF.plusDays(60),
                        "oxide", new BigDecimal("30"), BigDecimal.ZERO, new BigDecimal("20"))
        );

        List<MrpDemandLineDto> lines = MrpForecastService.projectFertilizer(gaps, AS_OF);

        assertEquals(3, lines.size());
        MrpDemandLineDto n = lines.stream().filter(l -> "kg N".equals(l.unit())).findFirst().orElseThrow();
        assertEquals("unlinked", n.status());
        assertNull(n.itemId());
        assertNull(n.availableStockQty());
        assertNull(n.shortfallQty());
        assertNull(n.estimatedShortfallCost());
        assertEquals(new BigDecimal("150.00"), n.projectedDemandQty());
        assertEquals(AS_OF, n.earliestNeedDate());
        assertEquals(2, n.sources().size());

        MrpDemandLineDto p = lines.stream().filter(l -> "kg P2O5".equals(l.unit())).findFirst().orElseThrow();
        assertEquals(new BigDecimal("40.00"), p.projectedDemandQty());
        assertEquals(AS_OF.plusDays(10), p.earliestNeedDate());
    }

    @Test
    void livestockFeed_computesShortfallDaysOfSupplyAndCostMasking() {
        UUID feedId = UUID.randomUUID();
        UUID herdId = UUID.randomUUID();
        List<FeedPlanRow> plans = List.of(
                new FeedPlanRow(herdId, "Dairy A", feedId, "Dairy Concentrate", "kg",
                        new BigDecimal("5.0"), 10) // 50 kg/day
        );
        // StockSnapshot already excludes expired/held lots and reservations from availableQty
        Map<UUID, StockSnapshot> stock = Map.of(
                feedId, new StockSnapshot(feedId, "FD-1", "Dairy Concentrate", "kg",
                        new BigDecimal("1000.00"), new BigDecimal("250.00"), new BigDecimal("4000.00"))
        );

        // Supervisor (exposeCost = false): cost MUST be null
        List<MrpDemandLineDto> supLines = MrpForecastService.projectLivestockFeed(plans, stock, 90, AS_OF, false);
        assertEquals(1, supLines.size());
        MrpDemandLineDto sup = supLines.get(0);
        assertEquals("shortfall", sup.status());
        assertEquals(new BigDecimal("4500.00"), sup.projectedDemandQty());
        assertEquals(new BigDecimal("1000.00"), sup.availableStockQty());
        assertEquals(new BigDecimal("250.00"), sup.heldStockQty());
        assertEquals(new BigDecimal("3500.00"), sup.shortfallQty());
        assertEquals(20, sup.daysOfSupply());
        assertEquals(AS_OF.plusDays(20), sup.earliestNeedDate());
        assertNull(sup.estimatedShortfallCost());

        // Manager (exposeCost = true): 3500 * 4000 = 14,000,000
        List<MrpDemandLineDto> mgrLines = MrpForecastService.projectLivestockFeed(plans, stock, 90, AS_OF, true);
        assertEquals(new BigDecimal("14000000"), mgrLines.get(0).estimatedShortfallCost());

        // 30-day horizon: 1500 demand - 1000 avail = 500 shortfall
        List<MrpDemandLineDto> d30 = MrpForecastService.projectLivestockFeed(plans, stock, 30, AS_OF, true);
        assertEquals(new BigDecimal("1500.00"), d30.get(0).projectedDemandQty());
        assertEquals(new BigDecimal("500.00"), d30.get(0).shortfallQty());
    }

    @Test
    void livestockFeed_zeroHeadCountStaysInsufficientData() {
        UUID feedId = UUID.randomUUID();
        List<FeedPlanRow> plans = List.of(
                new FeedPlanRow(UUID.randomUUID(), "Empty Pen", feedId, "Silage", "kg",
                        new BigDecimal("3.0"), 0)
        );
        List<MrpDemandLineDto> lines = MrpForecastService.projectLivestockFeed(plans, Map.of(), 90, AS_OF, false);
        assertEquals(1, lines.size());
        assertEquals("insufficient_data", lines.get(0).status());
        assertNull(lines.get(0).projectedDemandQty());
        assertNull(lines.get(0).shortfallQty());
    }

    @Test
    void aquaFeed_skipsNonFedBivalvesAndFlagsPlaceholderConfig() {
        GrowthConfig cfg = new GrowthConfig(Map.of(
                "CATFISH", List.of(new GrowthBand(BigDecimal.ONE, BigDecimal.valueOf(50), new BigDecimal("4.0")))
        ), true);
        List<AquaFeedRow> cohorts = List.of(
                new AquaFeedRow(UUID.randomUUID(), "POND-1", "CATFISH", "Lele", true,
                        AS_OF, AS_OF.plusDays(60), new BigDecimal("100.0"), 2500L, "active"),
                new AquaFeedRow(UUID.randomUUID(), "RAFT-1", "OYSTER", "Tiram", false,
                        AS_OF, AS_OF.plusDays(60), new BigDecimal("50.0"), 1000L, "active")
        );

        List<MrpDemandLineDto> lines = MrpForecastService.projectAquaFeed(cohorts, cfg, AS_OF, AS_OF.plusDays(90));
        assertEquals(1, lines.size());
        MrpDemandLineDto l = lines.get(0);
        assertEquals("unlinked", l.status());
        assertTrue(l.isPlaceholder());
        // 100 kg * 4% * 60 days = 240 kg
        assertEquals(new BigDecimal("240.00"), l.projectedDemandQty());
        assertEquals(List.of("POND-1"), l.sources());
    }

    @Test
    void vaccines_handlesLinkedShortfallAndUnlinkedSchedules() {
        UUID pmkItemId = UUID.randomUUID();
        List<DueRowDto> rows = List.of(
                new DueRowDto("PMK", UUID.randomUUID(), "Herd 1", null, null, "repeat",
                        AS_OF.plusDays(15), "DUE", 5, 20, null, null),
                new DueRowDto("LSD", UUID.randomUUID(), "Herd 2", null, null, "first",
                        AS_OF.minusDays(2), "OVERDUE", 0, 10, null, null),
                new DueRowDto("PMK", UUID.randomUUID(), "Herd 3", null, null, "repeat",
                        AS_OF.plusDays(5), "UP_TO_DATE", 10, 10, null, null),
                new DueRowDto("PMK", UUID.randomUUID(), "Herd 4", null, null, "repeat",
                        AS_OF.plusDays(120), "DUE", 0, 10, null, null)
        );
        Map<String, UUID> itemByDisease = Map.of("PMK", pmkItemId);
        Map<UUID, StockSnapshot> stock = Map.of(
                pmkItemId, new StockSnapshot(pmkItemId, "VAC-PMK", "PMK Vaccine", "dose",
                        new BigDecimal("10.00"), new BigDecimal("5.00"), new BigDecimal("25000.00"))
        );

        // 90-day horizon excludes Herd 4 (120d)
        List<MrpDemandLineDto> d90 = MrpForecastService.projectVaccineRows(AS_OF, 90, rows, itemByDisease, stock, true);
        assertEquals(2, d90.size());
        MrpDemandLineDto pmk90 = d90.stream().filter(l -> pmkItemId.equals(l.itemId())).findFirst().orElseThrow();
        assertEquals("shortfall", pmk90.status());
        assertEquals(new BigDecimal("15.00"), pmk90.projectedDemandQty());
        assertEquals(new BigDecimal("10.00"), pmk90.availableStockQty());
        assertEquals(new BigDecimal("5.00"), pmk90.heldStockQty());
        assertEquals(new BigDecimal("5.00"), pmk90.shortfallQty());
        assertEquals(new BigDecimal("125000"), pmk90.estimatedShortfallCost());

        MrpDemandLineDto lsd = d90.stream().filter(l -> l.itemId() == null).findFirst().orElseThrow();
        assertEquals("unlinked", lsd.status());
        assertNull(lsd.shortfallQty());
        assertEquals(new BigDecimal("10.00"), lsd.projectedDemandQty());

        // 180-day horizon includes Herd 4 -> 25 doses needed
        List<MrpDemandLineDto> d180 = MrpForecastService.projectVaccineRows(AS_OF, 180, rows, itemByDisease, stock, false);
        MrpDemandLineDto pmk180 = d180.stream().filter(l -> pmkItemId.equals(l.itemId())).findFirst().orElseThrow();
        assertEquals(new BigDecimal("25.00"), pmk180.projectedDemandQty());
        assertNull(pmk180.estimatedShortfallCost());
    }

    @Test
    void seedlings_comparesReplantingPlansAgainstNurseryAndFlagsPlannedBatches() {
        UUID nurseryId = UUID.randomUUID();
        List<ReplantRow> replants = List.of(
                new ReplantRow(UUID.randomUUID(), "RP-01", 2027, 500, nurseryId, "NB-1", 320),
                new ReplantRow(UUID.randomUUID(), "RP-02", 2027, 200, null, null, null)
        );
        List<PlannedBatchRow> batches = List.of(
                new PlannedBatchRow(UUID.randomUUID(), "Zone 1 (2027-01-20)", AS_OF.plusDays(21))
        );

        List<MrpDemandLineDto> lines = MrpForecastService.projectCropSeedlings(
                replants, batches, AS_OF, AS_OF.plusDays(90));
        assertEquals(3, lines.size());

        MrpDemandLineDto linked = lines.stream().filter(l -> nurseryId.equals(l.itemId())).findFirst().orElseThrow();
        assertEquals("shortfall", linked.status());
        assertEquals(new BigDecimal("180.00"), linked.shortfallQty());

        MrpDemandLineDto unlinked = lines.stream().filter(l -> "unlinked".equals(l.status())).findFirst().orElseThrow();
        assertEquals(new BigDecimal("200.00"), unlinked.projectedDemandQty());
        assertNull(unlinked.shortfallQty());

        MrpDemandLineDto insuff = lines.stream().filter(l -> "insufficient_data".equals(l.status())).findFirst().orElseThrow();
        assertNull(insuff.projectedDemandQty());
    }

    @Test
    void forecast_omitsDisabledOrgModulesCleanly() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ModuleConfigService modules = mock(ModuleConfigService.class);
        VaccinationService vaccinations = mock(VaccinationService.class);
        MilestoneEstimatorService milestones = mock(MilestoneEstimatorService.class);
        MrpForecastService service = new MrpForecastService(jdbc, modules, vaccinations,
                mock(com.bumi.agropastura.livestock.RationStageReader.class), milestones);

        UUID farmId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        when(milestones.forFarmForecast(eq(farmId), eq(orgId), any(LocalDate.class), eq(90))).thenReturn(List.of());
        when(jdbc.queryForObject(eq("select timezone from farms where id = ?"), eq(String.class), eq(farmId)))
                .thenReturn("Asia/Jakarta");
        when(modules.isEnabled(orgId, "crop_plantation")).thenReturn(false);
        when(modules.isEnabled(orgId, "livestock")).thenReturn(false);
        when(modules.isEnabled(orgId, "aquaculture")).thenReturn(false);
        when(modules.isEnabled(orgId, "ag_business")).thenReturn(false);

        MrpForecastDto dto = service.forecast(farmId, orgId, 90, true);
        assertEquals(90, dto.horizonDays());
        assertEquals(0, dto.totalItemsEvaluated());
        assertEquals(0, dto.shortfallCount());
        assertEquals(0, dto.unlinkedCount());
        assertNull(dto.estimatedTotalShortfallCost());
        assertTrue(dto.lines().isEmpty());
        assertTrue(dto.milestones().isEmpty());
        verifyNoInteractions(vaccinations);
    }

    @Test
    void forecast_includesMilestonesFromEstimator() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ModuleConfigService modules = mock(ModuleConfigService.class);
        VaccinationService vaccinations = mock(VaccinationService.class);
        MilestoneEstimatorService milestones = mock(MilestoneEstimatorService.class);
        UUID farmId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        MilestoneEstimateDto est = new MilestoneEstimateDto(
                "oil_palm", "oil_palm_next_round", "block", UUID.randomUUID(),
                "B-01", "North", null, AS_OF.plusDays(4), 4, "upcoming", null, true, "10d rotation");
        when(jdbc.queryForObject(eq("select timezone from farms where id = ?"), eq(String.class), eq(farmId)))
                .thenReturn("Asia/Jakarta");
        when(modules.isEnabled(any(), any())).thenReturn(false);
        when(milestones.forFarmForecast(eq(farmId), eq(orgId), any(LocalDate.class), eq(90)))
                .thenReturn(List.of(est));

        MrpForecastService service = new MrpForecastService(jdbc, modules, vaccinations,
                mock(com.bumi.agropastura.livestock.RationStageReader.class), milestones);
        MrpForecastDto dto = service.forecast(farmId, orgId, 90, false);
        assertEquals(1, dto.milestones().size());
        assertEquals("oil_palm_next_round", dto.milestones().get(0).milestoneCode());
    }
}
