package com.bumi.agropastura.finance;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.finance.FinanceDtos.*;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Manager/owner-only finance API: expenses, income, budgets, allocation policy, and margin rollups. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/finance")
@RequiredArgsConstructor
public class FinanceController {

    private static final String[] ANY_SCOPES = {"crop", "livestock", "inventory", "equipment", "field_ops", "commerce"};

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final FinanceService finance;
    private final CostingBatchService costing;
    private final SharedSpaceCostService sharedSpaces;
    private final IdempotencyService idempotency;

    private record Caller(UUID user, UUID organizationId) {}

    private Caller requireFinance(Authentication auth, UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireAnyScope(user, farmId, Role.MANAGER, ANY_SCOPES);
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), "ag_business");
        return new Caller(user, farm.getOrganizationId());
    }

    @GetMapping("/allocation-policy")
    public AllocationPolicyDto allocationPolicy(Authentication auth, @PathVariable UUID farmId) {
        Caller c = requireFinance(auth, farmId);
        return finance.allocationPolicy(c.organizationId());
    }

    @PutMapping("/allocation-policy")
    public AllocationPolicyDto updateAllocationPolicy(
            Authentication auth, @PathVariable UUID farmId,
            @Valid @RequestBody AllocationPolicyRequest req) {
        Caller c = requireFinance(auth, farmId);
        return finance.saveAllocationPolicy(c.organizationId(), req, c.user());
    }

    @GetMapping("/expenses")
    public List<FarmExpenseDto> expenses(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String category) {
        requireFinance(auth, farmId);
        return finance.listExpenses(farmId, from, to, category);
    }

    @PostMapping("/expenses")
    @ResponseStatus(HttpStatus.CREATED)
    public FarmExpenseDto recordExpense(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody ExpenseRequest req) {
        Caller c = requireFinance(auth, farmId);
        return idempotency.executeAtomic(farmId, c.user(), "POST /finance/expenses", key, req, 201,
                () -> finance.recordExpense(farmId, req, c.user()), FarmExpenseDto.class);
    }

    @GetMapping("/income")
    public List<FarmIncomeDto> income(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String sourceType) {
        requireFinance(auth, farmId);
        return finance.listIncome(farmId, from, to, sourceType);
    }

    @PostMapping("/income")
    @ResponseStatus(HttpStatus.CREATED)
    public FarmIncomeDto recordIncome(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody IncomeRequest req) {
        Caller c = requireFinance(auth, farmId);
        return idempotency.executeAtomic(farmId, c.user(), "POST /finance/income", key, req, 201,
                () -> finance.recordIncome(farmId, req, c.user()), FarmIncomeDto.class);
    }

    @GetMapping("/budgets")
    public List<FarmBudgetDto> budgets(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) String status) {
        requireFinance(auth, farmId);
        return finance.listBudgets(farmId, status);
    }

    @PostMapping("/budgets")
    @ResponseStatus(HttpStatus.CREATED)
    public FarmBudgetDto createBudget(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody BudgetCreateRequest req) {
        Caller c = requireFinance(auth, farmId);
        return idempotency.executeAtomic(farmId, c.user(), "POST /finance/budgets", key, req, 201,
                () -> finance.createBudget(farmId, req, c.user()), FarmBudgetDto.class);
    }

    @PatchMapping("/budgets/{budgetId}")
    public FarmBudgetDto updateBudget(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID budgetId,
            @Valid @RequestBody BudgetUpdateRequest req) {
        requireFinance(auth, farmId);
        return finance.updateBudget(farmId, budgetId, req);
    }

    @GetMapping("/budgets/variance")
    public List<BudgetVarianceDto> budgetVariance(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        requireFinance(auth, farmId);
        return finance.budgetVariance(farmId, from, to);
    }

    @GetMapping("/margin")
    public FinanceMarginSummaryDto margin(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        Caller c = requireFinance(auth, farmId);
        return finance.marginSummary(farmId, c.organizationId(), from, to);
    }

    @GetMapping("/costing/{subjectType}/{subjectId}")
    public CostingBatchDtos.CostingBatchAnalysisDto costingAnalysis(
            Authentication auth, @PathVariable UUID farmId,
            @PathVariable String subjectType, @PathVariable UUID subjectId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Double quotedPricePerKg,
            @RequestParam(required = false) Double targetMarginPct) {
        requireFinance(auth, farmId);
        return costing.analyze(farmId, subjectType, subjectId, from, to, quotedPricePerKg, targetMarginPct);
    }

    @PostMapping("/costing/{subjectType}/{subjectId}/run")
    @ResponseStatus(HttpStatus.CREATED)
    public com.bumi.agropastura.service.ModuleRunRecorder.Outcome runCosting(
            Authentication auth, @PathVariable UUID farmId,
            @PathVariable String subjectType, @PathVariable UUID subjectId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Double quotedPricePerKg,
            @RequestParam(required = false) Double targetMarginPct) {
        Caller c = requireFinance(auth, farmId);
        return costing.runForSubject(farmId, subjectType, subjectId, from, to,
                quotedPricePerKg, targetMarginPct, key, c.user());
    }

    @GetMapping("/shared-spaces")
    public List<SharedSpaceCostDtos.SharedSpaceRuleDto> sharedSpaceRules(
            Authentication auth, @PathVariable UUID farmId) {
        requireFinance(auth, farmId);
        return sharedSpaces.listRules(farmId);
    }

    @PostMapping("/shared-spaces")
    @ResponseStatus(HttpStatus.CREATED)
    public SharedSpaceCostDtos.SharedSpaceRuleDto createSharedSpaceRule(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody SharedSpaceCostDtos.SharedSpaceRuleRequest req) {
        Caller c = requireFinance(auth, farmId);
        return idempotency.executeAtomic(farmId, c.user(), "POST /finance/shared-spaces", key, req, 201,
                () -> sharedSpaces.createRule(farmId, req, c.user()), SharedSpaceCostDtos.SharedSpaceRuleDto.class);
    }

    @GetMapping("/shared-spaces/{ruleId}/split")
    public SharedSpaceCostDtos.SharedSpaceSplitDto sharedSpaceSplit(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID ruleId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        requireFinance(auth, farmId);
        return sharedSpaces.splitBreakdown(farmId, ruleId, from, to);
    }
}
