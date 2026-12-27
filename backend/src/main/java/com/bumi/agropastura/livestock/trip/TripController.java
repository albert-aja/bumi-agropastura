package com.bumi.agropastura.livestock.trip;

import com.bumi.agropastura.livestock.trip.TripDtos.*;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Movement trips and papers under {@code /api/v1/farms/{farmId}/livestock/trips}. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/livestock/trips")
@RequiredArgsConstructor
public class TripController {

    private static final String LIVESTOCK = "livestock";

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final TripService trips;

    private UUID reader(Authentication auth, UUID farmId) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, LIVESTOCK);
        UUID orgId = farms.selectById(farmId).getOrganizationId();
        modules.requireEnabled(orgId, LIVESTOCK);
        return orgId;
    }

    private record Actor(UUID user, UUID orgId) {
    }

    private Actor supervisor(Authentication auth, UUID farmId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireScope(user, farmId, Role.SUPERVISOR, LIVESTOCK);
        UUID orgId = farms.selectById(farmId).getOrganizationId();
        modules.requireEnabled(orgId, LIVESTOCK);
        return new Actor(user, orgId);
    }

    @GetMapping
    public List<TripSummaryDto> list(Authentication auth, @PathVariable UUID farmId,
                                     @RequestParam(defaultValue = "false") boolean all) {
        reader(auth, farmId);
        return trips.list(farmId, all);
    }

    @GetMapping("/destinations")
    public List<DestinationFarmDto> destinations(Authentication auth, @PathVariable UUID farmId) {
        UUID orgId = reader(auth, farmId);
        return trips.destinations(farmId, orgId);
    }

    @GetMapping("/arriving")
    public List<TripDto> arriving(Authentication auth, @PathVariable UUID farmId) {
        UUID orgId = reader(auth, farmId);
        return trips.arriving(farmId, orgId);
    }

    @GetMapping("/{id}")
    public TripDto get(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate on) {
        reader(auth, farmId);
        return trips.get(farmId, id, on);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TripDto create(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody TripRequest r) {
        Actor a = supervisor(auth, farmId);
        return trips.create(farmId, a.orgId(), a.user(), r);
    }

    @PutMapping("/{id}")
    public TripDto update(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                          @Valid @RequestBody TripRequest r) {
        Actor a = supervisor(auth, farmId);
        return trips.update(farmId, a.orgId(), id, r);
    }

    @PostMapping("/{id}/cancel")
    public TripDto cancel(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id) {
        supervisor(auth, farmId);
        return trips.cancel(farmId, id);
    }

    @PostMapping("/{id}/papers")
    @ResponseStatus(HttpStatus.CREATED)
    public PaperDto addPaper(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                             @Valid @RequestBody PaperRequest r) {
        Actor a = supervisor(auth, farmId);
        return trips.addPaper(farmId, a.user(), id, r);
    }

    @DeleteMapping("/{id}/papers/{paperId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePaper(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                            @PathVariable UUID paperId) {
        supervisor(auth, farmId);
        trips.deletePaper(farmId, id, paperId);
    }

    @PostMapping("/{id}/leave")
    public TripDto leave(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                         @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody LeaveRequest r) {
        Actor a = supervisor(auth, farmId);
        return trips.leave(farmId, a.orgId(), a.user(), id, r, key);
    }

    @PostMapping("/{id}/close")
    public TripDto close(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                         @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CloseRequest r) {
        Actor a = supervisor(auth, farmId);
        return trips.close(farmId, a.user(), id, r, key);
    }

    @PostMapping("/{id}/came-back")
    public TripDto cameBack(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CameBackRequest r) {
        Actor a = supervisor(auth, farmId);
        return trips.cameBack(farmId, a.user(), id, r, key);
    }

    @PostMapping("/{id}/arrive")
    public TripDto arrive(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                          @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody ArriveRequest r) {
        Actor a = supervisor(auth, farmId);
        return trips.arrive(farmId, a.orgId(), a.user(), id, r, key);
    }
}
