package com.bumi.agropastura.postproduction;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.postproduction.PostProductionDtos.*;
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

/** Farm-scoped H4 post-production API, strictly gated by module {@code post_production} (OFF by default). */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/post-production")
@RequiredArgsConstructor
public class PostProductionController {

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final PostProductionService service;
    private final IdempotencyService idempotency;

    private record Caller(UUID user, UUID organizationId, Role role) {}

    private Caller requirePP(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        Role role = guard.requireScope(user, farmId, min, "post_production");
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), "post_production");
        return new Caller(user, farm.getOrganizationId(), role);
    }

    @GetMapping("/summary")
    public PostProdSummaryDto summary(Authentication auth, @PathVariable UUID farmId) {
        requirePP(auth, farmId, Role.FIELD_OPERATOR);
        return service.summary(farmId);
    }

    @GetMapping("/storage-units")
    public List<StorageUnitDto> storageUnits(Authentication auth, @PathVariable UUID farmId) {
        requirePP(auth, farmId, Role.FIELD_OPERATOR);
        return service.listStorageUnits(farmId);
    }

    @PostMapping("/storage-units")
    @ResponseStatus(HttpStatus.CREATED)
    public StorageUnitDto createStorageUnit(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody StorageUnitCreateRequest req) {
        Caller c = requirePP(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, c.user(), "POST /post-production/storage-units", key, req, 201,
                () -> service.createStorageUnit(farmId, req, c.user()), StorageUnitDto.class);
    }

    @PostMapping("/storage-units/{unitId}/movements")
    @ResponseStatus(HttpStatus.CREATED)
    public StorageUnitDto recordMovement(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID unitId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody StorageMovementRequest req) {
        Caller c = requirePP(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(),
                "POST /post-production/storage-units/" + unitId + "/movements", key, req, 201,
                () -> service.recordStorageMovement(farmId, unitId, req, c.user()), StorageUnitDto.class);
    }

    @GetMapping("/storage-units/{unitId}/sensors")
    public List<StorageSensorPointDto> sensors(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID unitId,
            @RequestParam(defaultValue = "7") int days) {
        requirePP(auth, farmId, Role.FIELD_OPERATOR);
        return service.sensorHistory(farmId, unitId, days);
    }

    @GetMapping("/grading-runs")
    public List<GradingRunDto> gradingRuns(Authentication auth, @PathVariable UUID farmId) {
        requirePP(auth, farmId, Role.FIELD_OPERATOR);
        return service.listGradingRuns(farmId);
    }

    @PostMapping("/grading-runs")
    @ResponseStatus(HttpStatus.CREATED)
    public GradingRunDto createGradingRun(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody GradingRunRequest req) {
        Caller c = requirePP(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /post-production/grading-runs", key, req, 201,
                () -> service.createGradingRun(farmId, c.organizationId(), req, c.user()), GradingRunDto.class);
    }

    @GetMapping("/processing-runs")
    public List<ProcessingRunDto> processingRuns(Authentication auth, @PathVariable UUID farmId) {
        Caller c = requirePP(auth, farmId, Role.FIELD_OPERATOR);
        return service.listProcessingRuns(farmId, c.role().atLeast(Role.MANAGER));
    }

    @PostMapping("/processing-runs")
    @ResponseStatus(HttpStatus.CREATED)
    public ProcessingRunDto createProcessingRun(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody ProcessingRunRequest req) {
        Caller c = requirePP(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /post-production/processing-runs", key, req, 201,
                () -> service.createProcessingRun(farmId, c.organizationId(), req, c.user(), c.role().atLeast(Role.MANAGER)),
                ProcessingRunDto.class);
    }

    @GetMapping("/coas")
    public List<CoaRecordDto> coas(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) UUID lotId) {
        requirePP(auth, farmId, Role.FIELD_OPERATOR);
        return service.listCoas(farmId, lotId);
    }

    @PostMapping("/coas")
    @ResponseStatus(HttpStatus.CREATED)
    public CoaRecordDto recordCoa(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody CoaRequest req) {
        Caller c = requirePP(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /post-production/coas", key, req, 201,
                () -> service.recordCoa(farmId, req, c.user()), CoaRecordDto.class);
    }

    @GetMapping("/recall/{lotId}")
    public RecallTraceDto recallTrace(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID lotId) {
        requirePP(auth, farmId, Role.SUPERVISOR);
        return service.recallTrace(farmId, lotId);
    }

    @PostMapping("/recall/{lotId}/quarantine")
    public RecallTraceDto quarantineRecall(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID lotId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody RecallQuarantineRequest req) {
        Caller c = requirePP(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, c.user(),
                "POST /post-production/recall/" + lotId + "/quarantine", key, req, 200,
                () -> service.quarantineRecall(farmId, lotId, req, c.user()), RecallTraceDto.class);
    }

    @GetMapping("/handoffs")
    public List<BulkHandoffDto> handoffs(Authentication auth, @PathVariable UUID farmId) {
        Caller c = requirePP(auth, farmId, Role.FIELD_OPERATOR);
        return service.listHandoffs(farmId, c.role().atLeast(Role.MANAGER));
    }

    @PostMapping("/handoffs")
    @ResponseStatus(HttpStatus.CREATED)
    public BulkHandoffDto createHandoff(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody BulkHandoffRequest req) {
        Caller c = requirePP(auth, farmId, Role.MANAGER);
        return idempotency.executeAtomic(farmId, c.user(), "POST /post-production/handoffs", key, req, 201,
                () -> service.createHandoff(farmId, req, c.user(), true), BulkHandoffDto.class);
    }
}
