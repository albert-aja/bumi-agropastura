package com.bumi.agropastura.loss;

import com.bumi.agropastura.loss.LossDtos.LossRuleDto;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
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
}
