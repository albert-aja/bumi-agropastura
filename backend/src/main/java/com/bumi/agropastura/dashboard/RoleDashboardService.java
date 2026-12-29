package com.bumi.agropastura.dashboard;

import com.bumi.agropastura.company.CompanyAnalyticsService;
import com.bumi.agropastura.crews.CrewService;
import com.bumi.agropastura.dashboard.RoleDashboardDtos.*;
import com.bumi.agropastura.dto.CoreOpsDtos.FaunaStockingSummary;
import com.bumi.agropastura.dto.CoreOpsDtos.FaunaThiSummary;
import com.bumi.agropastura.dto.CoreOpsDtos.PenAnalyticsDto;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.finance.FinanceDtos.BudgetVarianceDto;
import com.bumi.agropastura.finance.FinanceDtos.FinanceMarginSummaryDto;
import com.bumi.agropastura.finance.FinanceService;
import com.bumi.agropastura.inventory.InventoryService;
import com.bumi.agropastura.service.FaunaAnalyticsService;
import com.bumi.agropastura.service.ModuleConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Read-only role dashboard aggregation built from H2 records and {@link FaunaAnalyticsService}.
 * Supervisor view exposes zero money/cost/rate/margin numbers.
 * Missing costs stay null / incomplete = true (never coerced to 0).
 * Pen heat stress is advisory only (never controls barn equipment).
 */
@Service
@RequiredArgsConstructor
public class RoleDashboardService {

    private final JdbcTemplate jdbc;
    private final FinanceService finance;
    private final CrewService crews;
    private final FaunaAnalyticsService faunaAnalytics;
    private final ModuleConfigService modules;
    private final CompanyAnalyticsService companyAnalytics;
    private final InventoryService inventory;

    public SupervisorDashboardDto supervisor(UUID farmId, LocalDate date) {
        int activeWorkers = count("select count(*) from crew_workers where farm_id = ? and active", farmId);
        int present = 0, halfDay = 0, absent = 0, leave = 0;
        for (Map<String, Object> row : jdbc.queryForList(
                "select status, count(*) as n from current_crew_attendance where farm_id = ? and work_date = ? group by status",
                farmId, Date.valueOf(date))) {
            int n = ((Number) row.get("n")).intValue();
            switch ((String) row.get("status")) {
                case "present" -> present = n;
                case "half_day" -> halfDay = n;
                case "absent" -> absent = n;
                case "leave" -> leave = n;
                default -> { /* ignore unknown */ }
            }
        }

        int openWo = count("select count(*) from work_orders where farm_id = ? and status in ('assigned', 'in_progress')", farmId);
        int overdueWo = count("select count(*) from work_orders where farm_id = ? and status in ('assigned', 'in_progress') and due_date < ?",
                farmId, Date.valueOf(date));
        int highWo = count("select count(*) from work_orders where farm_id = ? and status in ('assigned', 'in_progress') and priority = 'high'", farmId);
        List<WorkOrderBriefDto> upcoming = jdbc.query("""
                select w.id, w.title, w.priority, w.status, w.due_date, z.code as zone_code
                  from work_orders w
                  left join zones z on z.id = w.zone_id and z.farm_id = w.farm_id
                 where w.farm_id = ? and w.status in ('assigned', 'in_progress')
                 order by w.due_date asc nulls last, w.created_at desc
                 limit 10
                """, (rs, i) -> new WorkOrderBriefDto(
                rs.getObject("id", UUID.class),
                rs.getString("title"),
                rs.getString("priority"),
                rs.getString("status"),
                rs.getObject("due_date", LocalDate.class),
                rs.getString("zone_code")), farmId);

        int lots7d = count("""
                select count(*) from trace_lots
                 where farm_id = ? and voided_at is null and harvested_on between ? and ?
                """, farmId, Date.valueOf(date.minusDays(6)), Date.valueOf(date));
        int quarantinedLots = count("""
                select count(*) from trace_lots
                 where farm_id = ? and voided_at is null and quarantine_reason is not null and quarantine_released_at is null
                """, farmId);
        int downEquipment = count("""
                select count(*)
                  from equipment e
                  join lateral (
                      select log_type, back_in_service
                        from equipment_logs l
                       where l.farm_id = e.farm_id and l.equipment_id = e.id
                         and l.log_type in ('breakdown', 'repair')
                       order by l.observed_at desc, l.created_at desc
                       limit 1
                  ) last_log on true
                 where e.farm_id = ? and not e.retired
                   and last_log.log_type = 'breakdown' and not last_log.back_in_service
                """, farmId);
        int activeReservations = count("select count(*) from inv_reservations where farm_id = ? and status = 'active'", farmId);
        int openHolds = count("select count(*) from quarantine_holds where farm_id = ? and released_at is null", farmId);
        int[] alerts = alertCounts(farmId);

        List<MachineMaintenancePromptDto> pmPrompts = companyAnalytics.highRiskMachinePrompts(farmId, date).stream()
                .map(m -> new MachineMaintenancePromptDto(
                        m.equipmentId(), m.code(), m.name(), m.riskScore(), m.riskLevel(),
                        m.reasonCodes(), m.daysSinceLastMaintenance(), m.latestHours(), m.currentlyDown()))
                .toList();

        List<LowStockItemDto> lowStock = List.of();
        UUID orgId = jdbc.queryForObject("select organization_id from farms where id = ?", UUID.class, farmId);
        if (orgId != null && modules.isEnabled(orgId, "inventory")) {
            lowStock = inventory.lowStock(farmId, orgId).stream()
                    .map(s -> new LowStockItemDto(
                            s.itemId(), s.code(), s.name(), s.uomCode(), s.available(), s.reorderThreshold()))
                    .toList();
        }

        return new SupervisorDashboardDto(
                farmId, date, activeWorkers, present, halfDay, absent, leave,
                openWo, overdueWo, highWo, upcoming,
                lots7d, quarantinedLots, downEquipment, activeReservations, openHolds,
                alerts[0], alerts[1], alerts[2],
                penHeatCards(farmId), pmPrompts, lowStock);
    }

    public ManagerDashboardDto manager(UUID farmId, UUID organizationId, LocalDate from, LocalDate to) {
        validateRange(from, to);
        ManagerFinanceBlockDto fin = financeBlock(farmId, organizationId, from, to);

        Map<String, Object> lots = jdbc.queryForMap("""
                select count(*) as n, coalesce(sum(weight_kg), 0) as kg
                  from trace_lots
                 where farm_id = ? and voided_at is null and harvested_on between ? and ?
                """, farmId, Date.valueOf(from), Date.valueOf(to));
        int quarantinedLots = count("""
                select count(*) from trace_lots
                 where farm_id = ? and voided_at is null and quarantine_reason is not null and quarantine_released_at is null
                """, farmId);

        int activeWorkers = count("select count(*) from crew_workers where farm_id = ? and active", farmId);
        int attendanceEntries = count(
                "select count(*) from current_crew_attendance where farm_id = ? and work_date between ? and ?",
                farmId, Date.valueOf(from), Date.valueOf(to));
        int incompleteRates = crews.earnings(farmId, from, to).incompleteCount();

        Timestamp tsFrom = Timestamp.from(from.atStartOfDay().toInstant(ZoneOffset.UTC));
        Timestamp tsTo = Timestamp.from(to.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC));
        int equipmentUnits = count("select count(*) from equipment where farm_id = ? and not retired", farmId);
        int breakdowns = count("""
                select count(*) from equipment_logs
                 where farm_id = ? and log_type = 'breakdown' and observed_at >= ? and observed_at < ?
                """, farmId, tsFrom, tsTo);
        int unpricedEq = count("""
                select count(*) from equipment_logs
                 where farm_id = ? and inv_ledger_id is null
                   and log_type in ('fuel', 'maintenance', 'repair')
                   and cost_idr is null and observed_at >= ? and observed_at < ?
                """, farmId, tsFrom, tsTo);

        int openWo = count("select count(*) from work_orders where farm_id = ? and status in ('assigned', 'in_progress')", farmId);
        int overdueWo = count("select count(*) from work_orders where farm_id = ? and status in ('assigned', 'in_progress') and due_date < ?",
                farmId, Date.valueOf(to));
        int openHolds = count("select count(*) from quarantine_holds where farm_id = ? and released_at is null", farmId);
        int[] alerts = alertCounts(farmId);

        return new ManagerDashboardDto(
                farmId, from, to, fin,
                ((Number) lots.get("n")).intValue(),
                scale2((BigDecimal) lots.get("kg")),
                quarantinedLots,
                activeWorkers, attendanceEntries, incompleteRates,
                equipmentUnits, breakdowns, unpricedEq,
                openWo, overdueWo, openHolds,
                alerts[0], alerts[1],
                penHeatCards(farmId));
    }

    public OwnerDashboardDto owner(UUID organizationId, List<Farm> orgFarms, LocalDate from, LocalDate to) {
        validateRange(from, to);
        boolean agEnabled = modules.isEnabled(organizationId, "ag_business");
        List<OwnerFarmRowDto> rows = new ArrayList<>();
        int totalLots = 0, totalQuarantined = 0, totalOverBudget = 0, totalCritical = 0, totalHeatPens = 0;
        BigDecimal totalWeight = BigDecimal.ZERO;
        BigDecimal totalIncome = BigDecimal.ZERO;
        BigDecimal totalKnownCost = BigDecimal.ZERO;
        boolean anyIncomplete = false;
        String currency = "IDR";

        for (Farm f : orgFarms) {
            Map<String, Object> lots = jdbc.queryForMap("""
                    select count(*) as n, coalesce(sum(weight_kg), 0) as kg
                      from trace_lots
                     where farm_id = ? and voided_at is null and harvested_on between ? and ?
                    """, f.getId(), Date.valueOf(from), Date.valueOf(to));
            int lotsN = ((Number) lots.get("n")).intValue();
            BigDecimal lotsKg = scale2((BigDecimal) lots.get("kg"));
            int qLots = count("""
                    select count(*) from trace_lots
                     where farm_id = ? and voided_at is null and quarantine_reason is not null and quarantine_released_at is null
                    """, f.getId());
            int[] alerts = alertCounts(f.getId());
            int heatPens = (int) penHeatCards(f.getId()).stream().filter(PenHeatCardDto::heatAlertActive).count();

            BigDecimal income = null, knownCost = null, exactCost = null, margin = null;
            boolean inc = false;
            List<String> reasons = List.of();
            int overBudget = 0;
            if (agEnabled) {
                FinanceMarginSummaryDto ms = finance.marginSummary(f.getId(), organizationId, from, to);
                List<BudgetVarianceDto> bv = finance.budgetVariance(f.getId(), from, to);
                currency = ms.currency();
                income = ms.totalIncomeIdr();
                knownCost = ms.knownTotalCostIdr();
                exactCost = ms.totalCostIdr();
                margin = ms.marginIdr();
                inc = ms.incomplete();
                reasons = ms.missingReasons();
                overBudget = (int) bv.stream().filter(BudgetVarianceDto::overBudget).count();
                totalIncome = totalIncome.add(nz(income));
                totalKnownCost = totalKnownCost.add(nz(knownCost));
                if (inc) anyIncomplete = true;
            } else {
                anyIncomplete = true;
            }

            totalLots += lotsN;
            totalWeight = totalWeight.add(lotsKg);
            totalQuarantined += qLots;
            totalOverBudget += overBudget;
            totalCritical += alerts[0];
            totalHeatPens += heatPens;

            rows.add(new OwnerFarmRowDto(
                    f.getId(), f.getCode(), f.getName(),
                    lotsN, lotsKg, qLots,
                    income, knownCost, exactCost, margin,
                    inc, reasons, overBudget, alerts[0], heatPens));
        }

        BigDecimal orgTotalCost = (!agEnabled || anyIncomplete) ? null : scale2(totalKnownCost);
        BigDecimal orgIncome = !agEnabled ? null : scale2(totalIncome);
        BigDecimal orgMargin = (!agEnabled || anyIncomplete) ? null : orgIncome.subtract(orgTotalCost);

        return new OwnerDashboardDto(
                organizationId, from, to, currency,
                rows.size(), totalLots, scale2(totalWeight), totalQuarantined,
                orgIncome, agEnabled ? scale2(totalKnownCost) : null, orgTotalCost, orgMargin,
                anyIncomplete, totalOverBudget, totalCritical, totalHeatPens,
                rows);
    }

    private ManagerFinanceBlockDto financeBlock(UUID farmId, UUID organizationId, LocalDate from, LocalDate to) {
        if (!modules.isEnabled(organizationId, "ag_business")) {
            return new ManagerFinanceBlockDto(false, "IDR", null, null, null, null, null, false, List.of(), 0, 0, 0);
        }
        FinanceMarginSummaryDto ms = finance.marginSummary(farmId, organizationId, from, to);
        List<BudgetVarianceDto> bv = finance.budgetVariance(farmId, from, to);
        int over = (int) bv.stream().filter(BudgetVarianceDto::overBudget).count();
        int incBudgets = (int) bv.stream().filter(BudgetVarianceDto::incomplete).count();
        return new ManagerFinanceBlockDto(
                true, ms.currency(), ms.totalIncomeIdr(), ms.knownTotalCostIdr(),
                ms.totalCostIdr(), ms.marginIdr(), ms.marginPct(),
                ms.incomplete(), ms.missingReasons(),
                bv.size(), over, incBudgets);
    }

    private List<PenHeatCardDto> penHeatCards(UUID farmId) {
        List<PenAnalyticsDto> list = faunaAnalytics.analytics(farmId);
        List<PenHeatCardDto> out = new ArrayList<>(list.size());
        for (PenAnalyticsDto p : list) {
            FaunaThiSummary t = p.thi();
            FaunaStockingSummary s = p.stocking();
            boolean alert = t != null && ((t.hoursCritical() != null && t.hoursCritical() > 0)
                    || (t.hoursMild() != null && t.hoursMild() > 0));
            out.add(new PenHeatCardDto(
                    p.penId(), p.code(), p.name(),
                    t == null ? null : t.date(),
                    t == null ? null : t.status(),
                    t == null ? null : t.maxThi(),
                    t == null ? null : t.meanThi(),
                    t == null ? null : t.hoursMild(),
                    t == null ? null : t.hoursCritical(),
                    s == null ? null : s.totalHeads(),
                    s == null ? null : s.utilizationRatio(),
                    alert));
        }
        return out;
    }

    private int[] alertCounts(UUID farmId) {
        int critical = 0, warning = 0, info = 0;
        for (Map<String, Object> row : jdbc.queryForList("""
                select severity, count(*) as n
                  from anomaly_alerts
                 where farm_id = ? and status in ('OPEN', 'ACKNOWLEDGED')
                 group by severity
                """, farmId)) {
            int n = ((Number) row.get("n")).intValue();
            switch ((String) row.get("severity")) {
                case "CRITICAL" -> critical = n;
                case "WARNING" -> warning = n;
                case "INFO" -> info = n;
                default -> { /* ignore */ }
            }
        }
        return new int[]{critical, warning, info};
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    private static void validateRange(LocalDate from, LocalDate to) {
        if (to.isBefore(from)) throw new IllegalArgumentException("to date must not be before from date");
        if (ChronoUnit.DAYS.between(from, to) > 366) throw new IllegalArgumentException("date range must be at most 366 days");
    }

    private static BigDecimal nz(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }
    private static BigDecimal scale2(BigDecimal v) { return nz(v).setScale(2, RoundingMode.HALF_UP); }
}
