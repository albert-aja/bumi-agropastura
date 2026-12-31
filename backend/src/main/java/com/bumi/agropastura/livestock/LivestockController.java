package com.bumi.agropastura.livestock;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.livestock.LivestockDtos.*;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Livestock (H2 / D3). Reads and writes need the livestock scope. Daily field
 * Herds themselves are created and listed through {@code /animal-groups}. Daily field
 * work is field operator; registry, plans, sales, culls and corrections are supervisor.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class LivestockController {

    private static final String LIVESTOCK = "livestock";
    private static final Set<String> SUPERVISOR_EVENTS = Set.of("purchase", "sale", "cull", "adjustment");

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final LivestockService livestock;
    private final LivestockCurvesService curves;
    private final HerdProfileService profiles;
    private final IdempotencyService idempotency;

    private record Caller(UUID user, UUID organizationId) {
    }

    private Caller reader(Authentication auth, UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireRoleOrSpecialist(user, farmId, Role.FIELD_OPERATOR, Set.of(Role.VET), LIVESTOCK);
        return caller(user, farmId);
    }

    private Caller writer(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, min, LIVESTOCK);
        return caller(user, farmId);
    }

    private Caller caller(UUID user, UUID farmId) {
        Farm farm = farms.selectById(farmId);
        modules.requireEnabled(farm.getOrganizationId(), LIVESTOCK);
        return new Caller(user, farm.getOrganizationId());
    }

    // ------------------------------------------------------------------ registry

    @PostMapping("/farms/{farmId}/livestock/animals")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto registerAnimal(Authentication auth, @PathVariable UUID farmId,
                                @Valid @RequestBody AnimalRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return new IdDto(livestock.registerAnimal(farmId, c.organizationId(), c.user(), r));
    }

    @GetMapping("/farms/{farmId}/livestock/animals")
    public org.springframework.http.ResponseEntity<?> animals(
            Authentication auth, @PathVariable UUID farmId,
            @RequestParam(required = false) UUID groupId,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) Integer offset,
            @RequestParam(defaultValue = "false") boolean paged) {
        reader(auth, farmId);
        var page = livestock.animalsPage(farmId, groupId,
                limit == null ? com.bumi.agropastura.dto.PageResponse.MAX_LIMIT : limit,
                offset == null ? 0 : offset);
        return com.bumi.agropastura.dto.PageResponse.respond(page, paged);
    }

    @GetMapping("/farms/{farmId}/livestock/blocks")
    public List<BlockDto> blocks(Authentication auth, @PathVariable UUID farmId) {
        reader(auth, farmId);
        return livestock.blocks(farmId);
    }

    // ------------------------------------------------------------------ herd profiles

    @GetMapping("/farms/{farmId}/livestock/profiles")
    public List<HerdProfileService.ProfileOptionDto> profiles(Authentication auth, @PathVariable UUID farmId) {
        Caller c = reader(auth, farmId);
        return profiles.availableProfiles(c.organizationId());
    }

    @GetMapping("/farms/{farmId}/livestock/groups/{groupId}/profile")
    public List<HerdProfileService.HerdProfileAssignmentDto> groupProfile(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID groupId) {
        reader(auth, farmId);
        return profiles.history(farmId, groupId);
    }

    @PostMapping("/farms/{farmId}/livestock/groups/{groupId}/profile")
    @ResponseStatus(HttpStatus.CREATED)
    public HerdProfileService.HerdProfileAssignmentDto assignGroupProfile(
            Authentication auth, @PathVariable UUID farmId, @PathVariable UUID groupId,
            @Valid @RequestBody HerdProfileService.AssignProfileRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return profiles.assign(farmId, c.organizationId(), c.user(), groupId, r);
    }

    // ------------------------------------------------------------------ head count

    @PostMapping("/farms/{farmId}/livestock/head-events")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto headEvent(Authentication auth, @PathVariable UUID farmId,
                           @RequestHeader(value = "Idempotency-Key", required = false) String key,
                           @Valid @RequestBody HeadEventRequest r) {
        // a death is reported from the field; unknown types are refused by the service
        Role min = SUPERVISOR_EVENTS.contains(r.eventType()) ? Role.SUPERVISOR : Role.FIELD_OPERATOR;
        Caller c = writer(auth, farmId, min);
        return livestock.headEvent(farmId, c.user(), r, key);
    }

    @PostMapping("/farms/{farmId}/livestock/movements")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto move(Authentication auth, @PathVariable UUID farmId,
                      @RequestHeader(value = "Idempotency-Key", required = false) String key,
                      @Valid @RequestBody MovementRequest r) {
        Caller c = writer(auth, farmId, Role.FIELD_OPERATOR);
        return livestock.move(farmId, c.user(), r, key);
    }

    // ------------------------------------------------------------------ breeding

    @PostMapping("/farms/{farmId}/livestock/matings")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto mate(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody MatingRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return new IdDto(livestock.mate(farmId, c.user(), r));
    }

    @GetMapping("/farms/{farmId}/livestock/matings")
    public List<MatingDto> matings(Authentication auth, @PathVariable UUID farmId) {
        reader(auth, farmId);
        return livestock.matings(farmId);
    }

    @PostMapping("/farms/{farmId}/livestock/matings/{matingId}/link-birth")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto linkMatingBirth(Authentication auth, @PathVariable UUID farmId,
                                 @PathVariable UUID matingId,
                                 @Valid @RequestBody MatingBirthLinkRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return new IdDto(livestock.linkMatingBirth(farmId, c.user(), matingId, r.birthEventId()));
    }

    /** Supervisors and vets only; field operators see the resulting badges. */
    @PostMapping("/farms/{farmId}/livestock/pregnancy-checks")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto checkPregnancy(Authentication auth, @PathVariable UUID farmId,
                                @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                @Valid @RequestBody PregnancyCheckRequest r) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireRoleOrSpecialist(user, farmId, Role.SUPERVISOR, Set.of(Role.VET), LIVESTOCK);
        caller(user, farmId);
        return livestock.checkPregnancy(farmId, user, r, key);
    }

    @GetMapping("/farms/{farmId}/livestock/breeding-calendar")
    public List<BreedingEventDto> breedingCalendar(Authentication auth, @PathVariable UUID farmId) {
        reader(auth, farmId);
        return livestock.breedingCalendar(farmId);
    }

    @PostMapping("/farms/{farmId}/livestock/births")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto birth(Authentication auth, @PathVariable UUID farmId,
                       @RequestHeader(value = "Idempotency-Key", required = false) String key,
                       @Valid @RequestBody BirthRequest r) {
        Caller c = writer(auth, farmId, Role.FIELD_OPERATOR);
        return livestock.birth(farmId, c.organizationId(), c.user(), r, key);
    }

    // ------------------------------------------------------------------ weighing and feed

    @PostMapping("/farms/{farmId}/livestock/weighings")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto weigh(Authentication auth, @PathVariable UUID farmId,
                       @RequestHeader(value = "Idempotency-Key", required = false) String key,
                       @Valid @RequestBody WeighingRequest r) {
        Caller c = writer(auth, farmId, Role.FIELD_OPERATOR);
        return livestock.weigh(farmId, c.user(), r, key);
    }

    @PostMapping("/farms/{farmId}/livestock/rations")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto planRation(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody RationRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return new IdDto(livestock.planRation(farmId, c.organizationId(), c.user(), r));
    }

    @GetMapping("/farms/{farmId}/livestock/groups/{groupId}/ration")
    public List<RationDto> ration(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID groupId) {
        reader(auth, farmId);
        return livestock.ration(farmId, groupId);
    }

    @PostMapping("/farms/{farmId}/livestock/feedings")
    @ResponseStatus(HttpStatus.CREATED)
    public FeedingDto feed(Authentication auth, @PathVariable UUID farmId,
                           @RequestHeader(value = "Idempotency-Key", required = false) String key,
                           @Valid @RequestBody FeedingRequest r) {
        Caller c = writer(auth, farmId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /livestock/feedings", key, r, 201,
                () -> livestock.feed(farmId, c.organizationId(), c.user(), r), FeedingDto.class);
    }

    @GetMapping("/farms/{farmId}/livestock/groups/{groupId}/performance")
    public PerformanceDto performance(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID groupId) {
        reader(auth, farmId);
        return livestock.performance(farmId, groupId);
    }

    // ------------------------------------------------------------------ grazing

    @PostMapping("/farms/{farmId}/livestock/grazing")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto enterPaddock(Authentication auth, @PathVariable UUID farmId,
                              @Valid @RequestBody GrazingRequest r) {
        Caller c = writer(auth, farmId, Role.FIELD_OPERATOR);
        return new IdDto(livestock.enterPaddock(farmId, c.user(), r));
    }

    @PostMapping("/farms/{farmId}/livestock/grazing/{id}/exit")
    public GrazingDto exitPaddock(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                  @Valid @RequestBody GrazingExitRequest r) {
        writer(auth, farmId, Role.FIELD_OPERATOR);
        return livestock.exitPaddock(farmId, id, r);
    }

    @GetMapping("/farms/{farmId}/livestock/grazing")
    public List<GrazingDto> grazing(Authentication auth, @PathVariable UUID farmId) {
        reader(auth, farmId);
        return livestock.grazing(farmId);
    }

    // ------------------------------------------------------------------ curves, sale planner & paddock rest

    @GetMapping("/farms/{farmId}/livestock/groups/{groupId}/production-curve")
    public ProductionCurveDto productionCurve(
            Authentication auth,
            @PathVariable UUID farmId,
            @PathVariable UUID groupId,
            @RequestParam(defaultValue = "milk") String product,
            @RequestParam(defaultValue = "14") int days,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        reader(auth, farmId);
        return curves.productionCurve(farmId, groupId, product, days, asOf);
    }

    @GetMapping("/farms/{farmId}/livestock/groups/{groupId}/sale-plan")
    public TargetWeightPlanDto salePlan(
            Authentication auth,
            @PathVariable UUID farmId,
            @PathVariable UUID groupId,
            @RequestParam BigDecimal targetWeightKg,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        reader(auth, farmId);
        return curves.salePlan(farmId, groupId, targetWeightKg, asOf);
    }

    @GetMapping("/farms/{farmId}/livestock/paddock-rest")
    public List<PaddockRestDto> paddockRest(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        reader(auth, farmId);
        return curves.paddockRest(farmId, asOf);
    }

    // ------------------------------------------------------------------ qurban planner

    @PostMapping("/farms/{farmId}/livestock/qurban/plans")
    @ResponseStatus(HttpStatus.CREATED)
    public QurbanPlanDto createQurbanPlan(Authentication auth, @PathVariable UUID farmId,
                                          @Valid @RequestBody QurbanPlanRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return livestock.createQurbanPlan(farmId, c.user(), r);
    }

    @GetMapping("/farms/{farmId}/livestock/qurban/plans")
    public List<QurbanPlanDto> qurbanPlans(Authentication auth, @PathVariable UUID farmId) {
        reader(auth, farmId);
        return livestock.qurbanPlans(farmId);
    }

    @PostMapping("/farms/{farmId}/livestock/qurban/reservations")
    @ResponseStatus(HttpStatus.CREATED)
    public QurbanReservationDto reserveQurbanAnimal(Authentication auth, @PathVariable UUID farmId,
                                                     @Valid @RequestBody QurbanReservationRequest r) {
        Caller c = writer(auth, farmId, Role.SUPERVISOR);
        return livestock.reserveQurbanAnimal(farmId, c.user(), r);
    }

    @PostMapping("/farms/{farmId}/livestock/qurban/reservations/{id}/cancel")
    public QurbanReservationDto cancelQurbanReservation(Authentication auth, @PathVariable UUID farmId,
                                                         @PathVariable UUID id) {
        writer(auth, farmId, Role.SUPERVISOR);
        return livestock.cancelQurbanReservation(farmId, id);
    }
}
