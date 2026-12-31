package com.bumi.agropastura.fertilizer;

import com.bumi.agropastura.fertilizer.AutomatedNpkFeedService.ElementalNpk;
import com.bumi.agropastura.fertilizer.AutomatedNpkFeedService.FeedStatus;
import com.bumi.agropastura.platform.NutrientRecalcService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AutomatedNpkFeedsUnitTest {

    private static final UUID FARM = UUID.randomUUID();
    private static final UUID ORG = UUID.randomUUID();
    private static final UUID BLOCK = UUID.randomUUID();
    private static final UUID ZONE = UUID.randomUUID();
    private static final UUID ITEM = UUID.randomUUID();
    private static final UUID LEDGER = UUID.randomUUID();
    private static final UUID REPORT = UUID.randomUUID();
    private static final UUID PRIOR = UUID.randomUUID();
    private static final UUID USER = UUID.randomUUID();
    private static final LocalDate DAY = LocalDate.of(2026, 6, 15);

    // ---------------------------------------------------------------- pure math tests

    @Test
    void computeFertilizerNpk_convertsOxideToElemental() {
        // 100 kg of 15-15-15 NPK (oxide basis: P2O5 and K2O)
        Optional<ElementalNpk> res = AutomatedNpkFeedService.computeFertilizerNpk(
                new BigDecimal("100"), "kg",
                new BigDecimal("15"), new BigDecimal("15"), new BigDecimal("15"),
                "oxide");
        assertTrue(res.isPresent());
        ElementalNpk npk = res.get();
        assertEquals(new BigDecimal("15.0000"), npk.nKg());
        // 15 * 0.4364 = 6.5460, 15 * 0.8301 = 12.4515
        assertEquals(new BigDecimal("6.5460"), npk.pKg());
        assertEquals(new BigDecimal("12.4515"), npk.kKg());
    }

    @Test
    void computeFertilizerNpk_preservesElementalAndHandlesTonnes() {
        // 0.5 t = 500 kg of 46% N urea with unmeasured P/K (null stays null, never coerced to 0)
        Optional<ElementalNpk> res = AutomatedNpkFeedService.computeFertilizerNpk(
                new BigDecimal("0.5"), "t",
                new BigDecimal("46"), null, null, null);
        assertTrue(res.isPresent());
        ElementalNpk npk = res.get();
        assertEquals(new BigDecimal("230.0000"), npk.nKg());
        assertNull(npk.pKg());
        assertNull(npk.kKg());
    }

    @Test
    void computeFertilizerNpk_treatsExplicitZeroAsZero() {
        // 0.5 t = 500 kg of Urea 46-0-0 (explicit 0.0 percentages are preserved as 0.0000)
        Optional<ElementalNpk> res = AutomatedNpkFeedService.computeFertilizerNpk(
                new BigDecimal("0.5"), "t",
                new BigDecimal("46"), BigDecimal.ZERO, BigDecimal.ZERO, "element");
        assertTrue(res.isPresent());
        ElementalNpk npk = res.get();
        assertEquals(new BigDecimal("230.0000"), npk.nKg());
        assertEquals(new BigDecimal("0.0000"), npk.pKg());
        assertEquals(new BigDecimal("0.0000"), npk.kKg());
    }

    @Test
    void computeFertilizerNpk_skipsIncompleteOrUnknownBasisOrNonMass() {
        // All null NPK -> empty (never 0)
        assertTrue(AutomatedNpkFeedService.computeFertilizerNpk(
                new BigDecimal("50"), "kg", null, null, null, "element").isEmpty());
        // Non-zero P with null pk_unit -> empty (never silently mixes basis)
        assertTrue(AutomatedNpkFeedService.computeFertilizerNpk(
                new BigDecimal("50"), "kg", new BigDecimal("15"), new BigDecimal("10"), null, null).isEmpty());
        // Non-mass unit (L) -> empty
        assertTrue(AutomatedNpkFeedService.computeFertilizerNpk(
                new BigDecimal("50"), "L", new BigDecimal("15"), new BigDecimal("10"), new BigDecimal("10"), "element").isEmpty());
    }

    @Test
    void computeRemovalNpk_calculatesElementalAndSkipsMissing() {
        // 2,500 kg = 2.5 t * (2.94, 0.44, 3.71) kg/t elemental
        Optional<ElementalNpk> res = AutomatedNpkFeedService.computeRemovalNpk(
                new BigDecimal("2500"), "kg",
                new BigDecimal("2.94"), new BigDecimal("0.44"), new BigDecimal("3.71"), "element");
        assertTrue(res.isPresent());
        assertEquals(new BigDecimal("7.3500"), res.get().nKg());
        assertEquals(new BigDecimal("1.1000"), res.get().pKg());
        assertEquals(new BigDecimal("9.2750"), res.get().kKg());

        // Missing coefficient -> empty (never 0)
        assertTrue(AutomatedNpkFeedService.computeRemovalNpk(
                new BigDecimal("2500"), "kg", null, new BigDecimal("0.44"), new BigDecimal("3.71"), "element").isEmpty());
        // Non-mass unit -> empty
        assertTrue(AutomatedNpkFeedService.computeRemovalNpk(
                new BigDecimal("100"), "bunch", new BigDecimal("2.94"), new BigDecimal("0.44"), new BigDecimal("3.71"), "element").isEmpty());
        // Zero / missing weight -> empty
        assertTrue(AutomatedNpkFeedService.computeRemovalNpk(
                BigDecimal.ZERO, "kg", new BigDecimal("2.94"), new BigDecimal("0.44"), new BigDecimal("3.71"), "element").isEmpty());
    }

    // ---------------------------------------------------------------- service behavior tests

    @Test
    void feedFromInventoryIssue_idempotentReplayDoesNotDoublePostOrRecalc() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        NutrientRecalcService recalc = mock(NutrientRecalcService.class);
        AutomatedNpkFeedService svc = new AutomatedNpkFeedService(jdbc, recalc, new ObjectMapper());

        when(jdbc.queryForObject(contains("select count(*) from block_nutrient_entries"), eq(Integer.class), any(), any(), any(), anyInt()))
                .thenReturn(1);

        FeedStatus status = svc.feedFromInventoryIssue(FARM, LEDGER, ITEM, ZONE, new BigDecimal("50"), DAY, USER);
        assertEquals(FeedStatus.ALREADY_LINKED, status);
        verify(recalc, never()).lateInput(any(), any(), any());
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void feedFromInventoryIssue_postsAndTriggersFloraNpkRecalc() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        NutrientRecalcService recalc = mock(NutrientRecalcService.class);
        AutomatedNpkFeedService svc = new AutomatedNpkFeedService(jdbc, recalc, new ObjectMapper());

        when(jdbc.queryForObject(contains("select count(*) from block_nutrient_entries"), eq(Integer.class), any(), any(), any(), anyInt()))
                .thenReturn(0);
        // Item lookup: fertilizer, kg, 15-15-15 oxide
        when(jdbc.query(contains("from inv_items"), any(RowMapper.class), eq(ITEM))).thenAnswer(inv -> {
            RowMapper<?> rm = inv.getArgument(1);
            ResultSet rs = mock(ResultSet.class);
            when(rs.getString("code")).thenReturn("NPK-15");
            when(rs.getString("name")).thenReturn("NPK 15-15-15");
            when(rs.getString("category")).thenReturn("fertilizer");
            when(rs.getString("uom_code")).thenReturn("kg");
            when(rs.getBigDecimal("n_pct")).thenReturn(new BigDecimal("15"));
            when(rs.getBigDecimal("p_pct")).thenReturn(new BigDecimal("15"));
            when(rs.getBigDecimal("k_pct")).thenReturn(new BigDecimal("15"));
            when(rs.getString("pk_unit")).thenReturn("oxide");
            return List.of(rm.mapRow(rs, 0));
        });
        // Zone block lookup
        when(jdbc.query(contains("select block_id from zones"), any(RowMapper.class), eq(ZONE), eq(FARM)))
                .thenReturn(List.of(BLOCK));
        // Insert succeeds
        when(jdbc.update(contains("insert into block_nutrient_entries"), any(Object[].class))).thenReturn(1);

        FeedStatus status = svc.feedFromInventoryIssue(FARM, LEDGER, ITEM, ZONE, new BigDecimal("100"), DAY, USER);
        assertEquals(FeedStatus.POSTED, status);
        verify(recalc).lateInput(FARM, ZONE, DAY);
    }

    @Test
    void feedFromInventoryIssue_skipsWhenAnyNutrientPctIsNull() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        NutrientRecalcService recalc = mock(NutrientRecalcService.class);
        AutomatedNpkFeedService svc = new AutomatedNpkFeedService(jdbc, recalc, new ObjectMapper());

        when(jdbc.queryForObject(contains("select count(*) from block_nutrient_entries"), eq(Integer.class), any(), any(), any(), anyInt()))
                .thenReturn(0);
        // Item lookup: fertilizer with N=46, P=null, K=null
        when(jdbc.query(contains("from inv_items"), any(RowMapper.class), eq(ITEM))).thenAnswer(inv -> {
            RowMapper<?> rm = inv.getArgument(1);
            ResultSet rs = mock(ResultSet.class);
            when(rs.getString("code")).thenReturn("UREA-PARTIAL");
            when(rs.getString("name")).thenReturn("Urea partial");
            when(rs.getString("category")).thenReturn("fertilizer");
            when(rs.getString("uom_code")).thenReturn("kg");
            when(rs.getBigDecimal("n_pct")).thenReturn(new BigDecimal("46"));
            when(rs.getBigDecimal("p_pct")).thenReturn(null);
            when(rs.getBigDecimal("k_pct")).thenReturn(null);
            when(rs.getString("pk_unit")).thenReturn("element");
            return List.of(rm.mapRow(rs, 0));
        });
        when(jdbc.query(contains("select block_id from zones"), any(RowMapper.class), eq(ZONE), eq(FARM)))
                .thenReturn(List.of(BLOCK));

        FeedStatus status = svc.feedFromInventoryIssue(FARM, LEDGER, ITEM, ZONE, new BigDecimal("100"), DAY, USER);
        assertEquals(FeedStatus.SKIPPED_INCOMPLETE_COMPOSITION, status);
        verify(jdbc, never()).update(contains("insert into block_nutrient_entries"), any(Object[].class));
        verify(recalc, never()).lateInput(any(), any(), any());
    }

    @Test
    void feedFromPalmHarvest_missingCoefficientSkipsWithoutPosting() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        NutrientRecalcService recalc = mock(NutrientRecalcService.class);
        AutomatedNpkFeedService svc = new AutomatedNpkFeedService(jdbc, recalc, new ObjectMapper());

        when(jdbc.queryForObject(contains("select count(*) from block_nutrient_entries"), eq(Integer.class), any(), any(), any(), anyInt()))
                .thenReturn(0);
        when(jdbc.queryForObject(contains("select organization_id from farms"), eq(UUID.class), eq(FARM)))
                .thenReturn(ORG);
        when(jdbc.query(contains("from crop_nutrient_removal_versions"), any(RowMapper.class), anyString(), any(), any()))
                .thenReturn(List.of());

        FeedStatus status = svc.feedFromPalmHarvest(FARM, REPORT, BLOCK, ZONE, new BigDecimal("1200"), DAY, null, false, USER);
        assertEquals(FeedStatus.SKIPPED_MISSING_COEFFICIENT, status);
        verify(jdbc, never()).update(contains("insert into block_nutrient_entries"), any(Object[].class));
        verify(recalc, never()).lateInput(any(), any(), any());
    }

    @Test
    void feedFromPalmHarvest_revisionVoidsPriorAndPostsNewRevision() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        NutrientRecalcService recalc = mock(NutrientRecalcService.class);
        AutomatedNpkFeedService svc = new AutomatedNpkFeedService(jdbc, recalc, new ObjectMapper());

        UUID priorEntryId = UUID.randomUUID();
        when(jdbc.queryForList(contains("where e.farm_id = ?"), eq(FARM), eq("palm_harvest"), eq(PRIOR)))
                .thenReturn(List.of(Map.of(
                        "id", priorEntryId,
                        "block_id", BLOCK,
                        "zone_id", ZONE,
                        "entry_date", java.sql.Date.valueOf(DAY))));
        when(jdbc.queryForObject(contains("max(source_revision_no)"), eq(Integer.class), eq(FARM), eq("palm_harvest"), eq(PRIOR)))
                .thenReturn(1);
        when(jdbc.queryForObject(contains("select count(*) from block_nutrient_entries"), eq(Integer.class), eq(FARM), eq("palm_harvest"), eq(REPORT), eq(2)))
                .thenReturn(0);
        when(jdbc.queryForObject(contains("select organization_id from farms"), eq(UUID.class), eq(FARM)))
                .thenReturn(ORG);
        when(jdbc.query(contains("from crop_nutrient_removal_versions"), any(RowMapper.class), eq("OIL_PALM"), eq(ORG), eq(DAY)))
                .thenAnswer(inv -> {
                    RowMapper<?> rm = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(UUID.randomUUID());
                    when(rs.getString("code")).thenReturn("OIL_PALM");
                    when(rs.getBigDecimal("n_kg_per_t")).thenReturn(new BigDecimal("2.94"));
                    when(rs.getBigDecimal("p_kg_per_t")).thenReturn(new BigDecimal("0.44"));
                    when(rs.getBigDecimal("k_kg_per_t")).thenReturn(new BigDecimal("3.71"));
                    when(rs.getString("pk_unit")).thenReturn("element");
                    when(rs.getBoolean("is_placeholder")).thenReturn(true);
                    return List.of(rm.mapRow(rs, 0));
                });
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        FeedStatus status = svc.feedFromPalmHarvest(FARM, REPORT, BLOCK, ZONE, new BigDecimal("1000"), DAY, PRIOR, false, USER);
        assertEquals(FeedStatus.POSTED, status);
        // Verify void insert for prior entry
        verify(jdbc).update(contains("values (?,?,?,?, 'void'"), any(Object[].class));
        // Verify flora.npk recalc queued
        verify(recalc, atLeastOnce()).lateInput(FARM, ZONE, DAY);
    }

    @Test
    void feedFromPalmHarvest_voidedWithoutReplacementReturnsVoided() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        NutrientRecalcService recalc = mock(NutrientRecalcService.class);
        AutomatedNpkFeedService svc = new AutomatedNpkFeedService(jdbc, recalc, new ObjectMapper());

        when(jdbc.queryForList(contains("where e.farm_id = ?"), eq(FARM), eq("palm_harvest"), eq(PRIOR)))
                .thenReturn(List.of());

        FeedStatus status = svc.feedFromPalmHarvest(FARM, REPORT, BLOCK, null, new BigDecimal("1000"), DAY, PRIOR, true, USER);
        assertEquals(FeedStatus.VOIDED, status);
    }
}
