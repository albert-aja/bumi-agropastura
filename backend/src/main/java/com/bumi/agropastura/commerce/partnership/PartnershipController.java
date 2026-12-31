package com.bumi.agropastura.commerce.partnership;

import com.bumi.agropastura.commerce.partnership.PartnershipDtos.*;
import com.bumi.agropastura.entity.Farm;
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

import java.util.List;
import java.util.UUID;

/**
 * Farm-scoped kemitraan (contract farming & livestock caretaking) API.
 * Strictly gated by {@code commerce_b2b} (OFF by default) and scope {@code commerce}.
 * Management settlement records ONLY — zero banking or payment execution.
 */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/commerce/partnerships")
@RequiredArgsConstructor
public class PartnershipController {

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final PartnershipService service;
    private final IdempotencyService idempotency;

    private record Caller(UUID user, UUID organizationId, Role role) {}

    private Caller requireCommerce(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        Role role = guard.requireScope(user, farmId, min, "commerce");
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), "commerce_b2b");
        return new Caller(user, farm.getOrganizationId(), role);
    }

    @GetMapping("/summary")
    public PartnershipSummaryDto summary(Authentication auth, @PathVariable UUID farmId) {
        Caller c = requireCommerce(auth, farmId, Role.FIELD_OPERATOR);
        return service.summary(farmId, c.role().atLeast(Role.MANAGER));
    }

    @GetMapping("/assets")
    public List<PartnerAssetOptionDto> assets(Authentication auth, @PathVariable UUID farmId) {
        requireCommerce(auth, farmId, Role.FIELD_OPERATOR);
        return service.listAssets(farmId);
    }

    @PatchMapping("/assets/{assetType}/{assetId}/ownership")
    public PartnerAssetOptionDto updateAssetOwnership(
            Authentication auth, @PathVariable UUID farmId,
            @PathVariable String assetType, @PathVariable UUID assetId,
            @Valid @RequestBody AssetOwnershipUpdateRequest req) {
        requireCommerce(auth, farmId, Role.MANAGER);
        return service.updateAssetOwnership(farmId, assetType, assetId, req);
    }

    @GetMapping
    public List<PartnershipDto> list(Authentication auth, @PathVariable UUID farmId) {
        Caller c = requireCommerce(auth, farmId, Role.FIELD_OPERATOR);
        return service.listPartnerships(farmId, c.role().atLeast(Role.MANAGER));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PartnershipDto create(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody PartnershipCreateRequest req) {
        Caller c = requireCommerce(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, c.user(), "POST /commerce/partnerships", key, req, 201,
                () -> service.createPartnership(farmId, c.organizationId(), req, c.user()), PartnershipDto.class);
    }

    @PatchMapping("/{partnershipId}/status")
    public PartnershipDto updateStatus(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID partnershipId,
            @Valid @RequestBody PartnershipStatusRequest req) {
        requireCommerce(auth, farmId, Role.MANAGER);
        return service.updatePartnershipStatus(farmId, partnershipId, req.status());
    }

    @GetMapping("/{partnershipId}/advances")
    public List<PartnershipAdvanceDto> advances(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID partnershipId) {
        Caller c = requireCommerce(auth, farmId, Role.FIELD_OPERATOR);
        return service.listAdvances(farmId, partnershipId, c.role().atLeast(Role.MANAGER));
    }

    @PostMapping("/{partnershipId}/advances")
    @ResponseStatus(HttpStatus.CREATED)
    public PartnershipAdvanceDto recordAdvance(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID partnershipId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody PartnershipAdvanceCreateRequest req) {
        Caller c = requireCommerce(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, c.user(),
                "POST /commerce/partnerships/" + partnershipId + "/advances", key, req, 201,
                () -> service.recordAdvance(farmId, c.organizationId(), partnershipId, req, c.user()),
                PartnershipAdvanceDto.class);
    }

    @GetMapping("/{partnershipId}/returns")
    public List<PartnershipReturnDto> returns(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID partnershipId) {
        Caller c = requireCommerce(auth, farmId, Role.FIELD_OPERATOR);
        return service.listReturns(farmId, partnershipId, c.role().atLeast(Role.MANAGER));
    }

    @PostMapping("/{partnershipId}/returns")
    @ResponseStatus(HttpStatus.CREATED)
    public PartnershipReturnDto recordReturn(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID partnershipId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody PartnershipReturnCreateRequest req) {
        Caller c = requireCommerce(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, c.user(),
                "POST /commerce/partnerships/" + partnershipId + "/returns", key, req, 201,
                () -> service.recordReturn(farmId, c.organizationId(), partnershipId, req, c.user()),
                PartnershipReturnDto.class);
    }

    @GetMapping("/{partnershipId}/settlements")
    public List<PartnershipSettlementDto> settlements(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID partnershipId) {
        requireCommerce(auth, farmId, Role.MANAGER);
        return service.listSettlements(farmId, partnershipId);
    }

    @PostMapping("/{partnershipId}/settlements")
    @ResponseStatus(HttpStatus.CREATED)
    public PartnershipSettlementDto createSettlement(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID partnershipId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody PartnershipSettlementCreateRequest req) {
        Caller c = requireCommerce(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, c.user(),
                "POST /commerce/partnerships/" + partnershipId + "/settlements", key, req, 201,
                () -> service.createSettlement(farmId, c.organizationId(), partnershipId, req, c.user()),
                PartnershipSettlementDto.class);
    }
}
