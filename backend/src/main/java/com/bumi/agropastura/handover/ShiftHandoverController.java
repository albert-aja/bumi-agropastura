package com.bumi.agropastura.handover;

import com.bumi.agropastura.handover.ShiftHandoverDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Farm-scoped append-only shift handover logbook. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/shift-handovers")
@RequiredArgsConstructor
public class ShiftHandoverController {

    private final FarmAccessGuard guard;
    private final ShiftHandoverService handovers;
    private final IdempotencyService idempotency;

    @GetMapping
    public List<ShiftHandoverDto> list(Authentication auth,
                                       @PathVariable UUID farmId,
                                       @RequestParam(defaultValue = "20") int limit) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return handovers.list(farmId, limit);
    }

    @PostMapping
    public ShiftHandoverDto create(Authentication auth,
                                   @PathVariable UUID farmId,
                                   @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                   @Valid @RequestBody CreateShiftHandoverRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, user, "POST /shift-handovers", key, req, 200,
                () -> handovers.create(farmId, user, req), ShiftHandoverDto.class);
    }
}
