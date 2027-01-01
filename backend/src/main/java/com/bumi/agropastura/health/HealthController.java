package com.bumi.agropastura.health;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.health.CareCaseDtos.*;
import com.bumi.agropastura.health.HealthDtos.*;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Farm-scoped pest scouting, vet visits, and audit evidence pack (advisory only, never diagnoses). */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/health")
@RequiredArgsConstructor
public class HealthController {

    private static final String HEALTH_BIOSECURITY = "health_biosecurity";
    private static final String LIVESTOCK = "livestock";
    private static final int FOLLOW_UP_HORIZON_DAYS = 14;
    private static final Set<Role> VET_ONLY = Set.of(Role.VET);
    private static final Set<Role> AGRONOMIST_ONLY = Set.of(Role.AGRONOMIST);

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final HealthService health;
    private final VetFollowUpService followUps;
    private final CareCaseService careCases;
    private final IdempotencyService idempotency;

    private Role requireHealth(UUID user, UUID farmId, Role min, Set<Role> specialists, String... scopes) {
        Role role = guard.requireRoleOrSpecialist(user, farmId, min, specialists, scopes);
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), HEALTH_BIOSECURITY);
        return role;
    }

    /** A vet manages care cases, but work orders stay with supervisors and above. */
    private void requireCaseWrite(UUID user, UUID farmId, Boolean createWorkOrder) {
        if (requireLivestockCare(user, farmId, Role.SUPERVISOR) == Role.VET && Boolean.TRUE.equals(createWorkOrder)) {
            throw new AccessDeniedException("access denied");
        }
    }

    private Role requireLivestockCare(UUID user, UUID farmId, Role min) {
        Role role = guard.requireRoleOrSpecialist(user, farmId, min, VET_ONLY, "livestock");
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        modules.requireEnabled(farm.getOrganizationId(), LIVESTOCK);
        return role;
    }

    @GetMapping("/scouting")
    public List<PestScoutingDto> listScouting(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID zoneId,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String severity) {
        requireHealth(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, AGRONOMIST_ONLY, "crop", "compliance");
        return health.listScouting(farmId, from, to, zoneId, category, severity);
    }

    @PostMapping("/scouting")
    @ResponseStatus(HttpStatus.CREATED)
    public PestScoutingDto recordScouting(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody PestScoutingRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        Role min = req.correctsId() == null ? Role.FIELD_OPERATOR : Role.SUPERVISOR;
        Role role = requireHealth(user, farmId, min, AGRONOMIST_ONLY, "crop", "compliance");
        return idempotency.executeAtomic(farmId, user, "POST /health/scouting", key, req, 201,
                () -> health.recordScouting(farmId, req, user, role.atLeast(Role.SUPERVISOR) || role == Role.AGRONOMIST),
                PestScoutingDto.class);
    }

    @GetMapping("/vet-visits")
    public List<VetVisitDto> listVetVisits(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) UUID groupId) {
        Role role = requireHealth(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, VET_ONLY,
                "livestock", "compliance");
        return health.listVetVisits(farmId, from, to, groupId, role.atLeast(Role.SUPERVISOR) || role == Role.VET);
    }

    @PostMapping("/vet-visits")
    @ResponseStatus(HttpStatus.CREATED)
    public VetVisitDto recordVetVisit(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody VetVisitRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        requireHealth(user, farmId, Role.SUPERVISOR, VET_ONLY, "livestock", "compliance");
        return idempotency.executeAtomic(farmId, user, "POST /health/vet-visits", key, req, 201,
                () -> health.recordVetVisit(farmId, req, user), VetVisitDto.class);
    }

    @GetMapping("/vet-follow-ups")
    public List<VetFollowUpDto> listVetFollowUps(Authentication auth, @PathVariable UUID farmId) {
        requireHealth(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, VET_ONLY, "livestock", "compliance");
        return followUps.open(farmId, followUps.today(farmId), FOLLOW_UP_HORIZON_DAYS);
    }

    @PostMapping("/vet-follow-ups/{visitId}/complete")
    @ResponseStatus(HttpStatus.CREATED)
    public VetFollowUpClosureDto closeVetFollowUp(
            Authentication auth, @PathVariable UUID farmId,
            @PathVariable UUID visitId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody VetFollowUpCloseRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        requireHealth(user, farmId, Role.SUPERVISOR, VET_ONLY, "livestock", "compliance");
        return idempotency.executeAtomic(farmId, user, "POST /health/vet-follow-ups/" + visitId + "/complete", key, req,
                201, () -> followUps.close(farmId, visitId, req, user), VetFollowUpClosureDto.class);
    }

    @GetMapping("/audit-pack")
    public AuditEvidencePackDto auditPack(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        requireHealth(FarmAccessGuard.userId(auth), farmId, Role.MANAGER, Set.of(),
                "compliance", "crop", "livestock");
        return health.auditPack(farmId, from, to);
    }

    @GetMapping("/care-cases")
    public List<CareCaseDto> listCareCases(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) UUID animalId,
            @RequestParam(required = false) UUID groupId) {
        requireLivestockCare(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return careCases.list(farmId, status, animalId, groupId);
    }

    @PostMapping("/care-cases")
    @ResponseStatus(HttpStatus.CREATED)
    public CareCaseDto createCareCase(
            Authentication auth, @PathVariable UUID farmId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody CareCaseCreateRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        requireCaseWrite(user, farmId, req.createWorkOrder());
        return idempotency.executeAtomic(farmId, user, "POST /health/care-cases", key, req, 201,
                () -> careCases.create(farmId, req, user), CareCaseDto.class);
    }

    @PostMapping("/care-cases/{caseId}/events")
    @ResponseStatus(HttpStatus.CREATED)
    public CareCaseDto appendCareCaseEvent(
            Authentication auth, @PathVariable UUID farmId,
            @PathVariable UUID caseId,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody CareCaseEventRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        requireCaseWrite(user, farmId, req.createWorkOrder());
        return idempotency.executeAtomic(farmId, user, "POST /health/care-cases/" + caseId + "/events", key, req, 201,
                () -> careCases.appendEvent(farmId, caseId, req, user), CareCaseDto.class);
    }
}
