package com.bumi.agropastura.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.format.annotation.DateTimeFormat;
import java.time.LocalDate;
import com.bumi.agropastura.entity.FieldReading;
import com.bumi.agropastura.dto.ApiDtos.*;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.entity.WaterBalanceSnapshot;
import com.bumi.agropastura.harvest.HarvestReviewService;
import com.bumi.agropastura.platform.LineAttributeService;
import com.bumi.agropastura.platform.ZoneAttributeService;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.TenantContext;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Thin REST layer, farm-scoped: /api/v1/farms/{farmId}/...
 * Every handler checks the caller's role on {farmId} FIRST, then verifies that any zone/alert/snapshot id
 * really belongs to that farm (resolved from the database, never from the request body).
 * There are deliberately no pump/valve/actuator endpoints: the system is advisory only.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ApiController {

    private final FarmAccessGuard guard;
    private final QueryService queries;
    private final InputService inputs;
    private final RunService runs;
    private final AlertService alertService;
    private final HarvestReviewService harvestReview;
    private final ZoneAttributeService zoneAttributes;
    private final LineAttributeService lineAttributes;
    private final PowerSupplyService powerSupplies;
    private final ModuleConfigService moduleConfigs;
    private final IdempotencyService idempotency;
    private final MemberService members;
    private final UnconfirmedValuesService unconfirmedValues;
    private final com.bumi.agropastura.setup.CompanyService companies;
    private final com.bumi.agropastura.team.OrgTeamService orgTeam;

    private static final java.util.Set<Role> AGRONOMIST_ONLY = java.util.Set.of(Role.AGRONOMIST);
    private static final java.util.Set<Role> BOTH_SPECIALISTS = java.util.Set.of(Role.VET, Role.AGRONOMIST);

    private UUID requireScope(Authentication auth, UUID farmId, Role min, String scope) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, min, scope);
        return user;
    }

    private UUID requireScopeOrSpecialist(Authentication auth, UUID farmId, Role min,
                                          java.util.Set<Role> specialists, String... scopes) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireRoleOrSpecialist(user, farmId, min, specialists, scopes);
        return user;
    }

    // ---------------------------------------------------------------- reads

    @GetMapping("/me/bootstrap")
    public BootstrapDto bootstrap(Authentication auth) {
        UUID user = FarmAccessGuard.userId(auth);
        if (auth.getPrincipal() instanceof Jwt jwt) {
            members.remember(jwt);
            TenantContext.asServer(() -> orgTeam.claimPendingInvites(user, jwt.getClaimAsString("email")));
        }
        List<Farm> accessible = guard.accessibleFarms(user);
        List<BootstrapFarmDto> farmDtos = new ArrayList<>(accessible.size());
        Role highest = null;
        for (Farm f : accessible) {
            Role role = guard.effectiveRole(user, f.getId()).orElse(Role.FIELD_OPERATOR);
            highest = Role.max(highest, role);
            List<String> scopes = List.copyOf(guard.effectiveScopes(user, f.getId()));
            Map<String, Boolean> modules = moduleConfigs.enabledModules(f.getOrganizationId());
            farmDtos.add(new BootstrapFarmDto(f.getId(), f.getOrganizationId(), f.getCode(), f.getName(),
                    f.getTimezone(), role.db(), scopes, modules, f.getLatitude(), f.getLongitude(), f.getUtmSrid(),
                    f.getProvinceCode()));
        }
        String defaultLocale = (highest == null || highest == Role.FIELD_OPERATOR) ? "id" : "en";
        return new BootstrapDto(user, defaultLocale, OffsetDateTime.now(ZoneOffset.UTC), farmDtos,
                companies.listOrganizations(user), members.displayName(user));
    }

    /** Always the caller's own row: the user id comes from the token, never from the request. */
    @PatchMapping("/me/profile")
    public ProfileDto updateProfile(@RequestBody UpdateProfileRequest req, Authentication auth) {
        UUID user = FarmAccessGuard.userId(auth);
        String email = auth.getPrincipal() instanceof Jwt jwt ? jwt.getClaimAsString("email") : null;
        return new ProfileDto(user, members.rename(user, req.displayName(), email));
    }

    @GetMapping("/farms")
    public List<FarmDto> farms(Authentication auth) {
        UUID user = FarmAccessGuard.userId(auth);
        return guard.accessibleFarms(user).stream()
                .map(f -> new FarmDto(f.getId(), f.getOrganizationId(), f.getCode(), f.getName(), f.getTimezone(),
                        guard.effectiveRole(user, f.getId()).map(Role::db).orElse("field_operator"),
                        f.getLatitude(), f.getLongitude(), f.getElevationM(), f.getUtmSrid(), f.getProvinceCode()))
                .toList();
    }

    @GetMapping("/farms/{farmId}/zones")
    public List<ZoneSummaryDto> zones(Authentication auth, @PathVariable UUID farmId) {
        requireScopeOrSpecialist(auth, farmId, Role.FIELD_OPERATOR, AGRONOMIST_ONLY, "map", "crop", "water");
        Farm farm = guard.accessibleFarms(FarmAccessGuard.userId(auth)).stream()
                .filter(f -> f.getId().equals(farmId)).findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        return queries.zoneSummaries(List.of(farm));
    }

    /**
     * Everything Today needs for one farm in one answer. Alerts need the field_ops scope and proposals the
     * water scope; without it the part is null, never an empty list that would read as "nothing open".
     */
    @GetMapping("/farms/{farmId}/overview")
    public FarmOverviewDto overview(Authentication auth, @PathVariable UUID farmId) {
        UUID user = requireScopeOrSpecialist(auth, farmId, Role.FIELD_OPERATOR, BOTH_SPECIALISTS,
                "map", "crop", "water", "livestock");
        Farm farm = guard.accessibleFarms(user).stream()
                .filter(f -> f.getId().equals(farmId)).findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
        var scopes = guard.effectiveScopes(user, farmId);
        List<ZoneSummaryDto> zones = queries.zoneSummaries(List.of(farm));

        List<AnomalyAlertDto> alerts = null;
        if (scopes.contains("all") || scopes.contains("field_ops")) {
            Role role = guard.effectiveRole(user, farmId).orElse(null);
            boolean harvest = role != null && role.atLeast(Role.SUPERVISOR);
            alerts = new java.util.ArrayList<>();
            List<AnomalyAlertDto> page;
            do {
                page = alertService.list(List.of(farmId), new AlertService.AlertFilter(
                        null, false, null, harvest, null, null, null, null, 200, alerts.size()));
                alerts.addAll(page);
            } while (page.size() == 200);
        }
        // waiting for a person: the system's proposals and hand-made plans not yet approved
        List<IrrigationPlanDto> pending = scopes.contains("all") || scopes.contains("water")
                ? inputs.plansByStatuses(farmId, false, List.of("suggested", "pending_approval"))
                : null;

        boolean measured = zones.stream().anyMatch(z -> z.latestWaterStatus() != null);
        var summary = new FarmOverviewSummaryDto(zones.size(),
                zones.stream().map(ZoneSummaryDto::areaM2).filter(java.util.Objects::nonNull)
                        .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add),
                measured ? (int) zones.stream().filter(z -> "STRESS".equals(z.latestWaterStatus())
                        || "CRITICAL".equals(z.latestWaterStatus())).count() : null,
                alerts == null ? null : alerts.size(),
                pending == null ? null : pending.size());
        return new FarmOverviewDto(farmId, summary, zones, alerts, pending);
    }

    @GetMapping("/farms/{farmId}/zones/{zoneId}/snapshots")
    public List<SnapshotDto> zoneSnapshots(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID zoneId,
                                           @RequestParam(defaultValue = "30") int limit,
                                           @RequestParam(defaultValue = "0") int offset) {
        UUID user = requireScopeOrSpecialist(auth, farmId, Role.FIELD_OPERATOR, AGRONOMIST_ONLY, "water", "crop");
        guard.requireRoleOrSpecialistZone(user, farmId, zoneId, Role.FIELD_OPERATOR, AGRONOMIST_ONLY, "water", "crop");
        return queries.zoneSnapshots(zoneId, limit, offset);
    }

    /** The day's current reading with the source and quality of every value; 204 when nothing was recorded. */
    @GetMapping("/farms/{farmId}/zones/{zoneId}/readings/{date}")
    public ResponseEntity<ReadingRequest> reading(Authentication auth, @PathVariable UUID farmId,
                                                  @PathVariable UUID zoneId,
                                                  @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        UUID user = requireScopeOrSpecialist(auth, farmId, Role.FIELD_OPERATOR, AGRONOMIST_ONLY, "water", "crop");
        guard.requireRoleOrSpecialistZone(user, farmId, zoneId, Role.FIELD_OPERATOR, AGRONOMIST_ONLY, "water", "crop");
        FieldReading r = inputs.current(zoneId, date);
        if (r == null) return ResponseEntity.noContent().build();
        return ResponseEntity.ok(toReadingRequest(r));
    }

    /** {@link #reading} for every zone of the farm; zones with nothing recorded that day are left out. */
    @GetMapping("/farms/{farmId}/readings/{date}")
    public List<ReadingRequest> farmReadings(Authentication auth, @PathVariable UUID farmId,
                                             @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        requireScopeOrSpecialist(auth, farmId, Role.FIELD_OPERATOR, AGRONOMIST_ONLY, "water", "crop");
        return inputs.currentForFarm(farmId, date).stream().map(ApiController::toReadingRequest).toList();
    }

    /** {@link #zoneSnapshots} for every zone of the farm, newest first within each zone. */
    @GetMapping("/farms/{farmId}/snapshots")
    public List<SnapshotDto> farmSnapshots(Authentication auth, @PathVariable UUID farmId,
                                           @RequestParam(defaultValue = "30") int limit) {
        requireScopeOrSpecialist(auth, farmId, Role.FIELD_OPERATOR, AGRONOMIST_ONLY, "water", "crop");
        return queries.farmSnapshots(farmId, limit);
    }

    private static ReadingRequest toReadingRequest(FieldReading r) {
        return new ReadingRequest(r.getZoneId(), r.getReadingDate(),
                r.getRainfallMm(), r.getRainfallSource(), r.getRainfallQuality(),
                r.getTempMaxC(), r.getTempMaxSource(), r.getTempMaxQuality(),
                r.getEt0Mm(), r.getEt0Source(), r.getEt0Quality(),
                r.getSoilMoistureMm(), r.getSoilMoistureSource(), r.getSoilMoistureQuality(),
                r.getTempMinC(), r.getTempMinSource(), r.getTempMinQuality(),
                r.getRhMeanPct(), r.getRhMeanSource(), r.getRhMeanQuality(),
                r.getEt0ForecastMm(), r.getEt0ForecastSource(), r.getEt0ForecastQuality());
    }

    @GetMapping("/farms/{farmId}/irrigation-plans")
    public ResponseEntity<?> irrigationPlans(Authentication auth, @PathVariable UUID farmId,
                                             @RequestParam(defaultValue = "false") boolean upcoming,
                                             @RequestParam(required = false) String status,
                                             @RequestParam(required = false) Integer limit,
                                             @RequestParam(required = false) Integer offset,
                                             @RequestParam(defaultValue = "false") boolean paged) {
        requireScope(auth, farmId, Role.FIELD_OPERATOR, "water");
        var page = inputs.plansPage(farmId, upcoming, status,
                limit == null ? com.bumi.agropastura.dto.PageResponse.MAX_LIMIT : limit,
                offset == null ? 0 : offset);
        return com.bumi.agropastura.dto.PageResponse.respond(page, paged);
    }

    @GetMapping("/farms/{farmId}/irrigation-events")
    public List<IrrigationEventDto> irrigationEvents(Authentication auth, @PathVariable UUID farmId) {
        requireScope(auth, farmId, Role.FIELD_OPERATOR, "water");
        return inputs.events(farmId);
    }

    @GetMapping("/farms/{farmId}/snapshots/{id}")
    public SnapshotDto snapshot(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        requireScopeOrSpecialist(auth, farmId, Role.FIELD_OPERATOR, AGRONOMIST_ONLY, "water", "crop");
        WaterBalanceSnapshot s = queries.snapshot(id);
        if (!farmId.equals(s.getFarmId())) throw new AccessDeniedException("access denied");
        return RunService.toDto(s);
    }

    @GetMapping("/farms/{farmId}/unconfirmed-modules")
    public List<String> unconfirmedModules(Authentication auth, @PathVariable UUID farmId) {
        guard.requireRoleOrSpecialist(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, BOTH_SPECIALISTS);
        return unconfirmedValues.modulesToday(farmId);
    }

    @GetMapping("/farms/{farmId}/calculations/runs/{runId}")
    public RunDetailDto runDetail(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID runId) {
        UUID user = requireScopeOrSpecialist(auth, farmId, Role.FIELD_OPERATOR, AGRONOMIST_ONLY, "water", "crop");
        RunDetailDto detail = queries.runDetail(farmId, runId);
        String moduleKey = detail.moduleKey();
        if (moduleKey != null && moduleKey.startsWith("harvest.")) {
            guard.require(user, farmId, Role.SUPERVISOR);
        }
        if (moduleKey != null && isCostModule(moduleKey)) {
            guard.require(user, farmId, Role.MANAGER);
            UUID orgId = guard.accessibleFarms(user).stream()
                    .filter(f -> farmId.equals(f.getId()))
                    .map(Farm::getOrganizationId)
                    .findFirst()
                    .orElseThrow(() -> new AccessDeniedException("access denied"));
            moduleConfigs.requireEnabled(orgId, "ag_business");
        }
        return detail;
    }

    private static boolean isCostModule(String moduleKey) {
        return moduleKey.startsWith("costing.")
                || moduleKey.startsWith("finance.")
                || moduleKey.contains("cost")
                || moduleKey.equals("biogas.valuation@1");
    }

    @GetMapping("/farms/{farmId}/alerts")
    public ResponseEntity<?> alerts(Authentication auth, @PathVariable UUID farmId,
                                    @RequestParam(required = false) UUID zoneId,
                                    @RequestParam(defaultValue = "false") boolean includeResolved,
                                    @RequestParam(required = false) OffsetDateTime updatedSince,
                                    @RequestParam(required = false) String status,
                                    @RequestParam(required = false) String severity,
                                    @RequestParam(required = false) String q,
                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                    @RequestParam(defaultValue = "200") int limit,
                                    @RequestParam(defaultValue = "0") int offset,
                                    @RequestParam(defaultValue = "false") boolean paged) {
        UUID user = FarmAccessGuard.userId(auth);
        Role role = guard.requireScope(user, farmId, Role.FIELD_OPERATOR, "field_ops");
        if (zoneId != null) guard.requireZoneInFarm(user, farmId, zoneId, Role.FIELD_OPERATOR);
        var page = alertService.listPage(List.of(farmId),
                new AlertService.AlertFilter(zoneId, includeResolved, updatedSince,
                        role.atLeast(Role.SUPERVISOR), status, severity, from, to, limit, offset, q));
        return com.bumi.agropastura.dto.PageResponse.respond(page, paged);
    }

    @GetMapping("/farms/{farmId}/alerts/{id}/transitions")
    public List<AlertTransitionDto> alertTransitions(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.FIELD_OPERATOR, "field_ops");
        AnomalyAlert a = alertService.get(id);
        if (!farmId.equals(a.getFarmId())) throw new AccessDeniedException("access denied");
        if (a.getCode() != null && a.getCode().startsWith("HARVEST_")) {
            guard.require(user, farmId, Role.SUPERVISOR);
        }
        return alertService.transitions(id).stream()
                .map(t -> new AlertTransitionDto(t.getId(), t.getAlertId(), t.getFromStatus(), t.getToStatus(),
                        t.getActorUserId(), t.getReason(), t.getCreatedAt()))
                .toList();
    }

    // ---------------------------------------------------------------- actual state (inputs)

    @PostMapping("/farms/{farmId}/readings")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto saveReading(Authentication auth, @PathVariable UUID farmId,
                             @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                             @Valid @RequestBody ReadingRequest r) {
        UUID user = requireScope(auth, farmId, Role.FIELD_OPERATOR, "water");
        var zone = guard.requireZoneInFarm(user, farmId, r.zoneId(), Role.FIELD_OPERATOR);
        return idempotency.execute(farmId, user, "POST /readings", idempotencyKey, r, 201,
                () -> new IdDto(inputs.saveReading(zone, r, user)), IdDto.class);
    }

    @PostMapping("/farms/{farmId}/irrigation-events")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto saveEvent(Authentication auth, @PathVariable UUID farmId,
                           @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                           @Valid @RequestBody IrrigationEventRequest r) {
        UUID user = requireScope(auth, farmId, Role.FIELD_OPERATOR, "water");
        var zone = guard.requireZoneInFarm(user, farmId, r.zoneId(), Role.FIELD_OPERATOR);
        return idempotency.execute(farmId, user, "POST /irrigation-events", idempotencyKey, r, 201,
                () -> new IdDto(inputs.saveEvent(zone, r, user)), IdDto.class);
    }

    @PostMapping("/farms/{farmId}/irrigation-plans")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto savePlan(Authentication auth, @PathVariable UUID farmId,
                          @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                          @Valid @RequestBody IrrigationPlanRequest r) {
        UUID user = FarmAccessGuard.userId(auth);
        Role role = guard.requireScope(user, farmId, Role.FIELD_OPERATOR, "water");
        var zone = guard.requireZoneInFarm(user, farmId, r.zoneId(), Role.FIELD_OPERATOR);
        return idempotency.execute(farmId, user, "POST /irrigation-plans", idempotencyKey, r, 201,
                () -> new IdDto(inputs.savePlan(zone, r, user, !role.atLeast(Role.SUPERVISOR))), IdDto.class);
    }

    @PostMapping("/farms/{farmId}/irrigation-plans/{planId}/approve")
    public IdDto approvePlan(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID planId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.SUPERVISOR, "water");
        inputs.approvePlan(farmId, planId, user);
        return new IdDto(planId);
    }

    /** planned -> cancelled, once: a second request gets 409. The plan row stays. */
    @PostMapping("/farms/{farmId}/irrigation-plans/{planId}/cancel")
    public IdDto cancelPlan(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID planId,
                            @Valid @RequestBody(required = false) IrrigationPlanCancelRequest body) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.SUPERVISOR, "water");
        inputs.cancelPlan(farmId, planId, body == null ? null : body.reason(), user);
        return new IdDto(planId);
    }

    /** suggested | pending_approval -> rejected, once: a second request gets 409. Reason is required. */
    @PostMapping("/farms/{farmId}/irrigation-plans/{planId}/reject")
    public IdDto rejectPlan(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID planId,
                            @Valid @RequestBody IrrigationPlanRejectRequest body) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.SUPERVISOR, "water");
        inputs.rejectPlan(farmId, planId, body.reason(), user);
        return new IdDto(planId);
    }

    /** Atomically marks the plan superseded and inserts a new approved 'planned' replacement row. */
    @PostMapping("/farms/{farmId}/irrigation-plans/{planId}/replace")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto replacePlan(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID planId,
                             @Valid @RequestBody IrrigationPlanReplaceRequest body) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.SUPERVISOR, "water");
        return new IdDto(inputs.replacePlan(farmId, planId, body, user));
    }

    @PostMapping("/farms/{farmId}/storage-baselines")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto saveBaseline(Authentication auth, @PathVariable UUID farmId,
                              @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                              @Valid @RequestBody StorageBaselineRequest r) {
        UUID user = requireScope(auth, farmId, Role.SUPERVISOR, "water");
        var zone = guard.requireZoneInFarm(user, farmId, r.zoneId(), Role.SUPERVISOR);
        return idempotency.execute(farmId, user, "POST /storage-baselines", idempotencyKey, r, 201,
                () -> new IdDto(inputs.saveBaseline(zone, r, user)), IdDto.class);
    }

    // ---------------------------------------------------------------- calculated state

    /** Idempotency-Key is mandatory: a retry with the same key replays the original outcome. */
    @PostMapping("/farms/{farmId}/runs")
    public RunResultDto run(Authentication auth, @PathVariable UUID farmId,
                            @RequestHeader("Idempotency-Key") String idempotencyKey,
                            @Valid @RequestBody RunRequest r) {
        if (idempotencyKey.isBlank() || idempotencyKey.length() > 128)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key must be 1..128 chars");
        UUID user = requireScope(auth, farmId, Role.SUPERVISOR, "water");
        return runs.run(guard.requireZoneInFarm(user, farmId, r.zoneId(), Role.SUPERVISOR), r.date(), idempotencyKey, user);
    }

    @PostMapping("/farms/{farmId}/alerts/{id}/acknowledge")
    public AnomalyAlertDto acknowledge(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                       @RequestBody(required = false) AlertActionRequest body) {
        return act(auth, farmId, id, "ACKNOWLEDGED", body);
    }

    @PostMapping("/farms/{farmId}/alerts/{id}/resolve")
    public AnomalyAlertDto resolve(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                   @RequestHeader(value = "X-Client-Platform", required = false) String clientPlatform,
                                   @RequestBody(required = false) AlertActionRequest body) {
        if ("mobile".equalsIgnoreCase(clientPlatform) && (body == null || body.reason() == null || body.reason().isBlank())) {
            throw new IllegalArgumentException("reason is required to resolve an alert from mobile");
        }
        return act(auth, farmId, id, "RESOLVED", body);
    }

    private AnomalyAlertDto act(Authentication auth, UUID farmId, UUID id, String target, AlertActionRequest body) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.SUPERVISOR, "field_ops");
        AnomalyAlert a = alertService.get(id);
        if (!farmId.equals(a.getFarmId())) throw new AccessDeniedException("access denied");
        String reason = body == null ? null : body.reason();
        if ("RESOLVED".equals(target) && a.getCode() != null && a.getCode().startsWith("HARVEST_")) {
            return harvestReview.resolve(a, user, reason);
        }
        return alertService.transition(id, target, user, reason);
    }

    @PostMapping("/farms/{farmId}/zone-attributes")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto addZoneAttribute(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody ZoneAttributeRequest r) {
        UUID user = requireScope(auth, farmId, Role.MANAGER, "water");
        return new IdDto(zoneAttributes.add(guard.requireZoneInFarm(user, farmId, r.zoneId(), Role.MANAGER), r, user));
    }

    @GetMapping("/farms/{farmId}/zones/{zoneId}/attributes")
    public List<ZoneAttributeDto> zoneAttributeVersions(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID zoneId) {
        UUID user = requireScope(auth, farmId, Role.FIELD_OPERATOR, "water");
        guard.requireZoneInFarm(user, farmId, zoneId, Role.FIELD_OPERATOR);
        return zoneAttributes.list(zoneId);
    }

    @PostMapping("/farms/{farmId}/irrigation-line-attributes")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto addLineAttribute(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody LineAttributeRequest r) {
        UUID user = requireScope(auth, farmId, Role.MANAGER, "water");
        return new IdDto(lineAttributes.add(farmId, r, user));
    }

    @GetMapping("/farms/{farmId}/irrigation-lines/{lineId}/attributes")
    public List<LineAttributeDto> lineAttributeVersions(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID lineId) {
        requireScope(auth, farmId, Role.FIELD_OPERATOR, "water");
        return lineAttributes.list(farmId, lineId);
    }

    /** Records for the capacity check: supplies, their limit and the rated power of what hangs on them. No control. */
    @GetMapping("/farms/{farmId}/power-supplies")
    public List<PowerSupplyDto> powerSupplies(Authentication auth, @PathVariable UUID farmId) {
        requireScope(auth, farmId, Role.FIELD_OPERATOR, "water");
        return powerSupplies.list(farmId);
    }

    @PostMapping("/farms/{farmId}/power-supplies")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto addPowerSupply(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody PowerSupplyRequest r) {
        UUID user = requireScope(auth, farmId, Role.MANAGER, "water");
        return new IdDto(powerSupplies.create(farmId, r, user));
    }

    @PostMapping("/farms/{farmId}/power-supplies/{supplyId}/limits")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto addPowerLimit(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID supplyId,
                               @Valid @RequestBody PowerLimitRequest r) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.MANAGER, "water");
        return new IdDto(powerSupplies.addLimit(farmId, supplyId, r, user));
    }

    @PostMapping("/farms/{farmId}/power-supplies/{supplyId}/loads")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto addPowerLoad(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID supplyId,
                              @Valid @RequestBody PowerLoadRequest r) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.MANAGER, "water");
        return new IdDto(powerSupplies.addLoad(farmId, supplyId, r, user));
    }

    @PostMapping("/farms/{farmId}/location")
    public void setFarmLocation(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody FarmLocationRequest r) {
        requireScope(auth, farmId, Role.MANAGER, "map");
        zoneAttributes.updateLocation(farmId, r);
    }

    @PutMapping("/farms/{farmId}/settings")
    public FarmDto updateFarmSettings(Authentication auth, @PathVariable UUID farmId,
                                      @Valid @RequestBody FarmSettingsRequest r) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.MANAGER);
        Farm f = zoneAttributes.updateSettings(farmId, r);
        return new FarmDto(f.getId(), f.getOrganizationId(), f.getCode(), f.getName(), f.getTimezone(),
                guard.effectiveRole(user, f.getId()).map(Role::db).orElse("field_operator"),
                f.getLatitude(), f.getLongitude(), f.getElevationM(), f.getUtmSrid(), f.getProvinceCode());
    }
}
