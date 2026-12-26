package com.bumi.agropastura.lots;

import com.bumi.agropastura.lots.LotDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Farm-scoped production lot list, trace detail, quarantine release, and historical backfill. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/lots")
@RequiredArgsConstructor
public class LotController {

    private final FarmAccessGuard guard;
    private final ProductionLotService lots;
    private final IdempotencyService idempotency;

    @GetMapping
    public List<ProductionLotDto> list(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String lotKind,
            @RequestParam(required = false) String originDomain,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        guard.requireAnyScope(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR,
                "crop", "livestock", "post_production", "commerce");
        return lots.list(farmId, status, lotKind, originDomain, from, to, limit, offset);
    }

    @GetMapping("/{lotId}")
    public LotDetailDto detail(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID lotId) {
        guard.requireAnyScope(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR,
                "crop", "livestock", "post_production", "commerce");
        return lots.detail(farmId, lotId);
    }

    @PostMapping("/{lotId}/release")
    public ProductionLotDto release(
            Authentication auth,
            @PathVariable UUID farmId,
            @PathVariable UUID lotId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody LotReleaseRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireAnyScope(user, farmId, Role.MANAGER, "crop", "livestock");
        String origin = lots.originDomainOf(farmId, lotId);
        String requiredScope = ProductionLotService.ORIGIN_LIVESTOCK.equals(origin) ? "livestock" : "crop";
        guard.requireScope(user, farmId, Role.MANAGER, requiredScope);
        return idempotency.executeAtomic(farmId, user, "POST /lots/" + lotId + "/release", key, req, 200,
                () -> lots.release(farmId, lotId, req.reason(), user), ProductionLotDto.class);
    }

    @PostMapping("/backfill")
    public LotBackfillResultDto backfill(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody LotBackfillRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireAnyScope(user, farmId, Role.MANAGER, "crop", "livestock");
        return idempotency.executeAtomic(farmId, user, "POST /lots/backfill", key, req, 200,
                () -> lots.backfill(farmId, req.from(), req.to(), user), LotBackfillResultDto.class);
    }
}
