package com.bumi.agropastura.finance;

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
import java.time.LocalDate;
import java.util.*;

/** Allocation policy, expenses, income, and budgets. */
@Service
@RequiredArgsConstructor
class FinanceLedgerService {

    private final JdbcTemplate jdbc;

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
                       e.receipt_ref, e.note, e.corrects_id, e.voided,
                       e.contractor_job_id, cj.job_code as contractor_job_code
                  from current_farm_expenses e
                  left join blocks bk on bk.id = e.block_id and bk.farm_id = e.farm_id
                  left join zones z on z.id = e.zone_id and z.farm_id = e.farm_id
                  left join batches b on b.id = e.batch_id and b.farm_id = e.farm_id
                  left join animal_groups g on g.id = e.group_id and g.farm_id = e.farm_id
                  left join contractor_jobs cj on cj.id = e.contractor_job_id and cj.farm_id = e.farm_id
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
                rs.getBoolean("voided"),
                rs.getObject("contractor_job_id", UUID.class),
                rs.getString("contractor_job_code")), args.toArray());
    }

    @Transactional
    public FarmExpenseDto recordExpense(UUID farmId, ExpenseRequest req, UUID userId) {
        String targetType = blankToNull(req.targetType()) == null ? "farm" : req.targetType().trim();
        validateTarget(farmId, targetType, req.blockId(), req.zoneId(), req.batchId(), req.groupId());
        if (req.correctsId() != null) {
            requireExists("farm_expenses", farmId, req.correctsId(), "correctsId not found in farm");
        }
        boolean voided = Boolean.TRUE.equals(req.voided());
        String contractorJobCode = null;
        if (req.contractorJobId() != null && !voided) {
            List<Map<String, Object>> jobs = jdbc.queryForList(
                    "select job_code, status from contractor_jobs where id = ? and farm_id = ?",
                    req.contractorJobId(), farmId);
            if (jobs.isEmpty()) {
                throw new IllegalArgumentException("contractorJobId not found in farm");
            }
            String jobStatus = String.valueOf(jobs.get(0).get("status"));
            contractorJobCode = String.valueOf(jobs.get(0).get("job_code"));
            Integer approved = jdbc.queryForObject(
                    "select count(*) from contractor_job_signoffs where farm_id = ? and job_id = ? and decision = 'approved'",
                    Integer.class, farmId, req.contractorJobId());
            if (!"signed_off".equals(jobStatus) || approved == null || approved == 0) {
                throw new ConflictException("contractor job must be signed off before recording an expense");
            }
            Integer existingActive = req.correctsId() == null
                    ? jdbc.queryForObject(
                            "select count(*) from current_farm_expenses where farm_id = ? and contractor_job_id = ?",
                            Integer.class, farmId, req.contractorJobId())
                    : jdbc.queryForObject(
                            "select count(*) from current_farm_expenses where farm_id = ? and contractor_job_id = ? and id <> ?",
                            Integer.class, farmId, req.contractorJobId(), req.correctsId());
            if (existingActive != null && existingActive > 0) {
                throw new ConflictException("an active expense is already recorded for this contractor job");
            }
        }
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
                        receipt_ref, note, recorded_by, corrects_id, voided, contractor_job_id)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'IDR', ?, ?, ?, ?, ?, ?)
                    """, id, farmId, Date.valueOf(req.expenseDate()), req.category(), targetType,
                    req.blockId(), req.zoneId(), req.batchId(), req.groupId(),
                    desc, blankToNull(req.vendorName()), scale2(amount),
                    blankToNull(req.receiptRef()), blankToNull(req.note()), userId, req.correctsId(), voided,
                    req.contractorJobId());
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("expense id or correctsId already used");
        }
        if (voided) {
            return new FarmExpenseDto(id, farmId, req.expenseDate(), req.category(), targetType,
                    req.blockId(), req.zoneId(), req.batchId(), req.groupId(), targetType,
                    desc, blankToNull(req.vendorName()), scale2(amount), "IDR",
                    blankToNull(req.receiptRef()), blankToNull(req.note()), req.correctsId(), true,
                    req.contractorJobId(), contractorJobCode);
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

    private void requireExists(String table, UUID farmId, UUID id, String message) {
        Integer n = jdbc.queryForObject("select count(*) from " + table + " where farm_id = ? and id = ?",
                Integer.class, farmId, id);
        if (n == null || n == 0) throw new IllegalArgumentException(message);
    }

    private static BigDecimal nz(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }
    private static BigDecimal scale2(BigDecimal v) { return nz(v).setScale(2, RoundingMode.HALF_UP); }
    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
