package com.bumi.agropastura.events;

import com.bumi.agropastura.events.OutboxAdminDtos.OutboxEventDto;
import com.bumi.agropastura.events.OutboxAdminDtos.OutboxPageDto;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

/** Farm-scoped outbox admin endpoints (manager+). */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/admin/outbox")
@RequiredArgsConstructor
public class OutboxAdminController {

    private final FarmAccessGuard guard;
    private final OutboxAdminService outbox;
    private final IdempotencyService idempotency;

    @GetMapping
    public OutboxPageDto list(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestParam(defaultValue = "failed") String status,
            @RequestParam(required = false) String eventType,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.MANAGER);
        return outbox.list(farmId, status, eventType, limit, offset);
    }

    @PostMapping("/{eventId}/retry")
    public OutboxEventDto retry(
            Authentication auth,
            @PathVariable UUID farmId,
            @PathVariable UUID eventId,
            @RequestHeader("Idempotency-Key") String key) {
        UUID userId = FarmAccessGuard.userId(auth);
        guard.require(userId, farmId, Role.MANAGER);
        return idempotency.executeAtomic(
                farmId, userId, "POST /admin/outbox/" + eventId + "/retry", key, Map.of("eventId", eventId),
                200, () -> outbox.retry(farmId, eventId, userId), OutboxEventDto.class);
    }
}
