package com.bumi.agropastura.finance;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** DTOs for cost tracking, budgets, allocation policy, and margin rollups. */
public final class FinanceDtos {
    private FinanceDtos() {}

    public static final String CROP_BASIS_RE = "area_ha|output_kg";
    public static final String LIVESTOCK_BASIS_RE = "head_days|output_kg";
    public static final String OVERHEAD_SPLIT_RE = "direct_cost|equal";
    public static final String TARGET_TYPE_RE = "farm|block|zone|batch|herd";
    public static final String EXPENSE_CATEGORY_RE =
            "seed|fertilizer|chemical|feed|vet_health|labour|fuel_energy|repairs|land_rent|utilities|transport|overhead|other";
    public static final String BUDGET_CATEGORY_RE = EXPENSE_CATEGORY_RE + "|all";
    public static final String INCOME_SOURCE_RE =
            "crop_sale|palm_ffb|livestock_sale|milk_egg_wool|byproduct|other";
    public static final String BUDGET_STATUS_RE = "draft|active|archived";

    public record AllocationPolicyDto(
            UUID organizationId,
            String cropBasis,
            String livestockBasis,
            String overheadSplit,
            String currency
    ) {}

    public record AllocationPolicyRequest(
            @NotBlank @Pattern(regexp = CROP_BASIS_RE) String cropBasis,
            @NotBlank @Pattern(regexp = LIVESTOCK_BASIS_RE) String livestockBasis,
            @NotBlank @Pattern(regexp = OVERHEAD_SPLIT_RE) String overheadSplit
    ) {}

    public record FarmExpenseDto(
            UUID id,
            UUID farmId,
            LocalDate expenseDate,
            String category,
            String targetType,
            UUID blockId,
            UUID zoneId,
            UUID batchId,
            UUID groupId,
            String targetLabel,
            String description,
            String vendorName,
            BigDecimal amountIdr,
            String currency,
            String receiptRef,
            String note,
            UUID correctsId,
            boolean voided,
            UUID contractorJobId,
            String contractorJobCode
    ) {}

    public record ExpenseRequest(
            UUID id,
            @NotNull LocalDate expenseDate,
            @NotBlank @Pattern(regexp = EXPENSE_CATEGORY_RE) String category,
            @Pattern(regexp = TARGET_TYPE_RE) String targetType,
            UUID blockId,
            UUID zoneId,
            UUID batchId,
            UUID groupId,
            @Size(max = 240) String description,
            @Size(max = 120) String vendorName,
            @DecimalMin("0") BigDecimal amountIdr,
            @Size(max = 80) String receiptRef,
            @Size(max = 1000) String note,
            UUID correctsId,
            Boolean voided,
            UUID contractorJobId
    ) {}

    public record FarmIncomeDto(
            UUID id,
            UUID farmId,
            LocalDate incomeDate,
            String sourceType,
            String targetType,
            UUID blockId,
            UUID zoneId,
            UUID batchId,
            UUID groupId,
            UUID traceLotId,
            String targetLabel,
            String buyerName,
            String productLabel,
            BigDecimal quantity,
            String uomCode,
            BigDecimal unitPriceIdr,
            BigDecimal amountIdr,
            String currency,
            String note,
            UUID correctsId,
            boolean voided
    ) {}

    public record IncomeRequest(
            UUID id,
            @NotNull LocalDate incomeDate,
            @NotBlank @Pattern(regexp = INCOME_SOURCE_RE) String sourceType,
            @Pattern(regexp = TARGET_TYPE_RE) String targetType,
            UUID blockId,
            UUID zoneId,
            UUID batchId,
            UUID groupId,
            UUID traceLotId,
            @Size(max = 120) String buyerName,
            @Size(max = 160) String productLabel,
            @DecimalMin("0.001") BigDecimal quantity,
            @Size(max = 20) String uomCode,
            @DecimalMin("0") BigDecimal unitPriceIdr,
            @DecimalMin("0") BigDecimal amountIdr,
            @Size(max = 1000) String note,
            UUID correctsId,
            Boolean voided
    ) {}

    public record FarmBudgetDto(
            UUID id,
            UUID farmId,
            String budgetCode,
            String name,
            LocalDate periodStart,
            LocalDate periodEnd,
            String category,
            String targetType,
            UUID blockId,
            UUID zoneId,
            UUID batchId,
            UUID groupId,
            String targetLabel,
            BigDecimal plannedAmountIdr,
            String currency,
            String status,
            String notes
    ) {}

    public record BudgetCreateRequest(
            @NotBlank @Size(max = 40) String budgetCode,
            @NotBlank @Size(max = 120) String name,
            @NotNull LocalDate periodStart,
            @NotNull LocalDate periodEnd,
            @NotBlank @Pattern(regexp = BUDGET_CATEGORY_RE) String category,
            @Pattern(regexp = TARGET_TYPE_RE) String targetType,
            UUID blockId,
            UUID zoneId,
            UUID batchId,
            UUID groupId,
            @NotNull @DecimalMin("0") BigDecimal plannedAmountIdr,
            @Pattern(regexp = BUDGET_STATUS_RE) String status,
            @Size(max = 1000) String notes
    ) {}

    public record BudgetUpdateRequest(
            @Size(max = 120) String name,
            @DecimalMin("0") BigDecimal plannedAmountIdr,
            @Pattern(regexp = BUDGET_STATUS_RE) String status,
            @Size(max = 1000) String notes
    ) {}

    public record BudgetVarianceDto(
            UUID budgetId,
            String budgetCode,
            String name,
            LocalDate periodStart,
            LocalDate periodEnd,
            String category,
            String targetType,
            String targetLabel,
            BigDecimal plannedAmountIdr,
            BigDecimal knownActualAmountIdr,
            BigDecimal actualAmountIdr,
            BigDecimal varianceIdr,
            BigDecimal utilizationPct,
            boolean overBudget,
            boolean incomplete,
            List<String> missingReasons
    ) {}

    public record UnitMarginDto(
            String unitType,
            UUID unitId,
            String label,
            BigDecimal basisValue,
            String basisUnit,
            BigDecimal outputKg,
            BigDecimal incomeIdr,
            BigDecimal directCostIdr,
            BigDecimal transferCostIdr,
            BigDecimal allocatedOverheadIdr,
            BigDecimal knownTotalCostIdr,
            BigDecimal totalCostIdr,
            BigDecimal marginIdr,
            BigDecimal marginPct,
            BigDecimal costPerUnitIdr,
            boolean incomplete,
            List<String> missingReasons
    ) {}

    public record FinanceMarginSummaryDto(
            LocalDate from,
            LocalDate to,
            String currency,
            AllocationPolicyDto policy,
            BigDecimal totalIncomeIdr,
            BigDecimal expenseCostIdr,
            BigDecimal stockIssueCostIdr,
            BigDecimal labourCostIdr,
            BigDecimal equipmentCostIdr,
            BigDecimal knownTotalCostIdr,
            BigDecimal totalCostIdr,
            BigDecimal marginIdr,
            BigDecimal marginPct,
            boolean incomplete,
            List<String> missingReasons,
            List<UnitMarginDto> batches,
            List<UnitMarginDto> herds,
            List<UnitMarginDto> aquaCohorts
    ) {}
}
