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

    @Test
    void fertilizer_mappedNpkComputesProductKgCeilSacksOxideConversionAndMasksCost() {
        UUID ureaId = UUID.randomUUID();
        UUID sp36Id = UUID.randomUUID();
        UUID mopId = UUID.randomUUID();

        List<NutrientGap> gaps = List.of(
                // 46 kg N, 43.64 kg P2O5 (= 19.0445 kg elem P), 60 kg K2O (= 49.806 kg elem K)
                new NutrientGap("Block A", "2027-Q1", AS_OF.plusDays(10), AS_OF.plusDays(100),
                        "oxide", new BigDecimal("46"), new BigDecimal("43.64"), new BigDecimal("60"))
        );

        Map<String, NutrientItemMapping> mappings = Map.of(
                // Urea 46% N, 50 kg sacks -> 100 kg needed (2 sacks)
                "N", new NutrientItemMapping("N", ureaId, "UREA", "Urea 46%", "kg",
                        new BigDecimal("46.0"), "element", new BigDecimal("50"), null),
                // SP-36 36% P2O5 (oxide) -> elem % = 36 * 0.4364 = 15.7104% P; sack weight null -> sacks null
                "P", new NutrientItemMapping("P", sp36Id, "SP36", "SP-36", "kg",
                        new BigDecimal("36.0"), "oxide", null, null),
                // MOP 60% K2O (oxide) -> elem % = 60 * 0.8301 = 49.806% K -> 100 kg product; 50 kg sacks
                "K", new NutrientItemMapping("K", mopId, "MOP", "MOP KCl", "kg",
                        new BigDecimal("60.0"), "oxide", new BigDecimal("50"), null)
        );

        Map<UUID, StockSnapshot> stock = Map.of(
                ureaId, new StockSnapshot(ureaId, "UREA", "Urea 46%", "kg",
                        new BigDecimal("20.00"), new BigDecimal("10.00"), new BigDecimal("3000")),
                sp36Id, new StockSnapshot(sp36Id, "SP36", "SP-36", "kg",
                        new BigDecimal("0.00"), BigDecimal.ZERO, new BigDecimal("3500")),
                mopId, new StockSnapshot(mopId, "MOP", "MOP KCl", "kg",
                        new BigDecimal("120.00"), BigDecimal.ZERO, new BigDecimal("4500"))
        );

        // Manager (exposeCost = true)
        List<MrpDemandLineDto> mgr = MrpForecastService.projectFertilizer(gaps, AS_OF, mappings, stock, true);
        assertEquals(3, mgr.size());

        MrpDemandLineDto n = mgr.stream().filter(l -> "N".equals(l.nutrientCode())).findFirst().orElseThrow();
        assertEquals("shortfall", n.status());
        assertEquals(ureaId, n.itemId());
        assertEquals(new BigDecimal("100.00"), n.projectedDemandQty());
        assertEquals(new BigDecimal("20.00"), n.availableStockQty());
        assertEquals(new BigDecimal("10.00"), n.heldStockQty());
        assertEquals(new BigDecimal("80.00"), n.shortfallQty());
        assertEquals(new BigDecimal("2"), n.projectedSacks());
        // shortfall 80 kg / 50 kg sack = 1.6 -> ceil = 2 sacks
        assertEquals(new BigDecimal("2"), n.shortfallSacks());
        assertEquals(new BigDecimal("240000"), n.estimatedShortfallCost());

        // P2O5 demand / P2O5 % = 43.64 / 0.36 = 121.22 kg SP-36; null sack weight -> sacks stay null
        MrpDemandLineDto p = mgr.stream().filter(l -> "P".equals(l.nutrientCode())).findFirst().orElseThrow();
        assertEquals("shortfall", p.status());
        assertEquals(new BigDecimal("121.22"), p.projectedDemandQty());
        assertNull(p.projectedSacks());
        assertNull(p.availableSacks());
        assertNull(p.shortfallSacks());

        // K2O demand / K2O % = 60 / 0.60 = 100.00 kg MOP; 120 kg available -> ok, 0 shortfall sacks
        MrpDemandLineDto k = mgr.stream().filter(l -> "K".equals(l.nutrientCode())).findFirst().orElseThrow();
        assertEquals("ok", k.status());
        assertEquals(new BigDecimal("100.00"), k.projectedDemandQty());
        assertEquals(new BigDecimal("0.00"), k.shortfallQty());
        assertEquals(new BigDecimal("2"), k.projectedSacks());
        assertEquals(BigDecimal.ZERO, k.shortfallSacks());
        assertNull(k.estimatedShortfallCost());

        // Supervisor (exposeCost = false): shortfall cost MUST be null
        List<MrpDemandLineDto> sup = MrpForecastService.projectFertilizer(gaps, AS_OF, mappings, stock, false);
        MrpDemandLineDto nSup = sup.stream().filter(l -> "N".equals(l.nutrientCode())).findFirst().orElseThrow();
        assertNull(nSup.estimatedShortfallCost());
    }

    @Test
    void fertilizer_zeroOrNullMappedPctStaysInsufficientDataNeverInfinity() {
        UUID badItemId = UUID.randomUUID();
        List<NutrientGap> gaps = List.of(
                new NutrientGap("Block A", "2027-Q1", AS_OF, AS_OF.plusDays(60),
                        "element", new BigDecimal("50"), new BigDecimal("20"), BigDecimal.ZERO)
        );
        Map<String, NutrientItemMapping> mappings = Map.of(
                "N", new NutrientItemMapping("N", badItemId, "ZERO", "Zero N", "kg",
                        BigDecimal.ZERO, "element", new BigDecimal("50"), null),
                "P", new NutrientItemMapping("P", badItemId, "NULL", "Null P", "kg",
                        null, "element", new BigDecimal("50"), null)
        );

        List<MrpDemandLineDto> lines = MrpForecastService.projectFertilizer(gaps, AS_OF, mappings, Map.of(), true);
        assertEquals(2, lines.size());
        for (MrpDemandLineDto l : lines) {
            assertEquals("insufficient_data", l.status());
            assertNull(l.projectedDemandQty());
            assertNull(l.shortfallQty());
            assertNull(l.projectedSacks());
            assertNull(l.shortfallSacks());
        }
    }

    @Test
    void upsertNutrientItemMapping_rejectsCrossOrgOrMissingPct() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ModuleConfigService modules = mock(ModuleConfigService.class);
        VaccinationService vaccinations = mock(VaccinationService.class);
        MilestoneEstimatorService milestones = mock(MilestoneEstimatorService.class);
        MrpForecastService service = new MrpForecastService(jdbc, modules, vaccinations,
                mock(com.bumi.agropastura.livestock.RationStageReader.class), milestones);

        UUID orgId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID foreignItemId = UUID.randomUUID();

        // Cross-org item returns empty list -> 400
        when(jdbc.query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), eq(foreignItemId), eq(orgId)))
                .thenReturn(List.of());
        org.springframework.web.server.ResponseStatusException ex1 = assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> service.upsertNutrientItemMapping(orgId, userId, "N",
                        new MrpForecastDtos.NutrientItemMappingRequest(foreignItemId, new BigDecimal("50"))));
        assertEquals(400, ex1.getStatusCode().value());

        // Zero percentage -> 400
        when(jdbc.query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), eq(foreignItemId), eq(orgId)))
                .thenReturn(List.of(BigDecimal.ZERO));
        org.springframework.web.server.ResponseStatusException ex2 = assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> service.upsertNutrientItemMapping(orgId, userId, "P",
                        new MrpForecastDtos.NutrientItemMappingRequest(foreignItemId, new BigDecimal("50"))));
        assertEquals(400, ex2.getStatusCode().value());
    }
}
