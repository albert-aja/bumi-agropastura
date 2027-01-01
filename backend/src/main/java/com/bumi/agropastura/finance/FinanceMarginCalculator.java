package com.bumi.agropastura.finance;

import com.bumi.agropastura.crews.CrewDtos.EarningsSummaryDto;
import com.bumi.agropastura.crews.CrewService;
import com.bumi.agropastura.finance.FinanceDtos.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Margin rollups, overhead allocation, and budget variance. */
@Service
@RequiredArgsConstructor
class FinanceMarginCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal M2_PER_HA = BigDecimal.valueOf(10000);

    private final JdbcTemplate jdbc;
    private final CrewService crews;
    private final FinanceLedgerService ledger;

    /** {@code end} is exclusive and null while the crop is still in the ground. */
    private record BatchPeriod(UUID id, LocalDate start, LocalDate end) {}

    private static UUID batchAt(Map<UUID, List<BatchPeriod>> zoneBatches, UUID zoneId, LocalDate day) {
        if (zoneId == null) return null;
        return zoneBatches.getOrDefault(zoneId, List.of()).stream()
                .filter(b -> !day.isBefore(b.start()) && (b.end() == null || day.isBefore(b.end())))
                .map(BatchPeriod::id)
                .findFirst().orElse(null);
    }

    private record ExpenseRow(
            LocalDate expenseDate,
            String category,
            String targetType,
            UUID blockId,
            UUID zoneId,
            UUID batchId,
            UUID groupId,
            BigDecimal amountIdr
    ) {}

    private record InvIssueRow(
            String referenceType,
            UUID referenceId,
            BigDecimal totalCostIdr,
            Timestamp createdAt,
            String itemCategory
    ) {}

    private record EquipmentLogRow(
            String logType,
            Timestamp observedAt,
            BigDecimal costIdr
    ) {}

    private record HeadDeltaRow(LocalDate day, int delta) {}

    public List<BudgetVarianceDto> budgetVariance(UUID farmId, LocalDate from, LocalDate to) {
        validateRange(from, to);
        List<FarmBudgetDto> budgets = ledger.listBudgets(farmId, "active").stream()
                .filter(b -> !b.periodEnd().isBefore(from) && !b.periodStart().isAfter(to))
                .toList();
        if (budgets.isEmpty()) return List.of();
        Timestamp tsFrom = Timestamp.from(from.atStartOfDay().toInstant(ZoneOffset.UTC));
        Timestamp tsTo = Timestamp.from(to.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC));
        List<ExpenseRow> expenses = loadExpenseRows(farmId, from, to);
        List<InvIssueRow> issues = loadInvIssueRows(farmId, tsFrom, tsTo);
        List<EquipmentLogRow> eqLogs = loadEquipmentLogRows(farmId, tsFrom, tsTo);
        CrewService.EarningsSnapshot crewSnap = crews.loadEarningsSnapshot(farmId, from, to);
        return computeBudgetVariances(budgets, from, to, expenses, issues, eqLogs, crewSnap);
    }

    public FinanceMarginSummaryDto marginSummary(UUID farmId, UUID organizationId, LocalDate from, LocalDate to) {
        return computeFarmFinance(farmId, organizationId, from, to, ledger.allocationPolicy(organizationId), false).marginSummary();
    }

    /**
     * Computes margin summary and budget variance for one farm in a single pass with zero duplicate SQL queries.
     * Callers aggregating multiple farms in one organization pass the shared {@code policy} loaded once.
     */
    public FinanceService.FarmFinanceBundle farmFinanceBundle(UUID farmId, UUID organizationId, LocalDate from, LocalDate to,
                                               AllocationPolicyDto policy) {
        return computeFarmFinance(farmId, organizationId, from, to,
                policy != null ? policy : ledger.allocationPolicy(organizationId), true);
    }

    private FinanceService.FarmFinanceBundle computeFarmFinance(UUID farmId, UUID organizationId, LocalDate from, LocalDate to,
                                                 AllocationPolicyDto policy, boolean includeBudgets) {
        validateRange(from, to);
        Timestamp tsFrom = Timestamp.from(from.atStartOfDay().toInstant(ZoneOffset.UTC));
        Timestamp tsTo = Timestamp.from(to.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC));

        // Load crop batches overlapping [from, to]
        Map<UUID, UnitAccum> batches = new LinkedHashMap<>();
        // a zone holds one crop after another, so its costs and income belong to the batch of their date
        Map<UUID, List<BatchPeriod>> zoneBatches = new HashMap<>();
        ZoneId farmTime = ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?",
                String.class, farmId));
        jdbc.query("""
                select b.id, z.code as zone_code, z.area_m2, b.zone_id, b.start_date, b.end_date
                  from batches b
                  join zones z on z.id = b.zone_id and z.farm_id = b.farm_id
                 where b.farm_id = ?
                   and b.status in ('active', 'closed')
                   and b.start_date <= ?
                   and (b.end_date is null or b.end_date >= ?)
                 order by z.code, b.start_date
                """, (rs, i) -> {
            UUID batchId = rs.getObject("id", UUID.class);
            UUID zoneId = rs.getObject("zone_id", UUID.class);
            BigDecimal areaHa = rs.getBigDecimal("area_m2").divide(M2_PER_HA, 4, RoundingMode.HALF_UP);
            String label = rs.getString("zone_code") + " · " + batchId.toString().substring(0, 8);
            batches.put(batchId, new UnitAccum("batch", batchId, label, areaHa));
            zoneBatches.computeIfAbsent(zoneId, k -> new ArrayList<>()).add(new BatchPeriod(batchId,
                    rs.getObject("start_date", LocalDate.class), rs.getObject("end_date", LocalDate.class)));
            return null;
        }, farmId, Date.valueOf(to), Date.valueOf(from));

        // Load aquaculture cohorts (overhead is not allocated to aqua cohorts in Task 6)
        Map<UUID, UnitAccum> aquaCohorts = new LinkedHashMap<>();
        jdbc.query("select c.id, c.code, p.code as profile_code"
                        + " from aqua_cohorts c"
                        + " join aqua_profile_versions v on v.id = c.aqua_profile_version_id"
                        + " join aqua_profiles p on p.id = v.aqua_profile_id"
                        + " where c.farm_id = ? order by c.code",
                (rs, i) -> {
                    UUID cohortId = rs.getObject("id", UUID.class);
                    UnitAccum u = new UnitAccum("aqua_cohort", cohortId,
                            rs.getString("code") + " · " + rs.getString("profile_code"), BigDecimal.ZERO);
                    u.missing.add("overhead_not_allocated");
                    aquaCohorts.put(cohortId, u);
                    return null;
                }, farmId);

        // Load livestock herds and batch head-day events in a single query per farm
        List<Object[]> herdRows = jdbc.query(
                "select id, code, name, initial_head from animal_groups where farm_id = ? order by code",
                (rs, i) -> new Object[]{
                        rs.getObject("id", UUID.class),
                        rs.getString("code") + " · " + rs.getString("name"),
                        rs.getInt("initial_head")
                }, farmId);
        Map<UUID, List<HeadDeltaRow>> headEventsByGroup = herdRows.isEmpty()
                ? Map.of()
                : loadHeadEventsByGroup(farmId, to);
        Map<UUID, UnitAccum> herds = new LinkedHashMap<>();
        for (Object[] hr : herdRows) {
            UUID groupId = (UUID) hr[0];
            String label = (String) hr[1];
            int initialHead = (Integer) hr[2];
            BigDecimal headDays = computeHeadDaysFromEvents(
                    headEventsByGroup.getOrDefault(groupId, List.of()), initialHead, from, to);
            herds.put(groupId, new UnitAccum("herd", groupId, label, headDays));
        }

        // Load output_kg from trace_lots for basis/cost-per-unit
        jdbc.query("""
                select source_batch_id, source_group_id, coalesce(sum(weight_kg), 0) as kg
                  from trace_lots
                 where farm_id = ? and voided_at is null and harvested_on between ? and ?
                 group by source_batch_id, source_group_id
                """, (rs, i) -> {
            BigDecimal kg = nz(rs.getBigDecimal("kg"));
            UUID batchId = rs.getObject("source_batch_id", UUID.class);
            UUID groupId = rs.getObject("source_group_id", UUID.class);
            if (batchId != null && batches.containsKey(batchId)) batches.get(batchId).outputKg = batches.get(batchId).outputKg.add(kg);
            if (groupId != null && herds.containsKey(groupId)) herds.get(groupId).outputKg = herds.get(groupId).outputKg.add(kg);
            return null;
        }, farmId, Date.valueOf(from), Date.valueOf(to));

        Set<String> farmMissing = new LinkedHashSet<>();
        BigDecimal overheadPool = BigDecimal.ZERO;

        // 1. Direct manual expenses (loaded once, reused for budgets)
        BigDecimal expenseTotal = BigDecimal.ZERO;
        List<ExpenseRow> expenses = loadExpenseRows(farmId, from, to);
        for (ExpenseRow row : expenses) {
            BigDecimal amt = nz(row.amountIdr());
            expenseTotal = expenseTotal.add(amt);
            if (row.batchId() != null && batches.containsKey(row.batchId())) {
                batches.get(row.batchId()).directCost = batches.get(row.batchId()).directCost.add(amt);
            } else if (batchAt(zoneBatches, row.zoneId(), row.expenseDate()) != null) {
                UnitAccum unit = batches.get(batchAt(zoneBatches, row.zoneId(), row.expenseDate()));
                unit.directCost = unit.directCost.add(amt);
            } else if (row.groupId() != null && herds.containsKey(row.groupId())) {
                herds.get(row.groupId()).directCost = herds.get(row.groupId()).directCost.add(amt);
            } else {
                overheadPool = overheadPool.add(amt);
            }
        }

        // 2. Inventory stock issues (movement_type = 'issue', joined with item category once for budgets)
        BigDecimal stockTotal = BigDecimal.ZERO;
        List<InvIssueRow> issues = loadInvIssueRows(farmId, tsFrom, tsTo);
        for (InvIssueRow row : issues) {
            String refType = row.referenceType();
            UUID refId = row.referenceId();
            BigDecimal cost = row.totalCostIdr();
            UnitAccum target = null;
            if ("zone".equals(refType) && refId != null) {
                UUID batchId = batchAt(zoneBatches, refId, row.createdAt().toInstant().atZone(farmTime).toLocalDate());
                if (batchId != null) target = batches.get(batchId);
            } else if ("herd".equals(refType) && refId != null && herds.containsKey(refId)) {
                target = herds.get(refId);
            } else if ("aqua_cohort".equals(refType) && refId != null && aquaCohorts.containsKey(refId)) {
                target = aquaCohorts.get(refId);
            }
            if (cost == null) {
                farmMissing.add("unpriced_stock_issues");
                if (target != null) target.missing.add("unpriced_stock_issues");
            } else {
                stockTotal = stockTotal.add(cost);
                if (target != null) target.directCost = target.directCost.add(cost);
                else overheadPool = overheadPool.add(cost);
            }
        }

        // 3. Labour cost from CrewService (loaded once, reused for budgets & manager dashboard)
        CrewService.EarningsSnapshot crewSnap = crews.loadEarningsSnapshot(farmId, from, to);
        EarningsSummaryDto earnings = crews.earningsForRange(crewSnap, from, to);
        BigDecimal labourTotal = nz(earnings.knownTotalPayIdr());
        overheadPool = overheadPool.add(labourTotal);
        if (earnings.incompleteCount() > 0) farmMissing.add("missing_worker_rates");

        // 4. Equipment direct logs (inv_ledger_id is null prevents double counting; loaded once for budgets)
        List<EquipmentLogRow> eqLogs = loadEquipmentLogRows(farmId, tsFrom, tsTo);
        BigDecimal equipmentTotal = BigDecimal.ZERO;
        int unpricedEq = 0;
        for (EquipmentLogRow row : eqLogs) {
            if (row.costIdr() == null) unpricedEq++;
            else equipmentTotal = equipmentTotal.add(row.costIdr());
        }
        overheadPool = overheadPool.add(equipmentTotal);
        if (unpricedEq > 0) farmMissing.add("unpriced_equipment_logs");

        // 5. Internal transfers (assign to destination unit without inflating farm total; exclude stock-moving transfers costed via inv_ledger)
        List<Map<String, Object>> transfers = jdbc.queryForList("""
                select dest_domain, dest_entity_id, total_cost, transfer_date
                  from current_internal_transfers
                 where farm_id = ? and transfer_date between ? and ? and inv_ledger_id is null
                """, farmId, Date.valueOf(from), Date.valueOf(to));
        for (Map<String, Object> row : transfers) {
            String destDomain = (String) row.get("dest_domain");
            UUID destId = (UUID) row.get("dest_entity_id");
            BigDecimal cost = (BigDecimal) row.get("total_cost");
            UnitAccum target = null;
            if (("crop".equals(destDomain) || "horticulture_hydroponics".equals(destDomain)) && destId != null) {
                if (batches.containsKey(destId)) target = batches.get(destId);
                else {
                    UUID batchId = batchAt(zoneBatches, destId, ((Date) row.get("transfer_date")).toLocalDate());
                    if (batchId != null) target = batches.get(batchId);
                }
            } else if ("livestock".equals(destDomain) && destId != null && herds.containsKey(destId)) {
                target = herds.get(destId);
            }
            if (target != null) {
                if (cost == null) target.missing.add("unpriced_transfers");
                else target.transferCost = target.transferCost.add(cost);
            }
        }

        // 5b. Unsettled feedings mark affected herds and the farm incomplete
        List<UUID> unsettledHerds = jdbc.queryForList("""
                select distinct e.group_id
                  from current_lvs_feeding_stock c
                  join livestock_events e on e.id = c.event_id
                 where c.farm_id = ?
                   and c.status in ('short', 'unlinked', 'inventory_off')
                   and e.observed_at >= ? and e.observed_at < ?
                """, UUID.class, farmId, tsFrom, tsTo);
        if (!unsettledHerds.isEmpty()) {
            farmMissing.add("unsettled_feedings");
            for (UUID gid : unsettledHerds) {
                if (herds.containsKey(gid)) {
                    herds.get(gid).missing.add("unsettled_feedings");
                }
            }
        }

        // 5c. Unsettled aquaculture feedings mark affected cohorts and the farm incomplete
        List<UUID> unsettledAquaCohorts = jdbc.queryForList("""
                select distinct e.cohort_id
                  from current_aqua_feeding_stock c
                  join aqua_cohort_events e on e.id = c.event_id
                 where c.farm_id = ?
                   and c.status in ('short', 'unlinked', 'inventory_off')
                   and e.event_at >= ? and e.event_at < ?
                   and not exists (select 1 from aqua_cohort_events n where n.corrects_event_id = e.id)
                """, UUID.class, farmId, tsFrom, tsTo);
        if (!unsettledAquaCohorts.isEmpty()) {
            farmMissing.add("unsettled_feedings");
            for (UUID cid : unsettledAquaCohorts) {
                if (aquaCohorts.containsKey(cid)) {
                    aquaCohorts.get(cid).missing.add("unsettled_feedings");
                }
            }
        }

        // 6. Income
        BigDecimal totalIncome = BigDecimal.ZERO;
        List<Map<String, Object>> incomes = jdbc.queryForList("""
                select i.batch_id, i.zone_id, i.group_id, i.amount_idr, i.income_date,
                       tl.source_batch_id as lot_batch_id, tl.source_group_id as lot_group_id
                  from current_farm_income i
                  left join trace_lots tl on tl.id = i.trace_lot_id and tl.farm_id = i.farm_id
                 where i.farm_id = ? and i.income_date between ? and ?
                """, farmId, Date.valueOf(from), Date.valueOf(to));
        for (Map<String, Object> row : incomes) {
            BigDecimal amt = nz((BigDecimal) row.get("amount_idr"));
            totalIncome = totalIncome.add(amt);
            UUID batchId = firstNonNull((UUID) row.get("batch_id"), (UUID) row.get("lot_batch_id"));
            UUID zoneId = (UUID) row.get("zone_id");
            UUID groupId = firstNonNull((UUID) row.get("group_id"), (UUID) row.get("lot_group_id"));
            if (batchId != null && batches.containsKey(batchId)) {
                batches.get(batchId).income = batches.get(batchId).income.add(amt);
            } else if (batchAt(zoneBatches, zoneId, ((Date) row.get("income_date")).toLocalDate()) != null) {
                UnitAccum unit = batches.get(batchAt(zoneBatches, zoneId, ((Date) row.get("income_date")).toLocalDate()));
                unit.income = unit.income.add(amt);
            } else if (groupId != null && herds.containsKey(groupId)) {
                herds.get(groupId).income = herds.get(groupId).income.add(amt);
            }
        }

        // 7. Allocate farm overhead across crop & livestock pools
        BigDecimal cropDirect = batches.values().stream().map(u -> u.directCost).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal herdDirect = herds.values().stream().map(u -> u.directCost).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal cropOverhead = BigDecimal.ZERO;
        BigDecimal herdOverhead = BigDecimal.ZERO;
        if (overheadPool.signum() > 0) {
            if (!batches.isEmpty() && herds.isEmpty()) {
                cropOverhead = overheadPool;
            } else if (batches.isEmpty() && !herds.isEmpty()) {
                herdOverhead = overheadPool;
            } else if (!batches.isEmpty()) {
                BigDecimal totalDirect = cropDirect.add(herdDirect);
                if ("equal".equals(policy.overheadSplit()) || totalDirect.signum() == 0) {
                    cropOverhead = overheadPool.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
                    herdOverhead = overheadPool.subtract(cropOverhead);
                } else {
                    cropOverhead = overheadPool.multiply(cropDirect).divide(totalDirect, 2, RoundingMode.HALF_UP);
                    herdOverhead = overheadPool.subtract(cropOverhead);
                }
            }
        }

        boolean farmIncomplete = !farmMissing.isEmpty();
        allocatePool(batches.values(), cropOverhead, policy.cropBasis(), farmMissing);
        allocatePool(herds.values(), herdOverhead, policy.livestockBasis(), farmMissing);

        List<UnitMarginDto> batchDtos = batches.values().stream()
                .map(u -> toUnitDto(u, policy.cropBasis())).toList();
        List<UnitMarginDto> herdDtos = herds.values().stream()
                .map(u -> toUnitDto(u, policy.livestockBasis())).toList();
        List<UnitMarginDto> aquaCohortDtos = aquaCohorts.values().stream()
                .map(u -> toUnitDto(u, "head_days")).toList();

        BigDecimal knownTotalCost = scale2(expenseTotal.add(stockTotal).add(labourTotal).add(equipmentTotal));
        totalIncome = scale2(totalIncome);
        BigDecimal totalCost = farmIncomplete ? null : knownTotalCost;
        BigDecimal margin = farmIncomplete ? null : totalIncome.subtract(totalCost);
        BigDecimal marginPct = farmIncomplete || totalIncome.signum() == 0
                ? null
                : margin.multiply(HUNDRED).divide(totalIncome, 2, RoundingMode.HALF_UP);

        FinanceMarginSummaryDto summary = new FinanceMarginSummaryDto(
                from, to, policy.currency(), policy,
                totalIncome, scale2(expenseTotal), scale2(stockTotal), scale2(labourTotal), scale2(equipmentTotal),
                knownTotalCost, totalCost, margin, marginPct, farmIncomplete, List.copyOf(farmMissing),
                batchDtos, herdDtos, aquaCohortDtos);

        List<BudgetVarianceDto> variance = List.of();
        if (includeBudgets) {
            List<FarmBudgetDto> budgets = ledger.listBudgets(farmId, "active").stream()
                    .filter(b -> !b.periodEnd().isBefore(from) && !b.periodStart().isAfter(to))
                    .toList();
            variance = computeBudgetVariances(budgets, from, to, expenses, issues, eqLogs, crewSnap);
        }
        return new FinanceService.FarmFinanceBundle(summary, variance, earnings.incompleteCount());
    }

    private List<BudgetVarianceDto> computeBudgetVariances(
            List<FarmBudgetDto> budgets, LocalDate from, LocalDate to,
            List<ExpenseRow> expenses, List<InvIssueRow> issues,
            List<EquipmentLogRow> eqLogs, CrewService.EarningsSnapshot crewSnap) {
        List<BudgetVarianceDto> out = new ArrayList<>(budgets.size());
        for (FarmBudgetDto b : budgets) {
            LocalDate pFrom = b.periodStart().isAfter(from) ? b.periodStart() : from;
            LocalDate pTo = b.periodEnd().isBefore(to) ? b.periodEnd() : to;
            BigDecimal known = BigDecimal.ZERO;
            Set<String> missing = new LinkedHashSet<>();

            // 1. Direct manual expenses matching category + target
            for (ExpenseRow e : expenses) {
                if (e.expenseDate().isBefore(pFrom) || e.expenseDate().isAfter(pTo)) continue;
                if (!"all".equals(b.category()) && !Objects.equals(b.category(), e.category())) continue;
                if (!matchesExpenseTarget(e, b.targetType(), b.blockId(), b.zoneId(), b.batchId(), b.groupId())) continue;
                known = known.add(nz(e.amountIdr()));
            }

            // 2. Stock issues (inv_ledger.movement_type = 'issue')
            Timestamp tsFrom = Timestamp.from(pFrom.atStartOfDay().toInstant(ZoneOffset.UTC));
            Timestamp tsTo = Timestamp.from(pTo.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC));
            if (matchesInvCategory(b.category()) && !"block".equals(b.targetType()) && !"batch".equals(b.targetType())) {
                String wantedCat = "all".equals(b.category()) ? null : budgetToInvCategory(b.category());
                int unpriced = 0;
                for (InvIssueRow l : issues) {
                    if (l.createdAt().before(tsFrom) || !l.createdAt().before(tsTo)) continue;
                    if (wantedCat != null && !Objects.equals(wantedCat, l.itemCategory())) continue;
                    if ("zone".equals(b.targetType()) && b.zoneId() != null) {
                        if (!"zone".equals(l.referenceType()) || !b.zoneId().equals(l.referenceId())) continue;
                    } else if ("herd".equals(b.targetType()) && b.groupId() != null) {
                        if (!"herd".equals(l.referenceType()) || !b.groupId().equals(l.referenceId())) continue;
                    }
                    if (l.totalCostIdr() == null) unpriced++;
                    else known = known.add(l.totalCostIdr());
                }
                if (unpriced > 0) missing.add("unpriced_stock_issues");
            }

            // 3. Labour from CrewService snapshot (farm-level budgets only)
            if ("farm".equals(b.targetType()) && ("labour".equals(b.category()) || "all".equals(b.category()))) {
                EarningsSummaryDto earnings = crews.earningsForRange(crewSnap, pFrom, pTo);
                known = known.add(nz(earnings.knownTotalPayIdr()));
                if (earnings.incompleteCount() > 0) missing.add("missing_worker_rates");
            }

            // 4. Equipment direct logs (inv_ledger_id is null avoids double-counting stock issues)
            if ("farm".equals(b.targetType()) && ("fuel_energy".equals(b.category()) || "repairs".equals(b.category()) || "all".equals(b.category()))) {
                int unpriced = 0;
                for (EquipmentLogRow eq : eqLogs) {
                    if (eq.observedAt().before(tsFrom) || !eq.observedAt().before(tsTo)) continue;
                    if ("fuel_energy".equals(b.category()) && !"fuel".equals(eq.logType())) continue;
                    if ("repairs".equals(b.category()) && !"maintenance".equals(eq.logType()) && !"repair".equals(eq.logType())) continue;
                    if (eq.costIdr() == null) unpriced++;
                    else known = known.add(eq.costIdr());
                }
                if (unpriced > 0) missing.add("unpriced_equipment_logs");
            }

            known = scale2(known);
            boolean incomplete = !missing.isEmpty();
            BigDecimal actual = incomplete ? null : known;
            BigDecimal variance = incomplete ? null : b.plannedAmountIdr().subtract(actual);
            BigDecimal utilPct = incomplete || b.plannedAmountIdr().signum() == 0
                    ? null
                    : actual.multiply(HUNDRED).divide(b.plannedAmountIdr(), 2, RoundingMode.HALF_UP);
            boolean overBudget = !incomplete && actual.compareTo(b.plannedAmountIdr()) > 0;
            out.add(new BudgetVarianceDto(
                    b.id(), b.budgetCode(), b.name(), b.periodStart(), b.periodEnd(),
                    b.category(), b.targetType(), b.targetLabel(),
                    b.plannedAmountIdr(), known, actual, variance, utilPct,
                    overBudget, incomplete, List.copyOf(missing)));
        }
        return out;
    }

    private List<ExpenseRow> loadExpenseRows(UUID farmId, LocalDate from, LocalDate to) {
        return jdbc.query("""
                select expense_date, category, target_type, block_id, zone_id, batch_id, group_id, amount_idr
                  from current_farm_expenses
                 where farm_id = ? and expense_date between ? and ?
                """, (rs, i) -> new ExpenseRow(
                rs.getObject("expense_date", LocalDate.class),
                rs.getString("category"),
                rs.getString("target_type"),
                rs.getObject("block_id", UUID.class),
                rs.getObject("zone_id", UUID.class),
                rs.getObject("batch_id", UUID.class),
                rs.getObject("group_id", UUID.class),
                rs.getBigDecimal("amount_idr")), farmId, Date.valueOf(from), Date.valueOf(to));
    }

    private List<InvIssueRow> loadInvIssueRows(UUID farmId, Timestamp tsFrom, Timestamp tsTo) {
        return jdbc.query("""
                select l.reference_type, l.reference_id, l.total_cost_idr, l.created_at, i.category as item_category
                  from inv_ledger l
                  join inv_items i on i.id = l.item_id
                 where l.farm_id = ? and l.movement_type = 'issue'
                   and l.created_at >= ? and l.created_at < ?
                """, (rs, i) -> new InvIssueRow(
                rs.getString("reference_type"),
                rs.getObject("reference_id", UUID.class),
                rs.getBigDecimal("total_cost_idr"),
                rs.getTimestamp("created_at"),
                rs.getString("item_category")), farmId, tsFrom, tsTo);
    }

    private List<EquipmentLogRow> loadEquipmentLogRows(UUID farmId, Timestamp tsFrom, Timestamp tsTo) {
        return jdbc.query("""
                select log_type, observed_at, cost_idr
                  from equipment_logs
                 where farm_id = ? and inv_ledger_id is null
                   and log_type in ('fuel', 'maintenance', 'repair')
                   and observed_at >= ? and observed_at < ?
                """, (rs, i) -> new EquipmentLogRow(
                rs.getString("log_type"),
                rs.getTimestamp("observed_at"),
                rs.getBigDecimal("cost_idr")), farmId, tsFrom, tsTo);
    }

    private Map<UUID, List<HeadDeltaRow>> loadHeadEventsByGroup(UUID farmId, LocalDate to) {
        Map<UUID, List<HeadDeltaRow>> map = new HashMap<>();
        jdbc.query("""
                select group_id, livestock_day(farm_id, observed_at) as d, coalesce(livestock_head_delta(livestock_events), 0) as delta
                  from livestock_events
                 where farm_id = ? and livestock_day(farm_id, observed_at) <= ?
                 order by group_id, observed_at
                """, rs -> {
            UUID gid = rs.getObject("group_id", UUID.class);
            LocalDate d = rs.getDate("d").toLocalDate();
            int delta = rs.getInt("delta");
            map.computeIfAbsent(gid, k -> new ArrayList<>()).add(new HeadDeltaRow(d, delta));
        }, farmId, Date.valueOf(to));
        return map;
    }

    private static BigDecimal computeHeadDaysFromEvents(List<HeadDeltaRow> events, int initialHead, LocalDate from, LocalDate to) {
        int head = initialHead;
        Map<LocalDate, Integer> deltas = new HashMap<>();
        for (HeadDeltaRow ev : events) {
            if (ev.day().isBefore(from)) head += ev.delta();
            else deltas.merge(ev.day(), ev.delta(), Integer::sum);
        }
        long headDays = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            head += deltas.getOrDefault(d, 0);
            if (head > 0) headDays += head;
        }
        return BigDecimal.valueOf(headDays);
    }

    private static boolean matchesExpenseTarget(ExpenseRow e, String targetType,
                                                UUID blockId, UUID zoneId, UUID batchId, UUID groupId) {
        if ("block".equals(targetType) && blockId != null) return blockId.equals(e.blockId());
        if ("zone".equals(targetType) && zoneId != null) return zoneId.equals(e.zoneId());
        if ("batch".equals(targetType) && batchId != null) return batchId.equals(e.batchId());
        if ("herd".equals(targetType) && groupId != null) return groupId.equals(e.groupId());
        return true;
    }

    private void allocatePool(Collection<UnitAccum> units, BigDecimal pool, String basis, Set<String> farmMissing) {
        if (units.isEmpty() || pool.signum() == 0) return;
        BigDecimal totalWeight = units.stream().map(u -> u.weight(basis)).reduce(BigDecimal.ZERO, BigDecimal::add);
        int idx = 0;
        BigDecimal assigned = BigDecimal.ZERO;
        for (UnitAccum u : units) {
            idx++;
            u.missing.addAll(farmMissing);
            if (totalWeight.signum() == 0) {
                u.overhead = idx == units.size()
                        ? pool.subtract(assigned)
                        : pool.divide(BigDecimal.valueOf(units.size()), 2, RoundingMode.HALF_UP);
            } else {
                u.overhead = idx == units.size()
                        ? pool.subtract(assigned)
                        : pool.multiply(u.weight(basis)).divide(totalWeight, 2, RoundingMode.HALF_UP);
            }
            assigned = assigned.add(u.overhead);
        }
    }

    private UnitMarginDto toUnitDto(UnitAccum u, String basis) {
        BigDecimal basisVal = u.weight(basis);
        String basisUnit = "area_ha".equals(basis) ? "ha" : "head_days".equals(basis) ? "head_days" : "kg";
        BigDecimal known = scale2(u.directCost.add(u.transferCost).add(u.overhead));
        boolean incomplete = !u.missing.isEmpty();
        BigDecimal total = incomplete ? null : known;
        BigDecimal margin = incomplete ? null : scale2(u.income).subtract(total);
        BigDecimal marginPct = incomplete || u.income.signum() == 0
                ? null
                : margin.multiply(HUNDRED).divide(u.income, 2, RoundingMode.HALF_UP);
        BigDecimal costPerUnit = incomplete || basisVal.signum() == 0
                ? null
                : total.divide(basisVal, 2, RoundingMode.HALF_UP);
        return new UnitMarginDto(
                u.unitType, u.unitId, u.label, basisVal, basisUnit, scale2(u.outputKg),
                scale2(u.income), scale2(u.directCost), scale2(u.transferCost), scale2(u.overhead),
                known, total, margin, marginPct, costPerUnit, incomplete, List.copyOf(u.missing));
    }

    private static boolean matchesInvCategory(String budgetCategory) {
        return switch (budgetCategory) {
            case "all", "seed", "fertilizer", "chemical", "feed", "vet_health", "fuel_energy", "repairs" -> true;
            default -> false;
        };
    }

    private static String budgetToInvCategory(String budgetCategory) {
        return switch (budgetCategory) {
            case "chemical" -> "crop_protection";
            case "vet_health" -> "veterinary";
            case "fuel_energy" -> "fuel";
            case "repairs" -> "spare_part";
            default -> budgetCategory;
        };
    }

    private static void validateRange(LocalDate from, LocalDate to) {
        if (to.isBefore(from)) throw new IllegalArgumentException("to date must not be before from date");
        if (ChronoUnit.DAYS.between(from, to) > 366) throw new IllegalArgumentException("date range must be at most 366 days");
    }

    private static BigDecimal nz(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }
    private static BigDecimal scale2(BigDecimal v) { return nz(v).setScale(2, RoundingMode.HALF_UP); }
    private static UUID firstNonNull(UUID a, UUID b) { return a != null ? a : b; }

    private static final class UnitAccum {
        final String unitType;
        final UUID unitId;
        final String label;
        final BigDecimal primaryBasis;
        BigDecimal outputKg = BigDecimal.ZERO;
        BigDecimal income = BigDecimal.ZERO;
        BigDecimal directCost = BigDecimal.ZERO;
        BigDecimal transferCost = BigDecimal.ZERO;
        BigDecimal overhead = BigDecimal.ZERO;
        final Set<String> missing = new LinkedHashSet<>();

        UnitAccum(String unitType, UUID unitId, String label, BigDecimal primaryBasis) {
            this.unitType = unitType;
            this.unitId = unitId;
            this.label = label;
            this.primaryBasis = primaryBasis == null ? BigDecimal.ZERO : primaryBasis;
        }

        BigDecimal weight(String basis) {
            return "output_kg".equals(basis) ? outputKg : primaryBasis;
        }
    }
}
