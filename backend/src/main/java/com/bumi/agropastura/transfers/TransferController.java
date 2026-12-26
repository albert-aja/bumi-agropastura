package com.bumi.agropastura.transfers;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import com.bumi.agropastura.transfers.TransferDtos.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Farm-scoped circular internal transfers with atomic stock moves and lot lineage. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/transfers")
@RequiredArgsConstructor
public class TransferController {

    private static final String[] ANY_SCOPES = {"inventory", "crop", "livestock", "post_production", "fertilizer"};

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final TransferService transfers;
    private final IdempotencyService idempotency;

    @GetMapping
    public List<TransferDto> list(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String kind,
            @RequestParam(defaultValue = "100") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        UUID user = FarmAccessGuard.userId(auth);
        Role role = guard.requireAnyScope(user, farmId, Role.FIELD_OPERATOR, ANY_SCOPES);
        return transfers.list(farmId, from, to, kind, limit, offset, role.atLeast(Role.SUPERVISOR));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TransferDto create(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody TransferCreateRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireAnyScope(user, farmId, Role.SUPERVISOR, ANY_SCOPES);
        Farm farm = farms.selectById(farmId);
        UUID orgId = farm.getOrganizationId();
        if (req.stockAction() != null) {
            guard.requireScope(user, farmId, Role.SUPERVISOR, "inventory");
            modules.requireEnabled(orgId, "inventory");
        }
        if (req.manureLotId() != null) {
            guard.requireScope(user, farmId, Role.SUPERVISOR, "livestock");
            modules.requireEnabled(orgId, "livestock");
        }
        return idempotency.executeAtomic(farmId, user, "POST /transfers", key, req, 201,
                () -> transfers.create(farmId, orgId, user, req), TransferDto.class);
    }

    @GetMapping("/summary")
    public TransferSummaryDto summary(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireAnyScope(user, farmId, Role.MANAGER, ANY_SCOPES);
        return transfers.summary(farmId, from, to);
    }
}
