package com.bumi.agropastura.fertilizer;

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

    @GetMapping("/farms/{farmId}/fertilizer/policy")
    public PolicyOverview policy(Authentication auth, @PathVariable UUID farmId) {
        return policies.overview(access.reader(auth, farmId).organizationId());
    }

    @PostMapping("/farms/{farmId}/fertilizer/policy")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createPolicy(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody PolicyRequest r) {
        Caller c = access.writer(auth, farmId, Role.MANAGER, INVENTORY);
        return new IdDto(policies.create(c.organizationId(), r, c.user()));
    }

    @GetMapping("/farms/{farmId}/fertilizer/nutrient-balances")
    public List<BlockBalanceDto> balances(Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        Caller c = access.reader(auth, farmId);
        return balances.balances(farmId, c.organizationId(), asOf == null ? LocalDate.now() : asOf);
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
        return balances.addEntry(farmId, r, key, c.user());
    }

    @PostMapping("/farms/{farmId}/fertilizer/nutrient-entries/{id}/void")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto voidEntry(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                           @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        Caller c = access.writer(auth, farmId, Role.SUPERVISOR, INVENTORY);
        return balances.voidEntry(farmId, id, key, c.user());
    }

    @GetMapping("/farms/{farmId}/fertilizer/nutrient-plans")
    public List<PlanCoverageDto> plans(Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        Caller c = access.reader(auth, farmId);
        return plans.plans(farmId, c.organizationId(), asOf == null ? LocalDate.now() : asOf);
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
}
