package com.bumi.agropastura.dashboard;

import com.bumi.agropastura.company.CompanyAnalyticsService;
import com.bumi.agropastura.crews.CrewService;
import com.bumi.agropastura.dashboard.RoleDashboardDtos.*;
import com.bumi.agropastura.dto.CoreOpsDtos.FaunaStockingSummary;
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

        Map<String, Object> woCounts = jdbc.queryForMap("""
                select count(*) filter (where status in ('assigned', 'in_progress')) as open_n,
                       count(*) filter (where status in ('assigned', 'in_progress') and due_date < ?) as overdue_n,
                       count(*) filter (where status in ('assigned', 'in_progress') and priority = 'high') as high_n
                  from work_orders
                 where farm_id = ?
                """, Date.valueOf(date), farmId);
        int openWo = ((Number) woCounts.get("open_n")).intValue();
        int overdueWo = ((Number) woCounts.get("overdue_n")).intValue();
        int highWo = ((Number) woCounts.get("high_n")).intValue();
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

        Map<String, Object> lotCounts = jdbc.queryForMap("""
                select count(*) filter (where harvested_on between ? and ?) as lots_7d,
                       count(*) filter (where quarantine_reason is not null and quarantine_released_at is null) as q_lots
                  from trace_lots
                 where farm_id = ? and voided_at is null
                """, Date.valueOf(date.minusDays(6)), Date.valueOf(date), farmId);
        int lots7d = ((Number) lotCounts.get("lots_7d")).intValue();
        int quarantinedLots = ((Number) lotCounts.get("q_lots")).intValue();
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
        boolean agEnabled = modules.isEnabled(organizationId, "ag_business");
        FarmFinanceBundle bundle = agEnabled
                ? finance.farmFinanceBundle(farmId, organizationId, from, to, null)
                : null;
        ManagerFinanceBlockDto fin = toFinanceBlock(bundle);

        Map<String, Object> lots = jdbc.queryForMap("""
                select count(*) filter (where harvested_on between ? and ?) as n,
                       coalesce(sum(weight_kg) filter (where harvested_on between ? and ?), 0) as kg,
                       count(*) filter (where quarantine_reason is not null and quarantine_released_at is null) as q_n
                  from trace_lots
                 where farm_id = ? and voided_at is null
                """, Date.valueOf(from), Date.valueOf(to), Date.valueOf(from), Date.valueOf(to), farmId);
        int quarantinedLots = ((Number) lots.get("q_n")).intValue();

        int activeWorkers = count("select count(*) from crew_workers where farm_id = ? and active", farmId);
        int attendanceEntries = count(
                "select count(*) from current_crew_attendance where farm_id = ? and work_date between ? and ?",
                farmId, Date.valueOf(from), Date.valueOf(to));
        int incompleteRates = bundle != null
                ? bundle.labourIncompleteCount()
                : crews.earnings(farmId, from, to).incompleteCount();

        Timestamp tsFrom = Timestamp.from(from.atStartOfDay().toInstant(ZoneOffset.UTC));
        Timestamp tsTo = Timestamp.from(to.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC));
        Map<String, Object> eqCounts = jdbc.queryForMap("""
                select (select count(*) from equipment where farm_id = ? and not retired) as units,
                       count(*) filter (where log_type = 'breakdown') as breakdowns,
                       count(*) filter (where inv_ledger_id is null
                                          and log_type in ('fuel', 'maintenance', 'repair')
                                          and cost_idr is null) as unpriced
                  from equipment_logs
                 where farm_id = ? and observed_at >= ? and observed_at < ?
                """, farmId, farmId, tsFrom, tsTo);
        int equipmentUnits = ((Number) eqCounts.get("units")).intValue();
        int breakdowns = ((Number) eqCounts.get("breakdowns")).intValue();
        int unpricedEq = ((Number) eqCounts.get("unpriced")).intValue();

        Map<String, Object> woCounts = jdbc.queryForMap("""
                select count(*) filter (where status in ('assigned', 'in_progress')) as open_n,
                       count(*) filter (where status in ('assigned', 'in_progress') and due_date < ?) as overdue_n
                  from work_orders
                 where farm_id = ?
                """, Date.valueOf(to), farmId);
        int openWo = ((Number) woCounts.get("open_n")).intValue();
        int overdueWo = ((Number) woCounts.get("overdue_n")).intValue();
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
        AllocationPolicyDto sharedPolicy = agEnabled ? finance.allocationPolicy(organizationId) : null;
        List<OwnerFarmRowDto> rows = new ArrayList<>();
        int totalLots = 0, totalQuarantined = 0, totalOverBudget = 0, totalCritical = 0, totalHeatPens = 0;
        BigDecimal totalWeight = BigDecimal.ZERO;
        BigDecimal totalIncome = BigDecimal.ZERO;
        BigDecimal totalKnownCost = BigDecimal.ZERO;
        boolean anyIncomplete = false;
        String currency = "IDR";

        UUID[] orgFarmIds = orgFarms.stream().map(Farm::getId).toArray(UUID[]::new);
        Map<UUID, int[]> lotsCountByFarm = new HashMap<>();
        Map<UUID, BigDecimal> lotsKgByFarm = new HashMap<>();
        if (orgFarmIds.length > 0) {
            jdbc.query(con -> {
                var ps = con.prepareStatement("""
                        select farm_id,
                               count(*) filter (where harvested_on between ? and ?) as n,
                               coalesce(sum(weight_kg) filter (where harvested_on between ? and ?), 0) as kg,
                               count(*) filter (where quarantine_reason is not null and quarantine_released_at is null) as q_n
                          from trace_lots
                         where farm_id = any(?) and voided_at is null
                         group by farm_id
                        """);
                ps.setDate(1, Date.valueOf(from));
                ps.setDate(2, Date.valueOf(to));
                ps.setDate(3, Date.valueOf(from));
                ps.setDate(4, Date.valueOf(to));
                ps.setArray(5, con.createArrayOf("uuid", orgFarmIds));
                return ps;
            }, rs -> {
                UUID fid = rs.getObject("farm_id", UUID.class);
                lotsCountByFarm.put(fid, new int[]{rs.getInt("n"), rs.getInt("q_n")});
                lotsKgByFarm.put(fid, scale2(rs.getBigDecimal("kg")));
            });
        }

        Map<UUID, Integer> criticalByFarm = criticalAlertCounts(orgFarmIds);

        for (Farm f : orgFarms) {
            int[] lc = lotsCountByFarm.getOrDefault(f.getId(), new int[]{0, 0});
            int lotsN = lc[0];
            BigDecimal lotsKg = lotsKgByFarm.getOrDefault(f.getId(), BigDecimal.ZERO.setScale(2));
            int qLots = lc[1];
            int critical = criticalByFarm.getOrDefault(f.getId(), 0);
            int heatPens = (int) penHeatCards(f).stream().filter(PenHeatCardDto::heatAlertActive).count();

            BigDecimal income = null, knownCost = null, exactCost = null, margin = null;
            boolean inc = false;
            List<String> reasons = List.of();
            int overBudget = 0;
            if (agEnabled) {
                FarmFinanceBundle bundle = finance.farmFinanceBundle(f.getId(), organizationId, from, to, sharedPolicy);
                FinanceMarginSummaryDto ms = bundle.marginSummary();
                List<BudgetVarianceDto> bv = bundle.budgetVariance();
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
            totalCritical += critical;
            totalHeatPens += heatPens;

            rows.add(new OwnerFarmRowDto(
                    f.getId(), f.getCode(), f.getName(),
                    lotsN, lotsKg, qLots,
                    income, knownCost, exactCost, margin,
                    inc, reasons, overBudget, critical, heatPens));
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

    private ManagerFinanceBlockDto toFinanceBlock(FarmFinanceBundle bundle) {
        if (bundle == null) {
            return new ManagerFinanceBlockDto(false, "IDR", null, null, null, null, null, false, List.of(), 0, 0, 0);
        }
        FinanceMarginSummaryDto ms = bundle.marginSummary();
        List<BudgetVarianceDto> bv = bundle.budgetVariance();
        int over = (int) bv.stream().filter(BudgetVarianceDto::overBudget).count();
        int incBudgets = (int) bv.stream().filter(BudgetVarianceDto::incomplete).count();
        return new ManagerFinanceBlockDto(
                true, ms.currency(), ms.totalIncomeIdr(), ms.knownTotalCostIdr(),
                ms.totalCostIdr(), ms.marginIdr(), ms.marginPct(),
                ms.incomplete(), ms.missingReasons(),
                bv.size(), over, incBudgets);
    }

    private List<PenHeatCardDto> penHeatCards(UUID farmId) {
        return toPenHeatCards(faunaAnalytics.analytics(farmId));
    }

    private List<PenHeatCardDto> penHeatCards(Farm farm) {
        return toPenHeatCards(faunaAnalytics.analytics(farm));
    }

    private List<PenHeatCardDto> toPenHeatCards(List<PenAnalyticsDto> list) {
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

    /** Open or acknowledged critical alerts per farm; a farm with none has no entry. */
    private Map<UUID, Integer> criticalAlertCounts(UUID[] farmIds) {
        Map<UUID, Integer> out = new HashMap<>();
        jdbc.query(con -> {
            var ps = con.prepareStatement("""
                    select farm_id, count(*) as n
                      from anomaly_alerts
                     where farm_id = any(?) and severity = 'CRITICAL' and status in ('OPEN', 'ACKNOWLEDGED')
                     group by farm_id
                    """);
            ps.setArray(1, con.createArrayOf("uuid", farmIds));
            return ps;
        }, rs -> {
            out.put(rs.getObject("farm_id", UUID.class), rs.getInt("n"));
        });
        return out;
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
