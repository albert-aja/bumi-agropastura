package com.bumi.agropastura.bioconversion;

import com.bumi.agropastura.bioconversion.BioconversionSubstrateDtos.*;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * REST API for Domain Follow-Up #4B: Phase 3 bioconversion_substrate.
 * Gated by FarmAccessGuard + module bioconversion_substrate + scope bioconversion + role.
 * Advisory and record-keeping only: zero actuator control endpoints.
 */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/bioconversion")
@RequiredArgsConstructor
public class BioconversionSubstrateController {

    private static final String MODULE_KEY = "bioconversion_substrate";
    private static final String SCOPE_KEY = "bioconversion";

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final FarmMapper farms;
    private final BioconversionSubstrateService service;
    private final IdempotencyService idempotency;

    private record Ctx(UUID userId, UUID orgId) {}

    private Ctx require(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, min, SCOPE_KEY);
        UUID orgId = farms.selectById(farmId).getOrganizationId();
        modules.requireEnabled(orgId, MODULE_KEY);
        return new Ctx(user, orgId);
    }

    @GetMapping("/profiles")
    public List<SubstrateProfileDto> listProfiles(Authentication auth, @PathVariable UUID farmId) {
        Ctx ctx = require(auth, farmId, Role.FIELD_OPERATOR);
        return service.listProfiles(ctx.orgId());
    }

    @GetMapping("/units")
    public List<SubstrateUnitDto> listUnits(Authentication auth, @PathVariable UUID farmId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return service.listUnits(farmId);
    }

    @PostMapping("/units")
    @ResponseStatus(HttpStatus.CREATED)
    public SubstrateUnitDto createUnit(Authentication auth,
                                       @PathVariable UUID farmId,
                                       @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                       @Valid @RequestBody CreateSubstrateUnitRequest req) {
        Ctx ctx = require(auth, farmId, Role.SUPERVISOR);
        // optional on this route only: the web unit form sends no key
        return idempotency.executeAtomic(farmId, ctx.userId(), "POST /bioconversion/units", idempotencyKey, req, 201,
                () -> service.createUnit(farmId, req), SubstrateUnitDto.class);
    }

    @GetMapping("/batches")
    public List<BioconversionBatchDto> listBatches(Authentication auth,
                                                   @PathVariable UUID farmId,
                                                   @RequestParam(required = false) String status) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return service.listBatches(farmId, status);
    }

    @PostMapping("/batches")
    @ResponseStatus(HttpStatus.CREATED)
    public BioconversionBatchDto createBatch(Authentication auth,
                                             @PathVariable UUID farmId,
                                             @RequestHeader("Idempotency-Key") String idempotencyKey,
                                             @Valid @RequestBody CreateBioconversionBatchRequest req) {
        Ctx ctx = require(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, ctx.userId(), "POST /bioconversion/batches", idempotencyKey, req, 201,
                () -> service.createBatch(farmId, ctx.orgId(), ctx.userId(), req), BioconversionBatchDto.class);
    }

    @GetMapping("/batches/{batchId}/events")
    public List<BioconversionEventDto> listEvents(Authentication auth,
                                                  @PathVariable UUID farmId,
                                                  @PathVariable UUID batchId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return service.listEvents(farmId, batchId);
    }

    @PostMapping("/batches/{batchId}/events")
    @ResponseStatus(HttpStatus.CREATED)
    public BioconversionEventDto recordEvent(Authentication auth,
                                             @PathVariable UUID farmId,
                                             @PathVariable UUID batchId,
                                             @RequestHeader("Idempotency-Key") String idempotencyKey,
                                             @Valid @RequestBody RecordBioconversionEventRequest req) {
        Ctx ctx = require(auth, farmId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, ctx.userId(), "POST /bioconversion/batches/" + batchId + "/events",
                idempotencyKey, req, 201,
                () -> service.recordEvent(farmId, ctx.orgId(), ctx.userId(), batchId, req),
                BioconversionEventDto.class);
    }

    @GetMapping("/units/{unitId}/climate")
    public List<SubstrateClimateReadingDto> listClimate(Authentication auth,
                                                        @PathVariable UUID farmId,
                                                        @PathVariable UUID unitId) {
        require(auth, farmId, Role.FIELD_OPERATOR);
        return service.listClimate(farmId, unitId);
    }

    @PostMapping("/units/{unitId}/climate")
    @ResponseStatus(HttpStatus.CREATED)
    public SubstrateClimateReadingDto recordClimate(Authentication auth,
                                                    @PathVariable UUID farmId,
                                                    @PathVariable UUID unitId,
                                                    @RequestHeader("Idempotency-Key") String idempotencyKey,
                                                    @Valid @RequestBody RecordSubstrateClimateRequest req) {
        Ctx ctx = require(auth, farmId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, ctx.userId(), "POST /bioconversion/units/" + unitId + "/climate",
                idempotencyKey, req, 201,
                () -> service.recordClimate(farmId, ctx.userId(), unitId, req),
                SubstrateClimateReadingDto.class);
    }
}
