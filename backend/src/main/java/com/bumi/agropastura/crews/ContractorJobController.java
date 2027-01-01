package com.bumi.agropastura.crews;

import com.bumi.agropastura.crews.ContractorJobDtos.*;
import com.bumi.agropastura.dto.ApiDtos.IdDto;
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
 * Farm-scoped contractor (borongan) job records, photo-backed progress logs, and supervisor sign-off.
 * Record-only — zero banking, payments, or disbursement.
 */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/crews/contractor-jobs")
@RequiredArgsConstructor
public class ContractorJobController {

    private static final String SCOPE = "field_ops";
    private static final String[] FINANCE_SCOPES = {"crop", "livestock", "inventory", "equipment", "field_ops", "commerce"};

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final ContractorJobService service;
    private final IdempotencyService idempotency;

    private record Caller(UUID user, Role role) {}

    private Caller requireFieldOps(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        Role role = guard.requireScope(user, farmId, min, SCOPE);
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), SCOPE);
        return new Caller(user, role);
    }

    /**
     * Allows either field_ops operators/supervisors/managers OR finance managers (so FinancePanel
     * can list signed-off unbooked jobs even if field_ops is scoped separately).
     */
    private Caller requireReader(Authentication auth, UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        try {
            Role role = guard.requireScope(user, farmId, Role.FIELD_OPERATOR, SCOPE);
            modules.requireEnabled(farm.getOrganizationId(), SCOPE);
            return new Caller(user, role);
        } catch (AccessDeniedException ex) {
            Role role = guard.requireAnyScope(user, farmId, Role.MANAGER, FINANCE_SCOPES);
            modules.requireEnabled(farm.getOrganizationId(), "ag_business");
            return new Caller(user, role);
        }
    }

    @GetMapping
    public List<ContractorJobDto> listJobs(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String workType,
            @RequestParam(required = false) UUID contractorWorkerId,
            @RequestParam(defaultValue = "false") boolean unbookedOnly) {
        Caller c = requireReader(auth, farmId);
        return service.listJobs(farmId, status, workType, contractorWorkerId, unbookedOnly,
                c.role().atLeast(Role.MANAGER));
    }

    @GetMapping("/{jobId}")
    public ContractorJobDetailDto getJob(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID jobId) {
        Caller c = requireReader(auth, farmId);
        return service.getJobDetail(farmId, jobId, c.role().atLeast(Role.MANAGER));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createJob(Authentication auth, @PathVariable UUID farmId,
                           @RequestHeader(value = "Idempotency-Key", required = false) String key,
                           @Valid @RequestBody ContractorJobCreateRequest req) {
        Caller c = requireFieldOps(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /crews/contractor-jobs", key, req, 201,
                () -> new IdDto(service.createJob(farmId, req, c.user(), c.role().atLeast(Role.MANAGER))),
                IdDto.class);
    }

    @PatchMapping("/{jobId}")
    public ContractorJobDto updateJob(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID jobId,
                                      @Valid @RequestBody ContractorJobUpdateRequest req) {
        Caller c = requireFieldOps(auth, farmId, Role.SUPERVISOR);
        return service.updateJob(farmId, jobId, req, c.role().atLeast(Role.MANAGER));
    }

    @PostMapping("/{jobId}/progress")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto recordProgress(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID jobId,
                                @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                @Valid @RequestBody ContractorJobProgressRequest req) {
        Caller c = requireFieldOps(auth, farmId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /crews/contractor-jobs/" + jobId + "/progress",
                key, req, 201,
                () -> new IdDto(service.recordProgress(farmId, jobId, req, c.user())),
                IdDto.class);
    }

    @PostMapping("/{jobId}/sign-off")
    @ResponseStatus(HttpStatus.CREATED)
    public ContractorJobSignOffDto signOff(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID jobId,
                                           @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                           @Valid @RequestBody ContractorJobSignOffRequest req) {
        Caller c = requireFieldOps(auth, farmId, Role.SUPERVISOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /crews/contractor-jobs/" + jobId + "/sign-off",
                key, req, 201,
                () -> service.signOff(farmId, jobId, req, c.user()),
                ContractorJobSignOffDto.class);
    }
}

