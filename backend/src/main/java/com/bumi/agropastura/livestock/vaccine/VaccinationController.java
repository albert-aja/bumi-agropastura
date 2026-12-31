package com.bumi.agropastura.livestock.vaccine;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.livestock.vaccine.VaccinationDtos.*;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * PMK and LSD shots. The field records them; naming an old shot, voiding and postponing are supervisor, schedules
 * are manager.
 */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/livestock")
@RequiredArgsConstructor
public class VaccinationController {

    private static final String LIVESTOCK = "livestock";
    private static final Set<Role> VET_ONLY = Set.of(Role.VET);

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final VaccinationService vaccinations;
    private final VaccineScheduleService schedules;

    private void reader(Authentication auth, UUID farmId) {
        guard.requireRoleOrSpecialist(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, VET_ONLY, LIVESTOCK);
        requireModule(farmId);
    }

    private UUID writer(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.requireRoleOrSpecialist(user, farmId, min, VET_ONLY, LIVESTOCK);
        requireModule(farmId);
        return user;
    }

    private void requireModule(UUID farmId) {
        modules.requireEnabled(farms.selectById(farmId).getOrganizationId(), LIVESTOCK);
    }

    @PostMapping("/vaccinations")
    @ResponseStatus(HttpStatus.CREATED)
    public VaccinationDto record(Authentication auth, @PathVariable UUID farmId,
                                 @Valid @RequestBody VaccinationRequest r) {
        return vaccinations.record(farmId, writer(auth, farmId, Role.FIELD_OPERATOR), r);
    }

    @GetMapping("/vaccinations")
    public List<VaccinationDto> history(Authentication auth, @PathVariable UUID farmId, @RequestParam UUID groupId) {
        reader(auth, farmId);
        return vaccinations.history(farmId, groupId);
    }

    @GetMapping("/vaccinations/unnamed")
    public List<UnnamedShotDto> unnamed(Authentication auth, @PathVariable UUID farmId) {
        reader(auth, farmId);
        return vaccinations.unnamed(farmId);
    }

    @PostMapping("/vaccinations/unnamed/{eventId}")
    @ResponseStatus(HttpStatus.CREATED)
    public VaccinationDto nameOld(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID eventId,
                                  @Valid @RequestBody DetailRequest r) {
        return vaccinations.nameOld(farmId, writer(auth, farmId, Role.SUPERVISOR), eventId, r);
    }

    @PostMapping("/vaccinations/{id}/void")
    public VaccinationDto voidShot(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID id,
                                   @Valid @RequestBody VoidRequest r) {
        return vaccinations.voidShot(farmId, writer(auth, farmId, Role.SUPERVISOR), id, r);
    }

    @PostMapping("/vaccinations/postpone")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto postpone(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody PostponeRequest r) {
        return new IdDto(vaccinations.postpone(farmId, writer(auth, farmId, Role.SUPERVISOR), r));
    }

    @GetMapping("/vaccinations/due")
    public DueListDto due(Authentication auth, @PathVariable UUID farmId) {
        reader(auth, farmId);
        return vaccinations.due(farmId);
    }

    @GetMapping("/vaccinations/demand-forecast")
    public VaccinationDemandForecastDto demandForecast(
            Authentication auth,
            @PathVariable UUID farmId,
            @RequestParam(defaultValue = "30") int days) {
        reader(auth, farmId);
        return vaccinations.demandForecast(farmId, days);
    }

    @GetMapping("/vaccine-schedules")
    public List<ScheduleDto> schedules(Authentication auth, @PathVariable UUID farmId) {
        reader(auth, farmId);
        return schedules.list(farmId);
    }

    @PostMapping("/vaccine-schedules")
    @ResponseStatus(HttpStatus.CREATED)
    public ScheduleDto saveSchedule(Authentication auth, @PathVariable UUID farmId,
                                    @Valid @RequestBody ScheduleRequest r) {
        return schedules.save(farmId, writer(auth, farmId, Role.MANAGER), r);
    }
}
