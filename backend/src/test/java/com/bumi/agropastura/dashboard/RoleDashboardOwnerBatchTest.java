package com.bumi.agropastura.dashboard;

import com.bumi.agropastura.company.CompanyAnalyticsService;
import com.bumi.agropastura.crews.CrewService;
import com.bumi.agropastura.dashboard.RoleDashboardDtos.ManagerDashboardDto;
import com.bumi.agropastura.dashboard.RoleDashboardDtos.OwnerDashboardDto;
import com.bumi.agropastura.dto.CoreOpsDtos.FaunaThiSummary;
import com.bumi.agropastura.dto.CoreOpsDtos.PenAnalyticsDto;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.finance.FinanceDtos.AllocationPolicyDto;
import com.bumi.agropastura.finance.FinanceDtos.BudgetVarianceDto;
import com.bumi.agropastura.finance.FinanceDtos.FinanceMarginSummaryDto;
import com.bumi.agropastura.finance.FinanceService;
import com.bumi.agropastura.finance.FinanceService.FarmFinanceBundle;
import com.bumi.agropastura.inventory.InventoryService;
import com.bumi.agropastura.service.FaunaAnalyticsService;
import com.bumi.agropastura.service.ModuleConfigService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Verifies RoleDashboardService batches SQL queries and never duplicates finance/crew/policy lookups. */
class RoleDashboardOwnerBatchTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final FinanceService finance = mock(FinanceService.class);
    private final CrewService crews = mock(CrewService.class);
    private final FaunaAnalyticsService fauna = mock(FaunaAnalyticsService.class);
    private final ModuleConfigService modules = mock(ModuleConfigService.class);
    private final CompanyAnalyticsService company = mock(CompanyAnalyticsService.class);
    private final InventoryService inventory = mock(InventoryService.class);

    private final RoleDashboardService service = new RoleDashboardService(
            jdbc, finance, crews, fauna, modules, company, inventory);

    private static Farm farm(UUID id, UUID orgId, String code, String name) {
        Farm f = new Farm();
        f.setId(id);
        f.setOrganizationId(orgId);
        f.setCode(code);
        f.setName(name);
        return f;
    }

    @Test
    void ownerLoadsPolicyOnceBundlesFinancePerFarmAndCombinesTraceLotCounts() {
        UUID orgId = UUID.randomUUID();
        Farm f1 = farm(UUID.randomUUID(), orgId, "F1", "Farm 1");
        Farm f2 = farm(UUID.randomUUID(), orgId, "F2", "Farm 2");
        LocalDate from = LocalDate.of(2026, 12, 1);
        LocalDate to = LocalDate.of(2026, 12, 30);

        AllocationPolicyDto policy = new AllocationPolicyDto(
                orgId, "area_ha", "head_days", "direct_cost", "IDR");
        when(modules.isEnabled(orgId, "ag_business")).thenReturn(true);
        when(finance.allocationPolicy(orgId)).thenReturn(policy);

        FinanceMarginSummaryDto m1 = new FinanceMarginSummaryDto(
                from, to, "IDR", policy,
                new BigDecimal("1000.00"), new BigDecimal("200.00"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("200.00"), new BigDecimal("200.00"), new BigDecimal("800.00"), new BigDecimal("80.00"),
                false, List.of(), List.of(), List.of(), List.of());
        BudgetVarianceDto b1 = new BudgetVarianceDto(
                UUID.randomUUID(), "B1", "Over", from, to, "all", "farm", "Farm",
                new BigDecimal("100.00"), new BigDecimal("200.00"), new BigDecimal("200.00"),
                new BigDecimal("-100.00"), new BigDecimal("200.00"), true, false, List.of());
        when(finance.farmFinanceBundle(f1.getId(), orgId, from, to, policy))
                .thenReturn(new FarmFinanceBundle(m1, List.of(b1), 0));

        FinanceMarginSummaryDto m2 = new FinanceMarginSummaryDto(
                from, to, "IDR", policy,
                new BigDecimal("500.00"), new BigDecimal("150.00"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("150.00"), new BigDecimal("150.00"), new BigDecimal("350.00"), new BigDecimal("70.00"),
                false, List.of(), List.of(), List.of(), List.of());
        when(finance.farmFinanceBundle(f2.getId(), orgId, from, to, policy))
                .thenReturn(new FarmFinanceBundle(m2, List.of(), 0));

        when(jdbc.queryForMap(contains("from trace_lots"), any(Date.class), any(Date.class),
                any(Date.class), any(Date.class), eq(f1.getId())))
                .thenReturn(Map.of("n", 3, "kg", new BigDecimal("120.50"), "q_n", 1));
        when(jdbc.queryForMap(contains("from trace_lots"), any(Date.class), any(Date.class),
                any(Date.class), any(Date.class), eq(f2.getId())))
                .thenReturn(Map.of("n", 2, "kg", new BigDecimal("79.50"), "q_n", 0));
        when(jdbc.queryForList(contains("from anomaly_alerts"), eq(f1.getId())))
                .thenReturn(List.of(Map.of("severity", "CRITICAL", "n", 2)));
        when(jdbc.queryForList(contains("from anomaly_alerts"), eq(f2.getId())))
                .thenReturn(List.of(Map.of("severity", "WARNING", "n", 4)));

        PenAnalyticsDto hotPen = new PenAnalyticsDto(
                UUID.randomUUID(), "P1", "Pen 1", new BigDecimal("50"),
                new FaunaThiSummary(UUID.randomUUID(), to, "accepted", 82.0, 79.0, 3, 1),
                null, false, null);
        when(fauna.analytics(f1)).thenReturn(List.of(hotPen));
        when(fauna.analytics(f2)).thenReturn(List.of());

        OwnerDashboardDto result = service.owner(orgId, List.of(f1, f2), from, to);

        assertEquals(2, result.farmCount());
        assertEquals(5, result.totalLotsInPeriod());
        assertEquals(new BigDecimal("200.00"), result.totalWeightKg());
        assertEquals(1, result.totalQuarantinedLots());
        assertEquals(new BigDecimal("1500.00"), result.totalIncomeIdr());
        assertEquals(new BigDecimal("350.00"), result.knownTotalCostIdr());
        assertEquals(new BigDecimal("350.00"), result.totalCostIdr());
        assertEquals(new BigDecimal("1150.00"), result.marginIdr());
        assertFalse(result.incomplete());
        assertEquals(1, result.totalOverBudgetCount());
        assertEquals(2, result.totalCriticalAlerts());
        assertEquals(1, result.totalHeatStressPens());

        // Allocation policy loaded once across the whole org, never per farm
        verify(finance, times(1)).allocationPolicy(orgId);
        // Bundled finance called once per farm; separate marginSummary / budgetVariance never called
        verify(finance, times(1)).farmFinanceBundle(f1.getId(), orgId, from, to, policy);
        verify(finance, times(1)).farmFinanceBundle(f2.getId(), orgId, from, to, policy);
        verify(finance, never()).marginSummary(any(), any(), any(), any());
        verify(finance, never()).budgetVariance(any(), any(), any());
        // Already-loaded Farm objects reused for fauna analytics
        verify(fauna, times(1)).analytics(f1);
        verify(fauna, times(1)).analytics(f2);
        verify(fauna, never()).analytics(any(UUID.class));
        // One combined trace_lots query per farm (2 total, not 4)
        verify(jdbc, times(2)).queryForMap(contains("from trace_lots"), any(Date.class), any(Date.class),
                any(Date.class), any(Date.class), any(UUID.class));
    }

    @Test
    void managerReusesBundleLabourIncompleteCountWithoutRequeryingCrews() {
        UUID orgId = UUID.randomUUID();
        UUID farmId = UUID.randomUUID();
        LocalDate from = LocalDate.of(2026, 12, 1);
        LocalDate to = LocalDate.of(2026, 12, 30);

        AllocationPolicyDto policy = new AllocationPolicyDto(
                orgId, "area_ha", "head_days", "direct_cost", "IDR");
        when(modules.isEnabled(orgId, "ag_business")).thenReturn(true);
        FinanceMarginSummaryDto ms = new FinanceMarginSummaryDto(
                from, to, "IDR", policy,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, null, null, null,
                true, List.of("missing_worker_rates"), List.of(), List.of(), List.of());
        when(finance.farmFinanceBundle(farmId, orgId, from, to, null))
                .thenReturn(new FarmFinanceBundle(ms, List.of(), 3));

        when(jdbc.queryForMap(contains("from trace_lots"), any(Date.class), any(Date.class),
                any(Date.class), any(Date.class), eq(farmId)))
                .thenReturn(Map.of("n", 1, "kg", new BigDecimal("10.00"), "q_n", 0));
        when(jdbc.queryForObject(contains("from crew_workers"), eq(Integer.class), eq(farmId)))
                .thenReturn(4);
        when(jdbc.queryForObject(contains("from current_crew_attendance"), eq(Integer.class),
                eq(farmId), any(Date.class), any(Date.class)))
                .thenReturn(8);
        when(jdbc.queryForMap(contains("from equipment_logs"), eq(farmId), eq(farmId),
                any(Timestamp.class), any(Timestamp.class)))
                .thenReturn(Map.of("units", 2, "breakdowns", 1, "unpriced", 0));
        when(jdbc.queryForMap(contains("from work_orders"), any(Date.class), eq(farmId)))
                .thenReturn(Map.of("open_n", 5, "overdue_n", 2));
        when(jdbc.queryForObject(contains("from quarantine_holds"), eq(Integer.class), eq(farmId)))
                .thenReturn(0);
        when(jdbc.queryForList(contains("from anomaly_alerts"), eq(farmId))).thenReturn(List.of());
        when(fauna.analytics(farmId)).thenReturn(List.of());

        ManagerDashboardDto dto = service.manager(farmId, orgId, from, to);

        assertEquals(3, dto.incompleteWorkerRates());
        assertEquals(2, dto.equipmentUnits());
        assertEquals(1, dto.breakdownsInPeriod());
        assertEquals(5, dto.openWorkOrders());
        assertEquals(2, dto.overdueWorkOrders());
        verify(crews, never()).earnings(any(), any(), any());
        verify(finance, times(1)).farmFinanceBundle(farmId, orgId, from, to, null);
    }
}
