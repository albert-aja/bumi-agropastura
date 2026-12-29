package com.bumi.agropastura.company;

import com.bumi.agropastura.company.DigestDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Org-scoped scheduled advisory CSV/PDF email digest API (manager+ only). */
@RestController
@RequestMapping("/api/v1/organizations/{organizationId}/digest-schedules")
@RequiredArgsConstructor
public class OrgDigestController {

    private final OrgDigestService service;

    @GetMapping
    public List<DigestScheduleDto> list(Authentication auth, @PathVariable UUID organizationId) {
        return service.list(FarmAccessGuard.userId(auth), organizationId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DigestScheduleDto create(Authentication auth,
                                    @PathVariable UUID organizationId,
                                    @Valid @RequestBody CreateDigestScheduleRequest req) {
        return service.create(FarmAccessGuard.userId(auth), organizationId, req);
    }

    @PatchMapping("/{scheduleId}")
    public DigestScheduleDto update(Authentication auth,
                                    @PathVariable UUID organizationId,
                                    @PathVariable UUID scheduleId,
                                    @Valid @RequestBody UpdateDigestScheduleRequest req) {
        return service.update(FarmAccessGuard.userId(auth), organizationId, scheduleId, req);
    }

    @DeleteMapping("/{scheduleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Authentication auth,
                       @PathVariable UUID organizationId,
                       @PathVariable UUID scheduleId) {
        service.delete(FarmAccessGuard.userId(auth), organizationId, scheduleId);
    }

    @GetMapping("/{scheduleId}/deliveries")
    public List<DigestDeliveryDto> deliveries(Authentication auth,
                                              @PathVariable UUID organizationId,
                                              @PathVariable UUID scheduleId) {
        return service.deliveries(FarmAccessGuard.userId(auth), organizationId, scheduleId);
    }

    @PostMapping("/{scheduleId}/run-now")
    public DigestDeliveryDto runNow(Authentication auth,
                                    @PathVariable UUID organizationId,
                                    @PathVariable UUID scheduleId) {
        return service.runNow(FarmAccessGuard.userId(auth), organizationId, scheduleId);
    }
}
