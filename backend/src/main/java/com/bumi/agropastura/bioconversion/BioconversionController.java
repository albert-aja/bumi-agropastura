package com.bumi.agropastura.bioconversion;

import com.bumi.agropastura.bioconversion.BioconversionDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.service.IdempotencyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** REST API for Phase 3 bioconversion substrate catalog profiles and farm lots. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class BioconversionController {

    private final BioconversionService service;
    private final IdempotencyService idempotency;

    @GetMapping("/organizations/{organizationId}/bioconversion-profiles")
    public List<BioconversionProfileDto> listProfiles(Authentication auth,
                                                      @PathVariable UUID organizationId) {
        return service.listProfiles(FarmAccessGuard.userId(auth), organizationId);
    }

    @GetMapping("/organizations/{organizationId}/bioconversion-profiles/{profileId}/versions")
    public List<BioconversionProfileVersionDto> listVersions(Authentication auth,
                                                             @PathVariable UUID organizationId,
                                                             @PathVariable UUID profileId) {
        return service.listVersions(FarmAccessGuard.userId(auth), organizationId, profileId);
    }

    @PostMapping("/organizations/{organizationId}/bioconversion-profiles")
    public BioconversionProfileDto createOrgProfile(Authentication auth,
                                                    @PathVariable UUID organizationId,
                                                    @Valid @RequestBody CreateBioconversionProfileRequest req) {
        return service.createOrgProfile(FarmAccessGuard.userId(auth), organizationId, req);
    }

    @PostMapping("/organizations/{organizationId}/bioconversion-profiles/{profileId}/versions")
    public BioconversionProfileVersionDto publishVersion(Authentication auth,
                                                         @PathVariable UUID organizationId,
                                                         @PathVariable UUID profileId,
                                                         @Valid @RequestBody PublishBioconversionVersionRequest req) {
        return service.publishVersion(FarmAccessGuard.userId(auth), organizationId, profileId, req);
    }

    @GetMapping("/farms/{farmId}/bioconversion-lots")
    public List<BioconversionLotDto> listLots(Authentication auth,
                                              @PathVariable UUID farmId,
                                              @RequestParam(required = false) String status) {
        return service.listLots(FarmAccessGuard.userId(auth), farmId, status);
    }

    @PostMapping("/farms/{farmId}/bioconversion-lots")
    public BioconversionLotDto createLot(Authentication auth,
                                         @PathVariable UUID farmId,
                                         @Valid @RequestBody CreateBioconversionLotRequest req) {
        return service.createLot(FarmAccessGuard.userId(auth), farmId, req);
    }

    @PatchMapping("/farms/{farmId}/bioconversion-lots/{lotId}/status")
    public BioconversionLotDto updateLotStatus(Authentication auth,
                                               @PathVariable UUID farmId,
                                               @PathVariable UUID lotId,
                                               @Valid @RequestBody UpdateBioconversionLotStatusRequest req) {
        return service.updateLotStatus(FarmAccessGuard.userId(auth), farmId, lotId, req);
    }

    @GetMapping("/farms/{farmId}/bioconversion-lots/{lotId}/outputs")
    public List<BioconversionLotOutputDto> listOutputs(Authentication auth,
                                                       @PathVariable UUID farmId,
                                                       @PathVariable UUID lotId) {
        return service.listOutputs(FarmAccessGuard.userId(auth), farmId, lotId);
    }

    @PostMapping("/farms/{farmId}/bioconversion-lots/{lotId}/outputs")
    public BioconversionLotOutputDto recordOutput(Authentication auth,
                                                  @PathVariable UUID farmId,
                                                  @PathVariable UUID lotId,
                                                  @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                  @Valid @RequestBody RecordBioconversionOutputRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        return idempotency.executeAtomic(farmId, user, "POST /bioconversion-lots/" + lotId + "/outputs", key, req, 200,
                () -> service.recordOutput(user, farmId, lotId, req), BioconversionLotOutputDto.class);
    }
}
