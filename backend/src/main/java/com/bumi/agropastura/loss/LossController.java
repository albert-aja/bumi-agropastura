package com.bumi.agropastura.loss;

import com.bumi.agropastura.loss.LossDtos.LossDecisionRequest;
import com.bumi.agropastura.loss.LossDtos.LossReviewDto;
import com.bumi.agropastura.loss.LossDtos.LossRuleDto;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class LossController {

    private final LossRuleService rules;
    private final LossDecisionService decisions;
    private final LossAccess access;
    private final IdempotencyService idempotency;
    private final FarmAccessGuard guard;

    @GetMapping("/organizations/{organizationId}/loss-rules")
    public List<LossRuleDto> organizationRules(Authentication auth, @PathVariable UUID organizationId) {
        return rules.organizationRules(FarmAccessGuard.userId(auth), organizationId);
    }

    @PutMapping("/organizations/{organizationId}/loss-rules")
    public LossRuleDto saveRule(Authentication auth, @PathVariable UUID organizationId,
                                @RequestBody LossRuleDto rule) {
        return rules.save(FarmAccessGuard.userId(auth), organizationId, rule);
    }

    @GetMapping("/farms/{farmId}/loss-rules")
    public List<LossRuleDto> farmRules(Authentication auth, @PathVariable UUID farmId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return rules.farmRules(farmId);
    }

    /** Losses waiting for sign-off or decided, newest first; only the types the caller may see. */
    @GetMapping("/farms/{farmId}/loss-reviews")
    public List<LossReviewDto> reviews(Authentication auth, @PathVariable UUID farmId,
                                       @RequestParam(required = false) String status) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.FIELD_OPERATOR);
        return decisions.list(farmId, access.visible(user, farmId), status);
    }

    @PostMapping("/farms/{farmId}/loss-reviews/{id}/decision")
    public LossReviewDto decide(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                @Valid @RequestBody LossDecisionRequest r) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.SUPERVISOR);
        access.require(user, farmId, decisions.type(farmId, id), Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, user, "POST /loss-reviews/" + id + "/decision", key, r, 200,
                () -> decisions.decide(farmId, id, r, user), LossReviewDto.class);
    }
}
