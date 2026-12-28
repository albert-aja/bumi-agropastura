package com.bumi.agropastura.finance;

import com.bumi.agropastura.crews.CrewDtos.EarningsSummaryDto;
import com.bumi.agropastura.crews.CrewService;
import com.bumi.agropastura.finance.FinanceDtos.*;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Money/cost management, budgets vs actual, overhead allocation, and margin rollups.
 * Recording and CSV export only — never handles banking or payment disbursement.
 * Missing costs stay null / incomplete = true, never coerced to 0.
 */
@Service
@RequiredArgsConstructor
public class FinanceService {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal M2_PER_HA = BigDecimal.valueOf(10000);

    private final JdbcTemplate jdbc;
    private final CrewService crews;

    public AllocationPolicyDto allocationPolicy(UUID organizationId) {
        return jdbc.query("""
                select organization_id, crop_basis, livestock_basis, overhead_split, currency
                  from finance_allocation_policies
                 where organization_id = ?
                """, (rs, i) -> new AllocationPolicyDto(
                rs.getObject("organization_id", UUID.class),
                rs.getString("crop_basis"),
                rs.getString("livestock_basis"),
                rs.getString("overhead_split"),
                rs.getString("currency")), organizationId)
                .stream().findFirst()
                .orElseGet(() -> new AllocationPolicyDto(organizationId, "area_ha", "head_days", "direct_cost", "IDR"));
    }

    @Transactional
    public AllocationPolicyDto saveAllocationPolicy(UUID organizationId, AllocationPolicyRequest req, UUID userId) {
        jdbc.update("""
                insert into finance_allocation_policies (
                    organization_id, crop_basis, livestock_basis, overhead_split, currency, updated_by, updated_at)
                values (?, ?, ?, ?, 'IDR', ?, now())
                on conflict (organization_id) do update
                   set crop_basis = excluded.crop_basis,
                       livestock_basis = excluded.livestock_basis,
                       overhead_split = excluded.overhead_split,
                       updated_by = excluded.updated_by,
                       updated_at = now()
                """, organizationId, req.cropBasis(), req.livestockBasis(), req.overheadSplit(), userId);
        return allocationPolicy(organizationId);
    }

    public List<FarmExpenseDto> listExpenses(UUID farmId, LocalDate from, LocalDate to, String category) {
        StringBuilder sql = new StringBuilder("""
                select e.id, e.farm_id, e.expense_date, e.category, e.target_type,
                       e.block_id, e.zone_id, e.batch_id, e.group_id,
                       coalesce(g.code, z.code, bk.code, b.id::text, 'Farm') as target_label,
                       e.description, e.vendor_name, e.amount_idr, e.currency,
                       e.receipt_ref, e.note, e.corrects_id, e.voided
                  from current_farm_expenses e
                  left join blocks bk on bk.id = e.block_id and bk.farm_id = e.farm_id
                  left join zones z on z.id = e.zone_id and z.farm_id = e.farm_id
                  left join batches b on b.id = e.batch_id and b.farm_id = e.farm_id
                  left join animal_groups g on g.id = e.group_id and g.farm_id = e.farm_id
                 where e.farm_id = ?
                """);
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        if (from != null) { sql.append(" and e.expense_date >= ?"); args.add(Date.valueOf(from)); }
        if (to != null) { sql.append(" and e.expense_date <= ?"); args.add(Date.valueOf(to)); }
        if (category != null && !category.isBlank()) { sql.append(" and e.category = ?"); args.add(category.trim()); }
        sql.append(" order by e.expense_date desc, e.created_at desc limit 500");

        return jdbc.query(sql.toString(), (rs, i) -> new FarmExpenseDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getObject("expense_date", LocalDate.class),
                rs.getString("category"),
                rs.getString("target_type"),
                rs.getObject("block_id", UUID.class),
                rs.getObject("zone_id", UUID.class),
                rs.getObject("batch_id", UUID.class),
                rs.getObject("group_id", UUID.class),
                rs.getString("target_label"),
                rs.getString("description"),
                rs.getString("vendor_name"),
                rs.getBigDecimal("amount_idr"),
                rs.getString("currency"),
                rs.getString("receipt_ref"),
                rs.getString("note"),
                rs.getObject("corrects_id", UUID.class),
                rs.getBoolean("voided")), args.toArray());
    }

    @Transactional
    public FarmExpenseDto recordExpense(UUID farmId, ExpenseRequest req, UUID userId) {
        String targetType = blankToNull(req.targetType()) == null ? "farm" : req.targetType().trim();
        validateTarget(farmId, targetType, req.blockId(), req.zoneId(), req.batchId(), req.groupId());
        if (req.correctsId() != null) {
            requireExists("farm_expenses", farmId, req.correctsId(), "correctsId not found in farm");
        }
        boolean voided = Boolean.TRUE.equals(req.voided());
        String desc = blankToNull(req.description());
        BigDecimal amount = req.amountIdr();
        if (voided && req.correctsId() != null) {
            if (desc == null) desc = "Voided expense";
            if (amount == null) amount = BigDecimal.ZERO;
        }
        if (desc == null) throw new IllegalArgumentException("description is required");
        if (amount == null) throw new IllegalArgumentException("amountIdr is required");

        UUID id = req.id() != null ? req.id() : UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into farm_expenses (
                        id, farm_id, expense_date, category, target_type,
                        block_id, zone_id, batch_id, group_id,
                        description, vendor_name, amount_idr, currency,
                        receipt_ref, note, recorded_by, corrects_id, voided)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'IDR', ?, ?, ?, ?, ?)
                    """, id, farmId, Date.valueOf(req.expenseDate()), req.category(), targetType,
                    req.blockId(), req.zoneId(), req.batchId(), req.groupId(),
                    desc, blankToNull(req.vendorName()), scale2(amount),
                    blankToNull(req.receiptRef()), blankToNull(req.note()), userId, req.correctsId(), voided);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("expense id or correctsId already used");
        }
        if (voided) {
            return new FarmExpenseDto(id, farmId, req.expenseDate(), req.category(), targetType,
                    req.blockId(), req.zoneId(), req.batchId(), req.groupId(), targetType,
                    desc, blankToNull(req.vendorName()), scale2(amount), "IDR",
                    blankToNull(req.receiptRef()), blankToNull(req.note()), req.correctsId(), true);
        }
        return listExpenses(farmId, req.expenseDate(), req.expenseDate(), null).stream()
                .filter(e -> id.equals(e.id())).findFirst().orElseThrow();
    }

    public List<FarmIncomeDto> listIncome(UUID farmId, LocalDate from, LocalDate to, String sourceType) {
        StringBuilder sql = new StringBuilder("""
                select i.id, i.farm_id, i.income_date, i.source_type, i.target_type,
                       i.block_id, i.zone_id, i.batch_id, i.group_id, i.trace_lot_id,
                       coalesce(g.code, z.code, bk.code, b.id::text, 'Farm') as target_label,
                       i.buyer_name, i.product_label, i.quantity, i.uom_code,
                       i.unit_price_idr, i.amount_idr, i.currency, i.note, i.corrects_id, i.voided
                  from current_farm_income i
                  left join blocks bk on bk.id = i.block_id and bk.farm_id = i.farm_id
                  left join zones z on z.id = i.zone_id and z.farm_id = i.farm_id
                  left join batches b on b.id = i.batch_id and b.farm_id = i.farm_id
                  left join animal_groups g on g.id = i.group_id and g.farm_id = i.farm_id
                 where i.farm_id = ?
                """);
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        if (from != null) { sql.append(" and i.income_date >= ?"); args.add(Date.valueOf(from)); }
        if (to != null) { sql.append(" and i.income_date <= ?"); args.add(Date.valueOf(to)); }
        if (sourceType != null && !sourceType.isBlank()) { sql.append(" and i.source_type = ?"); args.add(sourceType.trim()); }
        sql.append(" order by i.income_date desc, i.created_at desc limit 500");

        return jdbc.query(sql.toString(), (rs, i) -> new FarmIncomeDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getObject("income_date", LocalDate.class),
                rs.getString("source_type"),
                rs.getString("target_type"),
                rs.getObject("block_id", UUID.class),
                rs.getObject("zone_id", UUID.class),
                rs.getObject("batch_id", UUID.class),
                rs.getObject("group_id", UUID.class),
                rs.getObject("trace_lot_id", UUID.class),
                rs.getString("target_label"),
                rs.getString("buyer_name"),
                rs.getString("product_label"),
                rs.getBigDecimal("quantity"),
                rs.getString("uom_code"),
                rs.getBigDecimal("unit_price_idr"),
                rs.getBigDecimal("amount_idr"),
                rs.getString("currency"),
                rs.getString("note"),
                rs.getObject("corrects_id", UUID.class),
                rs.getBoolean("voided")), args.toArray());
    }

    @Transactional
    public FarmIncomeDto recordIncome(UUID farmId, IncomeRequest req, UUID userId) {
        String targetType = blankToNull(req.targetType()) == null ? "farm" : req.targetType().trim();
        validateTarget(farmId, targetType, req.blockId(), req.zoneId(), req.batchId(), req.groupId());
        if (req.traceLotId() != null) {
            requireExists("trace_lots", farmId, req.traceLotId(), "traceLotId not found in farm");
        }
        if (req.uomCode() != null && !req.uomCode().isBlank()) {
            Integer n = jdbc.queryForObject("select count(*) from uom_definitions where code = ?",
                    Integer.class, req.uomCode().trim());
            if (n == null || n == 0) throw new IllegalArgumentException("unknown uomCode");
        }
        if (req.correctsId() != null) {
            requireExists("farm_income", farmId, req.correctsId(), "correctsId not found in farm");
        }
        boolean voided = Boolean.TRUE.equals(req.voided());
        String productLabel = blankToNull(req.productLabel());
        BigDecimal amount = req.amountIdr();
        if (amount == null && req.quantity() != null && req.unitPriceIdr() != null) {
            amount = req.quantity().multiply(req.unitPriceIdr()).setScale(2, RoundingMode.HALF_UP);
        }
        if (voided && req.correctsId() != null) {
            if (productLabel == null) productLabel = "Voided income";
            if (amount == null) amount = BigDecimal.ZERO;
        }
        if (productLabel == null) throw new IllegalArgumentException("productLabel is required");
        if (amount == null) throw new IllegalArgumentException("amountIdr or quantity+unitPriceIdr is required");

        UUID id = req.id() != null ? req.id() : UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into farm_income (
                        id, farm_id, income_date, source_type, target_type,
                        block_id, zone_id, batch_id, group_id, trace_lot_id,
                        buyer_name, product_label, quantity, uom_code, unit_price_idr,
                        amount_idr, currency, note, recorded_by, corrects_id, voided)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'IDR', ?, ?, ?, ?)
                    """, id, farmId, Date.valueOf(req.incomeDate()), req.sourceType(), targetType,
                    req.blockId(), req.zoneId(), req.batchId(), req.groupId(), req.traceLotId(),
                    blankToNull(req.buyerName()), productLabel, req.quantity(), blankToNull(req.uomCode()),
                    req.unitPriceIdr(), scale2(amount), blankToNull(req.note()), userId, req.correctsId(), voided);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("income id or correctsId already used");
        }
        if (voided) {
            return new FarmIncomeDto(id, farmId, req.incomeDate(), req.sourceType(), targetType,
                    req.blockId(), req.zoneId(), req.batchId(), req.groupId(), req.traceLotId(),
                    targetType, blankToNull(req.buyerName()), productLabel, req.quantity(), blankToNull(req.uomCode()),
                    req.unitPriceIdr(), scale2(amount), "IDR", blankToNull(req.note()), req.correctsId(), true);
        }
        return listIncome(farmId, req.incomeDate(), req.incomeDate(), null).stream()
                .filter(i -> id.equals(i.id())).findFirst().orElseThrow();
    }

    public List<FarmBudgetDto> listBudgets(UUID farmId, String status) {
        StringBuilder sql = new StringBuilder("""
                select b.id, b.farm_id, b.budget_code, b.name, b.period_start, b.period_end,
                       b.category, b.target_type, b.block_id, b.zone_id, b.batch_id, b.group_id,
                       coalesce(g.code, z.code, bk.code, bt.id::text, 'Farm') as target_label,
                       b.planned_amount_idr, b.currency, b.status, b.notes
                  from farm_budgets b
                  left join blocks bk on bk.id = b.block_id and bk.farm_id = b.farm_id
                  left join zones z on z.id = b.zone_id and z.farm_id = b.farm_id
                  left join batches bt on bt.id = b.batch_id and bt.farm_id = b.farm_id
                  left join animal_groups g on g.id = b.group_id and g.farm_id = b.farm_id
                 where b.farm_id = ?
                """);
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        if (status != null && !status.isBlank()) { sql.append(" and b.status = ?"); args.add(status.trim()); }
        sql.append(" order by b.period_start desc, b.budget_code");

        return jdbc.query(sql.toString(), (rs, i) -> new FarmBudgetDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getString("budget_code"),
                rs.getString("name"),
                rs.getObject("period_start", LocalDate.class),
                rs.getObject("period_end", LocalDate.class),
                rs.getString("category"),
                rs.getString("target_type"),
                rs.getObject("block_id", UUID.class),
                rs.getObject("zone_id", UUID.class),
                rs.getObject("batch_id", UUID.class),
                rs.getObject("group_id", UUID.class),
                rs.getString("target_label"),
                rs.getBigDecimal("planned_amount_idr"),
                rs.getString("currency"),
                rs.getString("status"),
                rs.getString("notes")), args.toArray());
    }

    @Transactional
    public FarmBudgetDto createBudget(UUID farmId, BudgetCreateRequest req, UUID userId) {
        if (req.periodEnd().isBefore(req.periodStart())) {
            throw new IllegalArgumentException("periodEnd must not be before periodStart");
        }
        String targetType = blankToNull(req.targetType()) == null ? "farm" : req.targetType().trim();
        validateTarget(farmId, targetType, req.blockId(), req.zoneId(), req.batchId(), req.groupId());
        String status = blankToNull(req.status()) == null ? "active" : req.status().trim();
        UUID id;
        try {
            id = jdbc.queryForObject("""
                    insert into farm_budgets (
                        farm_id, budget_code, name, period_start, period_end, category,
                        target_type, block_id, zone_id, batch_id, group_id,
                        planned_amount_idr, currency, status, notes, created_by)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'IDR', ?, ?, ?)
                    returning id
                    """, UUID.class,
                    farmId, req.budgetCode().trim(), req.name().trim(),
                    Date.valueOf(req.periodStart()), Date.valueOf(req.periodEnd()), req.category(),
                    targetType, req.blockId(), req.zoneId(), req.batchId(), req.groupId(),
                    scale2(req.plannedAmountIdr()), status, blankToNull(req.notes()), userId);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("budget code already exists");
        }
        return listBudgets(farmId, null).stream().filter(b -> id.equals(b.id())).findFirst().orElseThrow();
    }

    @Transactional
    public FarmBudgetDto updateBudget(UUID farmId, UUID budgetId, BudgetUpdateRequest req) {
        requireExists("farm_budgets", farmId, budgetId, "budget not found in farm");
        List<String> sets = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        if (req.name() != null && !req.name().isBlank()) { sets.add("name = ?"); args.add(req.name().trim()); }
        if (req.plannedAmountIdr() != null) { sets.add("planned_amount_idr = ?"); args.add(scale2(req.plannedAmountIdr())); }
        if (req.status() != null) { sets.add("status = ?"); args.add(req.status().trim()); }
        if (req.notes() != null) { sets.add("notes = ?"); args.add(blankToNull(req.notes())); }
        if (!sets.isEmpty()) {
            sets.add("updated_at = now()");
            args.add(farmId);
            args.add(budgetId);
            jdbc.update("update farm_budgets set " + String.join(", ", sets) + " where farm_id = ? and id = ?",
                    args.toArray());
        }
        return listBudgets(farmId, null).stream().filter(b -> budgetId.equals(b.id())).findFirst().orElseThrow();
    }

    public List<BudgetVarianceDto> budgetVariance(UUID farmId, LocalDate from, LocalDate to) {
        validateRange(from, to);
        List<FarmBudgetDto> budgets = listBudgets(farmId, "active").stream()
                .filter(b -> !b.periodEnd().isBefore(from) && !b.periodStart().isAfter(to))
                .toList();
        List<BudgetVarianceDto> out = new ArrayList<>();
        for (FarmBudgetDto b : budgets) {
            LocalDate pFrom = b.periodStart().isAfter(from) ? b.periodStart() : from;
            LocalDate pTo = b.periodEnd().isBefore(to) ? b.periodEnd() : to;
            BigDecimal known = BigDecimal.ZERO;
            Set<String> missing = new LinkedHashSet<>();

            // 1. Direct manual expenses matching category + target
            StringBuilder expSql = new StringBuilder(
                    "select coalesce(sum(amount_idr), 0) from current_farm_expenses"
                            + " where farm_id = ? and expense_date between ? and ?");
            List<Object> expArgs = new ArrayList<>(List.of(farmId, Date.valueOf(pFrom), Date.valueOf(pTo)));
            if (!"all".equals(b.category())) { expSql.append(" and category = ?"); expArgs.add(b.category()); }
            appendTargetFilter(expSql, expArgs, b.targetType(), b.blockId(), b.zoneId(), b.batchId(), b.groupId());
            known = known.add(nz(jdbc.queryForObject(expSql.toString(), BigDecimal.class, expArgs.toArray())));

            // 2. Stock issues (inv_ledger.movement_type = 'issue')
            Timestamp tsFrom = Timestamp.from(pFrom.atStartOfDay().toInstant(ZoneOffset.UTC));
            Timestamp tsTo = Timestamp.from(pTo.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC));
            if (matchesInvCategory(b.category()) && !"block".equals(b.targetType()) && !"batch".equals(b.targetType())) {
                StringBuilder invSql = new StringBuilder("""
                        select coalesce(sum(l.total_cost_idr), 0) as known_cost,
                               count(*) filter (where l.total_cost_idr is null) as unpriced
                          from inv_ledger l
                          join inv_items i on i.id = l.item_id
                         where l.farm_id = ? and l.movement_type = 'issue'
                           and l.created_at >= ? and l.created_at < ?
                        """);
                List<Object> invArgs = new ArrayList<>(List.of(farmId, tsFrom, tsTo));
                if (!"all".equals(b.category())) {
                    invSql.append(" and i.category = ?");
                    invArgs.add(budgetToInvCategory(b.category()));
                }
                if ("zone".equals(b.targetType()) && b.zoneId() != null) {
                    invSql.append(" and l.reference_type = 'zone' and l.reference_id = ?");
                    invArgs.add(b.zoneId());
                } else if ("herd".equals(b.targetType()) && b.groupId() != null) {
                    invSql.append(" and l.reference_type = 'herd' and l.reference_id = ?");
                    invArgs.add(b.groupId());
                }
                Map<String, Object> invRow = jdbc.queryForMap(invSql.toString(), invArgs.toArray());
                known = known.add(nz((BigDecimal) invRow.get("known_cost")));
                if (((Number) invRow.get("unpriced")).intValue() > 0) missing.add("unpriced_stock_issues");
            }

            // 3. Labour from CrewService (farm-level budgets only)
            if ("farm".equals(b.targetType()) && ("labour".equals(b.category()) || "all".equals(b.category()))) {
                EarningsSummaryDto earnings = crews.earnings(farmId, pFrom, pTo);
                known = known.add(nz(earnings.knownTotalPayIdr()));
                if (earnings.incompleteCount() > 0) missing.add("missing_worker_rates");
            }

            // 4. Equipment direct logs (inv_ledger_id is null avoids double-counting stock issues)
            if ("farm".equals(b.targetType()) && ("fuel_energy".equals(b.category()) || "repairs".equals(b.category()) || "all".equals(b.category()))) {
                String logFilter = "fuel_energy".equals(b.category()) ? "('fuel')"
                        : "repairs".equals(b.category()) ? "('maintenance', 'repair')"
                        : "('fuel', 'maintenance', 'repair')";
                Map<String, Object> eqRow = jdbc.queryForMap(
                        "select coalesce(sum(cost_idr), 0) as known_cost,"
                                + " count(*) filter (where cost_idr is null) as unpriced"
                                + " from equipment_logs"
                                + " where farm_id = ? and inv_ledger_id is null"
                                + " and log_type in " + logFilter
                                + " and observed_at >= ? and observed_at < ?",
                        farmId, tsFrom, tsTo);
                known = known.add(nz((BigDecimal) eqRow.get("known_cost")));
                if (((Number) eqRow.get("unpriced")).intValue() > 0) missing.add("unpriced_equipment_logs");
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

    public FinanceMarginSummaryDto marginSummary(UUID farmId, UUID organizationId, LocalDate from, LocalDate to) {
        validateRange(from, to);
        AllocationPolicyDto policy = allocationPolicy(organizationId);
        Timestamp tsFrom = Timestamp.from(from.atStartOfDay().toInstant(ZoneOffset.UTC));
        Timestamp tsTo = Timestamp.from(to.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC));

        // Load crop batches overlapping [from, to]
        Map<UUID, UnitAccum> batches = new LinkedHashMap<>();
        Map<UUID, UUID> zoneToActiveBatch = new HashMap<>();
        jdbc.query("""
                select b.id, z.code as zone_code, z.area_m2, b.zone_id, b.status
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
            if ("active".equals(rs.getString("status"))) zoneToActiveBatch.putIfAbsent(zoneId, batchId);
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

        // Load livestock herds
        Map<UUID, UnitAccum> herds = new LinkedHashMap<>();
        jdbc.query("select id, code, name, initial_head from animal_groups where farm_id = ? order by code",
                (rs, i) -> {
                    UUID groupId = rs.getObject("id", UUID.class);
                    BigDecimal headDays = computeHeadDays(groupId, rs.getInt("initial_head"), from, to);
                    herds.put(groupId, new UnitAccum("herd", groupId, rs.getString("code") + " · " + rs.getString("name"), headDays));
                    return null;
                }, farmId);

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

        // 1. Direct manual expenses
        BigDecimal expenseTotal = BigDecimal.ZERO;
        List<Map<String, Object>> expenses = jdbc.queryForList("""
                select target_type, zone_id, batch_id, group_id, amount_idr
                  from current_farm_expenses
                 where farm_id = ? and expense_date between ? and ?
                """, farmId, Date.valueOf(from), Date.valueOf(to));
        for (Map<String, Object> row : expenses) {
            BigDecimal amt = nz((BigDecimal) row.get("amount_idr"));
            expenseTotal = expenseTotal.add(amt);
            UUID batchId = (UUID) row.get("batch_id");
            UUID zoneId = (UUID) row.get("zone_id");
            UUID groupId = (UUID) row.get("group_id");
            if (batchId != null && batches.containsKey(batchId)) {
                batches.get(batchId).directCost = batches.get(batchId).directCost.add(amt);
            } else if (zoneId != null && zoneToActiveBatch.containsKey(zoneId)) {
                batches.get(zoneToActiveBatch.get(zoneId)).directCost = batches.get(zoneToActiveBatch.get(zoneId)).directCost.add(amt);
            } else if (groupId != null && herds.containsKey(groupId)) {
                herds.get(groupId).directCost = herds.get(groupId).directCost.add(amt);
            } else {
                overheadPool = overheadPool.add(amt);
            }
        }

        // 2. Inventory stock issues (movement_type = 'issue')
        BigDecimal stockTotal = BigDecimal.ZERO;
        List<Map<String, Object>> issues = jdbc.queryForList("""
                select reference_type, reference_id, total_cost_idr
                  from inv_ledger
                 where farm_id = ? and movement_type = 'issue' and created_at >= ? and created_at < ?
                """, farmId, tsFrom, tsTo);
        for (Map<String, Object> row : issues) {
            String refType = (String) row.get("reference_type");
            UUID refId = (UUID) row.get("reference_id");
            BigDecimal cost = (BigDecimal) row.get("total_cost_idr");
            UnitAccum target = null;
            if ("zone".equals(refType) && refId != null && zoneToActiveBatch.containsKey(refId)) {
                target = batches.get(zoneToActiveBatch.get(refId));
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

        // 3. Labour cost from CrewService
        EarningsSummaryDto earnings = crews.earnings(farmId, from, to);
        BigDecimal labourTotal = nz(earnings.knownTotalPayIdr());
        overheadPool = overheadPool.add(labourTotal);
        if (earnings.incompleteCount() > 0) farmMissing.add("missing_worker_rates");

        // 4. Equipment direct logs (inv_ledger_id is null prevents double counting)
        Map<String, Object> eqRow = jdbc.queryForMap("""
                select coalesce(sum(cost_idr), 0) as known_cost,
                       count(*) filter (where cost_idr is null) as unpriced
                  from equipment_logs
                 where farm_id = ? and inv_ledger_id is null
                   and log_type in ('fuel', 'maintenance', 'repair')
                   and observed_at >= ? and observed_at < ?
                """, farmId, tsFrom, tsTo);
        BigDecimal equipmentTotal = nz((BigDecimal) eqRow.get("known_cost"));
        overheadPool = overheadPool.add(equipmentTotal);
        if (((Number) eqRow.get("unpriced")).intValue() > 0) farmMissing.add("unpriced_equipment_logs");

        // 5. Internal transfers (assign to destination unit without inflating farm total; exclude stock-moving transfers costed via inv_ledger)
        List<Map<String, Object>> transfers = jdbc.queryForList("""
                select dest_domain, dest_entity_id, total_cost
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
                else if (zoneToActiveBatch.containsKey(destId)) target = batches.get(zoneToActiveBatch.get(destId));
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
                select i.batch_id, i.zone_id, i.group_id, i.amount_idr,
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
            } else if (zoneId != null && zoneToActiveBatch.containsKey(zoneId)) {
                batches.get(zoneToActiveBatch.get(zoneId)).income = batches.get(zoneToActiveBatch.get(zoneId)).income.add(amt);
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

        return new FinanceMarginSummaryDto(
                from, to, policy.currency(), policy,
                totalIncome, scale2(expenseTotal), scale2(stockTotal), scale2(labourTotal), scale2(equipmentTotal),
                knownTotalCost, totalCost, margin, marginPct, farmIncomplete, List.copyOf(farmMissing),
                batchDtos, herdDtos, aquaCohortDtos);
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

    private BigDecimal computeHeadDays(UUID groupId, int initialHead, LocalDate from, LocalDate to) {
        List<Map<String, Object>> events = jdbc.queryForList("""
                select livestock_day(farm_id, observed_at) as d, coalesce(livestock_head_delta(livestock_events), 0) as delta
                  from livestock_events
                 where group_id = ? and livestock_day(farm_id, observed_at) <= ?
                 order by observed_at
                """, groupId, Date.valueOf(to));
        int head = initialHead;
        Map<LocalDate, Integer> deltas = new HashMap<>();
        for (Map<String, Object> ev : events) {
            LocalDate d = ((Date) ev.get("d")).toLocalDate();
            int delta = ((Number) ev.get("delta")).intValue();
            if (d.isBefore(from)) head += delta;
            else deltas.merge(d, delta, Integer::sum);
        }
        long headDays = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            head += deltas.getOrDefault(d, 0);
            if (head > 0) headDays += head;
        }
        return BigDecimal.valueOf(headDays);
    }

    private void validateTarget(UUID farmId, String targetType, UUID blockId, UUID zoneId, UUID batchId, UUID groupId) {
        switch (targetType) {
            case "farm" -> {
                if (blockId != null || zoneId != null || batchId != null || groupId != null)
                    throw new IllegalArgumentException("farm target must not specify child ids");
            }
            case "block" -> {
                if (blockId == null || zoneId != null || batchId != null || groupId != null)
                    throw new IllegalArgumentException("block target requires only blockId");
                requireExists("blocks", farmId, blockId, "block not found in farm");
            }
            case "zone" -> {
                if (zoneId == null || batchId != null || groupId != null)
                    throw new IllegalArgumentException("zone target requires zoneId");
                requireExists("zones", farmId, zoneId, "zone not found in farm");
                if (blockId != null) requireExists("blocks", farmId, blockId, "block not found in farm");
            }
            case "batch" -> {
                if (batchId == null || groupId != null)
                    throw new IllegalArgumentException("batch target requires batchId");
                requireExists("batches", farmId, batchId, "batch not found in farm");
            }
            case "herd" -> {
                if (groupId == null || blockId != null || zoneId != null || batchId != null)
                    throw new IllegalArgumentException("herd target requires only groupId");
                requireExists("animal_groups", farmId, groupId, "herd not found in farm");
            }
            default -> throw new IllegalArgumentException("unsupported targetType: " + targetType);
        }
    }

    private static void appendTargetFilter(StringBuilder sql, List<Object> args, String targetType,
                                           UUID blockId, UUID zoneId, UUID batchId, UUID groupId) {
        if ("block".equals(targetType) && blockId != null) { sql.append(" and block_id = ?"); args.add(blockId); }
        else if ("zone".equals(targetType) && zoneId != null) { sql.append(" and zone_id = ?"); args.add(zoneId); }
        else if ("batch".equals(targetType) && batchId != null) { sql.append(" and batch_id = ?"); args.add(batchId); }
        else if ("herd".equals(targetType) && groupId != null) { sql.append(" and group_id = ?"); args.add(groupId); }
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

    private void requireExists(String table, UUID farmId, UUID id, String message) {
        Integer n = jdbc.queryForObject("select count(*) from " + table + " where farm_id = ? and id = ?",
                Integer.class, farmId, id);
        if (n == null || n == 0) throw new IllegalArgumentException(message);
    }

    private static void validateRange(LocalDate from, LocalDate to) {
        if (to.isBefore(from)) throw new IllegalArgumentException("to date must not be before from date");
        if (ChronoUnit.DAYS.between(from, to) > 366) throw new IllegalArgumentException("date range must be at most 366 days");
    }

    private static BigDecimal nz(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }
    private static BigDecimal scale2(BigDecimal v) { return nz(v).setScale(2, RoundingMode.HALF_UP); }
    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }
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
