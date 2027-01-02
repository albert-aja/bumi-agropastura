package com.bumi.agropastura.iot.actuation;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.iot.actuation.ActuationDtos.*;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Opt-in remote & automated actuation API (module: iot_actuation, default FALSE).
 * Strictly isolated from advisory-only telemetry/irrigation/Watch Station endpoints.
 * Requires manager/owner role with sensors scope AND org module iot_actuation enabled.
 */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/actuation")
@RequiredArgsConstructor
public class ActuationController {

    private static final String MODULE = "iot_actuation";

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final IdempotencyService idempotency;
    private final ActuationService actuation;

    private record Caller(UUID userId, UUID organizationId) {}

    private Caller requireOptIn(Authentication auth, UUID farmId) {
        UUID userId = FarmAccessGuard.userId(auth);
        guard.requireScope(userId, farmId, Role.MANAGER, "sensors");
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), MODULE);
        return new Caller(userId, farm.getOrganizationId());
    }

    @GetMapping("/overview")
    public OverviewDto overview(Authentication auth, @PathVariable UUID farmId) {
        requireOptIn(auth, farmId);
        return actuation.overview(farmId, true);
    }

    @GetMapping("/rules")
    public List<RuleDto> rules(Authentication auth, @PathVariable UUID farmId) {
        requireOptIn(auth, farmId);
        return actuation.listRules(farmId);
    }

    @PostMapping("/rules")
    @ResponseStatus(HttpStatus.CREATED)
    public RuleDto createRule(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody RuleRequest body) {
        Caller c = requireOptIn(auth, farmId);
        return actuation.createRule(c.organizationId(), farmId, c.userId(), body);
    }

    @PatchMapping("/rules/{ruleId}/toggle")
    public RuleDto toggleRule(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID ruleId,
                              @Valid @RequestBody RuleToggleRequest body) {
        requireOptIn(auth, farmId);
        return actuation.toggleRule(farmId, ruleId, Boolean.TRUE.equals(body.enabled()));
    }

    @PostMapping("/rules/{ruleId}/evaluate")
    public RuleEvaluationDto evaluateRule(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID ruleId,
                                          @Valid @RequestBody(required = false) EvaluateRequest body) {
        Caller c = requireOptIn(auth, farmId);
        return actuation.evaluateRule(c.organizationId(), farmId, c.userId(), ruleId, true, body);
    }

    @GetMapping("/commands")
    public List<CommandDto> commands(Authentication auth, @PathVariable UUID farmId,
                                     @RequestParam(defaultValue = "100") int limit) {
        requireOptIn(auth, farmId);
        return actuation.listCommands(farmId, limit);
    }

    @PostMapping("/commands")
    @ResponseStatus(HttpStatus.CREATED)
    public CommandDto dispatchCommand(Authentication auth, @PathVariable UUID farmId,
                                      @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                      @Valid @RequestBody ManualCommandRequest body) {
        Caller c = requireOptIn(auth, farmId);
        return idempotency.executeAtomic(
                farmId, c.userId(), "POST /actuation/commands", key, body, 201,
                () -> actuation.dispatchManual(c.organizationId(), farmId, c.userId(), body, key),
                CommandDto.class
        );
    }

    @PostMapping("/emergency-stop")
    @ResponseStatus(HttpStatus.CREATED)
    public CommandDto emergencyStop(Authentication auth, @PathVariable UUID farmId,
                                    @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                    @Valid @RequestBody(required = false) EmergencyStopRequest body) {
        Caller c = requireOptIn(auth, farmId);
        return idempotency.executeAtomic(
                farmId, c.userId(), "POST /actuation/emergency-stop", key, body == null ? Map.of() : body, 201,
                () -> actuation.emergencyStop(c.organizationId(), farmId, c.userId(), body, key),
                CommandDto.class
        );
    }

    @PostMapping("/commands/{commandId}/events")
    @ResponseStatus(HttpStatus.CREATED)
    public CommandEventDto recordEvent(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID commandId,
                                       @Valid @RequestBody CommandEventRequest body) {
        Caller c = requireOptIn(auth, farmId);
        return actuation.recordEvent(c.organizationId(), farmId, c.userId(), commandId, body);
    }

    @PostMapping("/commands/{commandId}/reconcile")
    public FeedbackCheckResult reconcile(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID commandId,
                                         @RequestBody(required = false) Map<String, Object> body) {
        Caller c = requireOptIn(auth, farmId);
        BigDecimal value = null;
        if (body != null && body.get("telemetryValue") != null) {
            value = new BigDecimal(String.valueOf(body.get("telemetryValue")));
        }
        return actuation.reconcileFeedback(c.organizationId(), farmId, c.userId(), commandId, value);
    }
}
