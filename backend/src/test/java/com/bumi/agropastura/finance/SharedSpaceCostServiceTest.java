package com.bumi.agropastura.finance;

import com.bumi.agropastura.finance.SharedSpaceCostDtos.SharedSpaceLayerDto;
import com.bumi.agropastura.finance.SharedSpaceCostDtos.SharedSpaceLayerRequest;
import com.bumi.agropastura.finance.SharedSpaceCostDtos.SharedSpaceRuleRequest;
import com.bumi.agropastura.finance.SharedSpaceCostService.AllocationResult;
import com.bumi.agropastura.finance.SharedSpaceCostService.LayerInput;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class SharedSpaceCostServiceTest {

    private static final UUID FARM = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID USER = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID REF = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID L1 = UUID.fromString("00000000-0000-0000-0000-000000000101");
    private static final UUID L2 = UUID.fromString("00000000-0000-0000-0000-000000000102");
    private static final UUID L3 = UUID.fromString("00000000-0000-0000-0000-000000000103");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void silvopasture_weightPct_allocatesExactlyAndSumsToPool() {
        List<LayerInput> layers = List.of(
                new LayerInput(L1, "Oil palm canopy", "batch", L1, "B-01", new BigDecimal("60"), null, "%", false),
                new LayerInput(L2, "Cattle herd", "herd", L2, "H-01", new BigDecimal("25"), null, "%", false),
                new LayerInput(L3, "Free-range poultry", "herd", L3, "H-02", new BigDecimal("15"), null, "%", false)
        );

        AllocationResult res = SharedSpaceCostService.allocatePool("weight_pct", new BigDecimal("1000000.00"), layers);
        assertFalse(res.incomplete());
        assertFalse(res.isEstimated());
        assertTrue(res.missing().isEmpty());
        assertEquals(new BigDecimal("1000000.00"), res.allocatedTotalIdr());
        assertEquals(new BigDecimal("600000.00"), res.layers().get(0).allocatedCostIdr());
        assertEquals(new BigDecimal("250000.00"), res.layers().get(1).allocatedCostIdr());
        assertEquals(new BigDecimal("150000.00"), res.layers().get(2).allocatedCostIdr());
    }

    @Test
    void minaPadi_areaShare_splitsEvenlyWithRemainderAdjustment() {
        List<LayerInput> layers = List.of(
                new LayerInput(L1, "Rice paddy", "batch", L1, "RICE-1", null, new BigDecimal("3000"), "m2", false),
                new LayerInput(L2, "Tilapia cohort", "aqua_cohort", L2, "FISH-1", null, new BigDecimal("1000"), "m2", false),
                new LayerInput(L3, "Duck flock", "herd", L3, "DUCK-1", null, new BigDecimal("1000"), "m2", false)
        );

        AllocationResult res = SharedSpaceCostService.allocatePool("area_share", new BigDecimal("100.00"), layers);
        assertFalse(res.incomplete());
        assertEquals(new BigDecimal("100.00"), res.allocatedTotalIdr());
        assertEquals(new BigDecimal("60.00"), res.layers().get(0).allocatedCostIdr());
        assertEquals(new BigDecimal("20.00"), res.layers().get(1).allocatedCostIdr());
        assertEquals(new BigDecimal("20.00"), res.layers().get(2).allocatedCostIdr());
    }

    @Test
    void polyculturePond_biomassShare_marksEstimatedWhenModeled() {
        List<LayerInput> layers = List.of(
                new LayerInput(L1, "Tilapia surface", "aqua_cohort", L1, "TIL-1", null, new BigDecimal("120"), "kg", true),
                new LayerInput(L2, "Catfish bottom", "aqua_cohort", L2, "CAT-1", null, new BigDecimal("80"), "kg", true)
        );

        AllocationResult res = SharedSpaceCostService.allocatePool("biomass_share", new BigDecimal("500000.00"), layers);
        assertFalse(res.incomplete());
        assertTrue(res.isEstimated());
        assertEquals(new BigDecimal("300000.00"), res.layers().get(0).allocatedCostIdr());
        assertEquals(new BigDecimal("200000.00"), res.layers().get(1).allocatedCostIdr());
    }

    @Test
    void missingBiomass_staysNullAndIncomplete_neverCoercedToZero() {
        List<LayerInput> layers = List.of(
                new LayerInput(L1, "Tilapia surface", "aqua_cohort", L1, "TIL-1", null, new BigDecimal("120"), "kg", true),
                new LayerInput(L2, "Shrimp bottom", "aqua_cohort", L2, "SHR-1", null, null, "kg", true)
        );

        AllocationResult res = SharedSpaceCostService.allocatePool("biomass_share", new BigDecimal("500000.00"), layers);
        assertTrue(res.incomplete());
        assertNull(res.allocatedTotalIdr());
        assertTrue(res.missing().contains("missing_biomass_basis"));
        for (SharedSpaceLayerDto l : res.layers()) {
            assertNull(l.sharePct());
            assertNull(l.allocatedCostIdr());
        }
        assertFalse(res.layers().get(0).missingBasis());
        assertTrue(res.layers().get(1).missingBasis());
    }

    @Test
    void createRule_rejectsWeightPctNotSummingTo100() {
        SharedSpaceCostService svc = new SharedSpaceCostService(mock(JdbcTemplate.class), new ObjectMapper(), CLOCK);
        SharedSpaceRuleRequest bad = new SharedSpaceRuleRequest(
                "silvopasture", "block", REF, "Bad split", "weight_pct",
                null, null, null,
                List.of(
                        new SharedSpaceLayerRequest("Canopy", "batch", L1, new BigDecimal("60")),
                        new SharedSpaceLayerRequest("Cattle", "herd", L2, new BigDecimal("30"))
                ));
        assertThrows(IllegalArgumentException.class, () -> svc.createRule(FARM, bad, USER));
    }

    @Test
    void headShare_remainderRoundingSumsExactlyToPool() {
        List<LayerInput> layers = List.of(
                new LayerInput(L1, "Cohort A", "aqua_cohort", L1, "A", null, new BigDecimal("1"), "head", false),
                new LayerInput(L2, "Cohort B", "aqua_cohort", L2, "B", null, new BigDecimal("1"), "head", false),
                new LayerInput(L3, "Cohort C", "aqua_cohort", L3, "C", null, new BigDecimal("1"), "head", false)
        );
        AllocationResult res = SharedSpaceCostService.allocatePool("head_share", new BigDecimal("100.00"), layers);
        assertFalse(res.incomplete());
        assertEquals(new BigDecimal("100.00"), res.allocatedTotalIdr());
        assertEquals(new BigDecimal("33.33"), res.layers().get(0).allocatedCostIdr());
        assertEquals(new BigDecimal("33.33"), res.layers().get(1).allocatedCostIdr());
        assertEquals(new BigDecimal("33.34"), res.layers().get(2).allocatedCostIdr());
    }
}
