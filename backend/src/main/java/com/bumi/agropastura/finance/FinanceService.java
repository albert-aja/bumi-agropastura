package com.bumi.agropastura.finance;

import com.bumi.agropastura.finance.FinanceDtos.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.*;

/**
 * Money/cost management, budgets vs actual, overhead allocation, and margin rollups.
 * Recording and CSV export only — never handles banking or payment disbursement.
 * Missing costs stay null / incomplete = true, never coerced to 0.
 */
@Service
@RequiredArgsConstructor
public class FinanceService {

    private final FinanceLedgerService ledger;
    private final FinanceMarginCalculator margins;

    public AllocationPolicyDto allocationPolicy(UUID organizationId) {
        return ledger.allocationPolicy(organizationId);
    }

    public AllocationPolicyDto saveAllocationPolicy(UUID organizationId, AllocationPolicyRequest req, UUID userId) {
        return ledger.saveAllocationPolicy(organizationId, req, userId);
    }

    public List<FarmExpenseDto> listExpenses(UUID farmId, LocalDate from, LocalDate to, String category) {
        return ledger.listExpenses(farmId, from, to, category);
    }

    public FarmExpenseDto recordExpense(UUID farmId, ExpenseRequest req, UUID userId) {
        return ledger.recordExpense(farmId, req, userId);
    }

    public List<FarmIncomeDto> listIncome(UUID farmId, LocalDate from, LocalDate to, String sourceType) {
        return ledger.listIncome(farmId, from, to, sourceType);
    }

    public FarmIncomeDto recordIncome(UUID farmId, IncomeRequest req, UUID userId) {
        return ledger.recordIncome(farmId, req, userId);
    }

    public List<FarmBudgetDto> listBudgets(UUID farmId, String status) {
        return ledger.listBudgets(farmId, status);
    }

    public FarmBudgetDto createBudget(UUID farmId, BudgetCreateRequest req, UUID userId) {
        return ledger.createBudget(farmId, req, userId);
    }

    public FarmBudgetDto updateBudget(UUID farmId, UUID budgetId, BudgetUpdateRequest req) {
        return ledger.updateBudget(farmId, budgetId, req);
    }

    /** Bundled margin summary, budget variance, and crew rate gap count computed from one shared DB snapshot. */
    public record FarmFinanceBundle(
            FinanceMarginSummaryDto marginSummary,
            List<BudgetVarianceDto> budgetVariance,
            int labourIncompleteCount
    ) {}

    public List<BudgetVarianceDto> budgetVariance(UUID farmId, LocalDate from, LocalDate to) {
        return margins.budgetVariance(farmId, from, to);
    }

    public FinanceMarginSummaryDto marginSummary(UUID farmId, UUID organizationId, LocalDate from, LocalDate to) {
        return margins.marginSummary(farmId, organizationId, from, to);
    }

    /**
     * Computes margin summary and budget variance for one farm in a single pass with zero duplicate SQL queries.
     * Callers aggregating multiple farms in one organization pass the shared {@code policy} loaded once.
     */
    public FarmFinanceBundle farmFinanceBundle(UUID farmId, UUID organizationId, LocalDate from, LocalDate to,
                                               AllocationPolicyDto policy) {
        return margins.farmFinanceBundle(farmId, organizationId, from, to, policy);
    }
}
