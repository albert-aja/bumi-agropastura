package com.bumi.agropastura.fertilizer;

import org.springframework.security.access.AccessDeniedException;
import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.fertilizer.FertilizerAccess.Caller;
import com.bumi.agropastura.fertilizer.FertilizerDtos.*;
import com.bumi.agropastura.security.Role;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.bumi.agropastura.fertilizer.FertilizerAccess.INVENTORY;

/** Policy, block nutrient ledger and season plans. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class NutrientController {

    private final FertilizerAccess access;
    private final FertilizerPolicyService policies;
    private final NutrientBalanceService balances;
    private final NutrientPlanService plans;
    private final AutomatedNpkFeedService autoFeeds;

    @GetMapping("/farms/{farmId}/fertilizer/policy")
    public PolicyOverview policy(Authentication auth, @PathVariable UUID farmId) {
        Caller c = access.reader(auth, farmId);
        return policies.overview(c.organizationId(), access.today(farmId), access.organizationManager(c.user(), farmId));
    }

    @PostMapping("/farms/{farmId}/fertilizer/policy")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createPolicy(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody PolicyRequest r) {
        Caller c = access.writer(auth, farmId, Role.MANAGER, INVENTORY);
        // the limits apply to every farm of the organization, so a role on one farm is not enough
        if (!access.organizationManager(c.user(), farmId)) throw new AccessDeniedException("access denied");
        notAfterToday(farmId, r.reviewedOn(), "reviewedOn");
        return new IdDto(policies.create(c.organizationId(), r, c.user()));
    }

    @GetMapping("/farms/{farmId}/fertilizer/reservations")
    public List<BlockHoldDto> holds(Authentication auth, @PathVariable UUID farmId) {
        access.reader(auth, farmId);
        return plans.activeHolds(farmId);
    }

    @GetMapping("/farms/{farmId}/fertilizer/nutrient-balances")
    public List<BlockBalanceDto> balances(Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        Caller c = access.reader(auth, farmId);
        return balances.balances(farmId, c.organizationId(), asOf == null ? access.today(farmId) : asOf);
    }

    @GetMapping("/farms/{farmId}/fertilizer/nutrient-entries")
    public List<NutrientEntryDto> entries(Authentication auth, @PathVariable UUID farmId,
                                          @RequestParam(required = false) UUID blockId) {
        access.reader(auth, farmId);
        return balances.list(farmId, blockId);
    }

    @PostMapping("/farms/{farmId}/fertilizer/nutrient-entries")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto addEntry(Authentication auth, @PathVariable UUID farmId,
                          @RequestHeader(value = "Idempotency-Key", required = false) String key,
                          @Valid @RequestBody NutrientEntryRequest r) {
        Caller c = access.writer(auth, farmId, Role.SUPERVISOR, INVENTORY);
        notAfterToday(farmId, r.entryDate(), "entryDate");
        return balances.addEntry(farmId, r, key, c.user());
    }

    @PostMapping("/farms/{farmId}/fertilizer/nutrient-entries/reconcile")
    public NpkFeedReconcileDto reconcileFeeds(Authentication auth, @PathVariable UUID farmId) {
        Caller c = access.writer(auth, farmId, Role.SUPERVISOR, INVENTORY);
        return autoFeeds.reconcile(farmId, c.user());
    }

    @PostMapping("/farms/{farmId}/fertilizer/nutrient-entries/{id}/void")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto voidEntry(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                           @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        Caller c = access.writer(auth, farmId, Role.SUPERVISOR, INVENTORY);
        return balances.voidEntry(farmId, id, key, c.user());
    }

    @PostMapping("/farms/{farmId}/fertilizer/nutrient-entries/{id}/confirm-pk-unit")
    public IdDto confirmEntryPkUnit(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                    @Valid @RequestBody ConfirmPkUnitRequest r) {
        access.writer(auth, farmId, Role.SUPERVISOR, INVENTORY);
        return balances.confirmEntryPkUnit(farmId, id, r.pkUnit());
    }

    @PostMapping("/farms/{farmId}/fertilizer/nutrient-credits/{id}/confirm-pk-unit")
    public IdDto confirmCreditPkUnit(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                     @Valid @RequestBody ConfirmPkUnitRequest r) {
        access.writer(auth, farmId, Role.SUPERVISOR, INVENTORY);
        return balances.confirmCreditPkUnit(farmId, id, r.pkUnit());
    }

    @GetMapping("/farms/{farmId}/fertilizer/nutrient-plans")
    public List<PlanCoverageDto> plans(Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        Caller c = access.reader(auth, farmId);
        return plans.plans(farmId, c.organizationId(), asOf == null ? access.today(farmId) : asOf);
    }

    @PostMapping("/farms/{farmId}/fertilizer/nutrient-plans")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createPlan(Authentication auth, @PathVariable UUID farmId,
                            @Valid @RequestBody NutrientPlanRequest r) {
        Caller c = access.writer(auth, farmId, Role.MANAGER, INVENTORY);
        return plans.create(farmId, r, c.user());
    }

    @PostMapping("/farms/{farmId}/fertilizer/nutrient-plans/{id}/cancel")
    public IdDto cancelPlan(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        access.writer(auth, farmId, Role.MANAGER, INVENTORY);
        return plans.cancel(farmId, id);
    }

    private void notAfterToday(UUID farmId, LocalDate date, String field) {
        if (date != null && date.isAfter(access.today(farmId))) {
            throw new IllegalArgumentException(field + " cannot be in the future");
        }
    }
}
