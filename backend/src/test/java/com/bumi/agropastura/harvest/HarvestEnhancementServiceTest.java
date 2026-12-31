package com.bumi.agropastura.harvest;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.bumi.agropastura.entity.CalcConfigVersion;
import com.bumi.agropastura.harvest.HarvestDtos.*;
import com.bumi.agropastura.platform.ConfigResolver;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.IdempotencyService;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;

class HarvestEnhancementServiceTest {

    private static final UUID FARM = UUID.randomUUID();
    private static final UUID USER = UUID.randomUUID();
    private static final UUID MILL = UUID.randomUUID();
    private static final UUID BLOCK = UUID.randomUUID();
    private static final UUID ZONE = UUID.randomUUID();
    private static final UUID TICKET = UUID.randomUUID();
    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);

    private JdbcTemplate jdbc;
    private HarvestJobs jobs;
    private ConfigResolver configs;
    private IdempotencyService idempotency;
    private HarvestEnhancementService svc;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        jobs = mock(HarvestJobs.class);
        configs = mock(ConfigResolver.class);
        idempotency = mock(IdempotencyService.class);
        when(jobs.today(FARM)).thenReturn(TODAY);
        when(idempotency.execute(any(), any(), anyString(), any(), any(), anyInt(), any(), any()))
                .thenAnswer(inv -> ((Supplier<?>) inv.getArgument(6)).get());
        svc = new HarvestEnhancementService(jdbc, jobs, configs, idempotency);
    }

    // ------------------------------------------------------------------ 1. Mill Comparison

    @Test
    void millComparison_returnsEmptyListWhenNoTicketsExist() {
        doAnswer(inv -> null).when(jdbc)
                .query(contains("from current_mill_tickets"), any(RowCallbackHandler.class), eq(FARM), any(Date.class), any(Date.class));

        List<MillComparisonDto> res = svc.millComparison(FARM, TODAY.minusDays(7), TODAY);
        assertTrue(res.isEmpty());
    }

    @Test
    void millComparison_aggregatesTicketsAndPreservesNullsForUnpricedTicket() {
        doAnswer(inv -> {
            RowCallbackHandler rch = inv.getArgument(1);
            // Ticket 1: priced, net=1000, cut=100 -> payable=900, price=2500 -> gross=2,250,000, freight=50,000, tax=1% (22,500) -> net=2,177,500
            ResultSet rs1 = mock(ResultSet.class);
            when(rs1.getObject("mill_id", UUID.class)).thenReturn(MILL);
            when(rs1.getString("mill_name")).thenReturn("PKS Sinar");
            when(rs1.getBigDecimal("net_kg")).thenReturn(new BigDecimal("1000"));
            when(rs1.getBigDecimal("deduction_kg")).thenReturn(new BigDecimal("100"));
            when(rs1.getBigDecimal("price_per_kg")).thenReturn(new BigDecimal("2500"));
            when(rs1.getBigDecimal("freight_deduction_idr")).thenReturn(new BigDecimal("50000"));
            when(rs1.getBigDecimal("withholding_tax_pct")).thenReturn(new BigDecimal("1"));
            when(rs1.getBigDecimal("withholding_tax_idr")).thenReturn(null);
            rch.processRow(rs1);

            // Ticket 2: unpriced, net=500, cut=null -> totals remain null-safe without faking 0 price
            ResultSet rs2 = mock(ResultSet.class);
            when(rs2.getObject("mill_id", UUID.class)).thenReturn(MILL);
            when(rs2.getString("mill_name")).thenReturn("PKS Sinar");
            when(rs2.getBigDecimal("net_kg")).thenReturn(new BigDecimal("500"));
            when(rs2.getBigDecimal("deduction_kg")).thenReturn(null);
            when(rs2.getBigDecimal("price_per_kg")).thenReturn(null);
            when(rs2.getBigDecimal("freight_deduction_idr")).thenReturn(null);
            when(rs2.getBigDecimal("withholding_tax_pct")).thenReturn(null);
            when(rs2.getBigDecimal("withholding_tax_idr")).thenReturn(null);
            rch.processRow(rs2);
            return null;
        }).when(jdbc).query(contains("from current_mill_tickets"), any(RowCallbackHandler.class), eq(FARM), any(Date.class), any(Date.class));

        List<MillComparisonDto> res = svc.millComparison(FARM, TODAY.minusDays(7), TODAY);
        assertEquals(1, res.size());
        MillComparisonDto m = res.get(0);
        assertEquals(2, m.ticketCount());
        assertEquals(new BigDecimal("1500.000"), m.totalNetKg());
        assertEquals(new BigDecimal("100"), m.totalDeductionKg());
        assertEquals(new BigDecimal("10.00"), m.avgGradingCutPct()); // 100 / 1000 * 100
        assertEquals(new BigDecimal("2250000.00"), m.totalGrossAmountIdr());
        assertEquals(new BigDecimal("50000"), m.totalFreightIdr());
        assertEquals(new BigDecimal("22500.00"), m.totalTaxIdr());
        assertEquals(new BigDecimal("2177500.00"), m.totalExpectedNetIdr());
        assertEquals(new BigDecimal("2177.5000"), m.netEffectivePricePerKg());
    }

    // ------------------------------------------------------------------ 2. Bank Settlement Matching

    @Test
    void recordSettlement_explicitTaxIdrTakesPrecedenceOverPctAndComputesStatus() {
        // net=1000, cut=0 -> payable=1000, price=2000 -> gross=2,000,000
        // explicit taxIdr=30,000 beats taxPct=10% (200,000), freight=100,000 -> expectedNet=1,870,000
        stubTicketForSettlement(new BigDecimal("1000"), BigDecimal.ZERO, new BigDecimal("2000"),
                new BigDecimal("100000"), new BigDecimal("10"), new BigDecimal("30000"));
        when(jdbc.queryForObject(contains("select created_at from mill_settlement_matches"), any(RowMapper.class), any(UUID.class)))
                .thenReturn(Instant.parse("2026-06-15T01:00:00Z").atOffset(java.time.ZoneOffset.UTC));

        // Exact match
        SettlementMatchDto matched = svc.recordSettlement(FARM,
                new SettlementMatchRequest(TICKET, "BNK-1", TODAY, new BigDecimal("1870000.00"), "exact"),
                USER, "idem-1");
        assertEquals(new BigDecimal("1870000.00"), matched.expectedNetIdr());
        assertEquals(new BigDecimal("0.00"), matched.varianceIdr());
        assertEquals("matched", matched.status());

        // Short payment
        SettlementMatchDto shortPay = svc.recordSettlement(FARM,
                new SettlementMatchRequest(TICKET, "BNK-2", TODAY, new BigDecimal("1850000.00"), "short"),
                USER, "idem-2");
        assertEquals(new BigDecimal("-20000.00"), shortPay.varianceIdr());
        assertEquals("short", shortPay.status());

        // Overpayment
        SettlementMatchDto overPay = svc.recordSettlement(FARM,
                new SettlementMatchRequest(TICKET, "BNK-3", TODAY, new BigDecimal("1880000.00"), "over"),
                USER, "idem-3");
        assertEquals(new BigDecimal("10000.00"), overPay.varianceIdr());
        assertEquals("over", overPay.status());
    }

    @Test
    void recordSettlement_missingPriceThrowsConflictAndUnknownTicketThrowsAccessDenied() {
        when(jdbc.query(contains("from current_mill_tickets t"), any(RowMapper.class), eq(FARM), eq(TICKET)))
                .thenReturn(List.of());
        assertThrows(AccessDeniedException.class, () -> svc.recordSettlement(FARM,
                new SettlementMatchRequest(TICKET, "BNK-X", TODAY, BigDecimal.TEN, null), USER, "idem-x"));

        stubTicketForSettlement(new BigDecimal("1000"), null, null, null, null, null);
        assertThrows(ConflictException.class, () -> svc.recordSettlement(FARM,
                new SettlementMatchRequest(TICKET, "BNK-Y", TODAY, BigDecimal.TEN, null), USER, "idem-y"));
    }

    // ------------------------------------------------------------------ 3. Filtered CSV Export

    @Test
    void exportDeliveriesCsv_appliesFiltersAndNeutralizesFormulaInjection() {
        doAnswer(inv -> {
            String sql = inv.getArgument(0);
            assertTrue(sql.contains("lower(m.name) = lower(?)"));
            assertTrue(sql.contains("z.block_id = ?"));
            RowCallbackHandler rch = inv.getArgument(1);
            ResultSet rs = mock(ResultSet.class);
            when(rs.getObject("load_date")).thenReturn(Date.valueOf(TODAY));
            when(rs.getString("plate")).thenReturn("=CMD|' /C calc'!A0");
            when(rs.getString("driver_name")).thenReturn("+Alice");
            when(rs.getString("ticket_no")).thenReturn("-T1");
            when(rs.getObject("split_sequence")).thenReturn(1);
            when(rs.getString("mill_name")).thenReturn("@PKS");
            when(rs.getBigDecimal("gross_kg")).thenReturn(new BigDecimal("5000"));
            when(rs.getBigDecimal("tare_kg")).thenReturn(new BigDecimal("1000"));
            when(rs.getBigDecimal("net_kg")).thenReturn(new BigDecimal("4000"));
            when(rs.getBigDecimal("deduction_kg")).thenReturn(new BigDecimal("200"));
            when(rs.getBigDecimal("price_per_kg")).thenReturn(new BigDecimal("2500"));
            when(rs.getBigDecimal("freight_deduction_idr")).thenReturn(new BigDecimal("100000"));
            when(rs.getBigDecimal("withholding_tax_pct")).thenReturn(new BigDecimal("1"));
            when(rs.getBigDecimal("withholding_tax_idr")).thenReturn(null);
            when(rs.getString("settlement_status")).thenReturn("matched");
            when(rs.getBigDecimal("received_idr")).thenReturn(new BigDecimal("9305000"));
            rch.processRow(rs);
            return null;
        }).when(jdbc).query(contains("from current_truck_loads l"), any(RowCallbackHandler.class), any(Object[].class));

        String csv = svc.exportDeliveriesCsv(FARM, TODAY.minusDays(7), TODAY, "PKS Sinar", BLOCK);
        assertTrue(csv.startsWith("load_date,plate,driver_name,ticket_no"));
        assertTrue(csv.contains("'=CMD|' /C calc'!A0"));
        assertTrue(csv.contains("'+Alice"));
        assertTrue(csv.contains("'-T1"));
        assertTrue(csv.contains("'@PKS"));
    }

    // ------------------------------------------------------------------ 4. Advisories

    @Test
    void advisories_usesDefaultsAndHonorsOrgConfigOverrides() {
        CalcConfigVersion override = new CalcConfigVersion();
        override.setConfig(Map.of("bunch_weight_stale_days", 60, "harvest_round_overdue_days", 10));
        when(configs.resolveForFarm("harvest.block", TODAY, FARM)).thenReturn(override);

        doAnswer(inv -> {
            RowCallbackHandler rch = inv.getArgument(1);
            // Zone stale at 65 days (flagged under 60d override, would NOT be under 90d default)
            ResultSet rs = mock(ResultSet.class);
            when(rs.getObject("last_effective", LocalDate.class)).thenReturn(TODAY.minusDays(65));
            when(rs.getObject("zone_id", UUID.class)).thenReturn(ZONE);
            when(rs.getString("zone_code")).thenReturn("Z1");
            when(rs.getObject("block_id", UUID.class)).thenReturn(BLOCK);
            when(rs.getString("block_code")).thenReturn("B1");
            rch.processRow(rs);
            return null;
        }).when(jdbc).query(contains("from zones z"), any(RowCallbackHandler.class), eq(FARM));

        doAnswer(inv -> {
            RowCallbackHandler rch = inv.getArgument(1);
            // Block overdue at 12 days (flagged under 10d override)
            ResultSet rs = mock(ResultSet.class);
            when(rs.getObject("last_harvest", LocalDate.class)).thenReturn(TODAY.minusDays(12));
            when(rs.getObject("block_id", UUID.class)).thenReturn(BLOCK);
            when(rs.getString("block_code")).thenReturn("B1");
            when(rs.getObject("planting_year")).thenReturn(2018);
            when(rs.getInt("planting_year")).thenReturn(2018);
            rch.processRow(rs);
            return null;
        }).when(jdbc).query(contains("from blocks b"), any(RowCallbackHandler.class), eq(FARM), eq(TODAY.getYear()));

        HarvestAdvisoriesDto adv = svc.advisories(FARM);
        assertEquals(60, adv.bunchWeightStaleDays());
        assertEquals(10, adv.harvestRoundOverdueDays());
        assertEquals(1, adv.staleBunchWeights().size());
        assertEquals(65, adv.staleBunchWeights().get(0).daysSinceSample());
        assertEquals(1, adv.overdueHarvestRounds().size());
        assertEquals(12, adv.overdueHarvestRounds().get(0).daysSinceHarvest());
    }

    // ------------------------------------------------------------------ 5. Peat Water-Table Logs

    @Test
    void recordPeatWaterTable_flagsDepthStrictlyAboveDefaultThreshold() {
        when(jdbc.queryForList(contains("select code from blocks"), eq(String.class), eq(BLOCK), eq(FARM)))
                .thenReturn(List.of("B-PEAT"));
        when(configs.resolveForFarm("harvest.block", TODAY, FARM))
                .thenThrow(new IllegalStateException("no config"));
        when(jdbc.queryForObject(contains("select created_at from block_peat_water_table_logs"), any(RowMapper.class), any(UUID.class)))
                .thenReturn(Instant.parse("2026-06-15T02:00:00Z").atOffset(java.time.ZoneOffset.UTC));

        PeatWaterTableDto ok = svc.recordPeatWaterTable(FARM, BLOCK,
                new PeatWaterTableRequest(TODAY, new BigDecimal("40.0"), "PZ-1", "at limit"), USER, "p-1");
        assertFalse(ok.advisoryExceeded());
        assertEquals(new BigDecimal("40.0"), ok.advisoryThresholdCm());

        PeatWaterTableDto deep = svc.recordPeatWaterTable(FARM, BLOCK,
                new PeatWaterTableRequest(TODAY, new BigDecimal("42.5"), "PZ-1", "dry"), USER, "p-2");
        assertTrue(deep.advisoryExceeded());
        assertEquals(new BigDecimal("40.0"), deep.advisoryThresholdCm());
    }

    private void stubTicketForSettlement(BigDecimal netKg, BigDecimal deductionKg, BigDecimal pricePerKg,
                                         BigDecimal freightIdr, BigDecimal taxPct, BigDecimal taxIdr) {
        when(jdbc.query(contains("from current_mill_tickets t"), any(RowMapper.class), eq(FARM), eq(TICKET)))
                .thenAnswer(inv -> {
                    RowMapper<?> rm = inv.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getObject("root_id", UUID.class)).thenReturn(UUID.randomUUID());
                    when(rs.getString("ticket_no")).thenReturn("T-001");
                    when(rs.getString("mill_name")).thenReturn("PKS Sinar");
                    when(rs.getBigDecimal("net_kg")).thenReturn(netKg);
                    when(rs.getBigDecimal("deduction_kg")).thenReturn(deductionKg);
                    when(rs.getBigDecimal("price_per_kg")).thenReturn(pricePerKg);
                    when(rs.getBigDecimal("freight_deduction_idr")).thenReturn(freightIdr);
                    when(rs.getBigDecimal("withholding_tax_pct")).thenReturn(taxPct);
                    when(rs.getBigDecimal("withholding_tax_idr")).thenReturn(taxIdr);
                    return List.of(rm.mapRow(rs, 0));
                });
    }
}
