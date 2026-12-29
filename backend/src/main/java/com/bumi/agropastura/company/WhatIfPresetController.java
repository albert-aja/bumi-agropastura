package com.bumi.agropastura.company;

import com.bumi.agropastura.company.WhatIfPresetDtos.CreateWhatIfPresetRequest;
import com.bumi.agropastura.company.WhatIfPresetDtos.WhatIfPresetDto;
import com.bumi.agropastura.security.FarmAccessGuard;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Org-scoped saved what-if scenario preset endpoints (manager+ only). */
@RestController
@RequestMapping("/api/v1/organizations/{organizationId}/analytics/whatif-presets")
@RequiredArgsConstructor
public class WhatIfPresetController {

    private final WhatIfPresetService service;

    @GetMapping
    public List<WhatIfPresetDto> list(Authentication auth, @PathVariable UUID organizationId) {
        return service.list(FarmAccessGuard.userId(auth), organizationId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public WhatIfPresetDto create(Authentication auth,
                                  @PathVariable UUID organizationId,
                                  @Valid @RequestBody CreateWhatIfPresetRequest req) {
        return service.create(FarmAccessGuard.userId(auth), organizationId, req);
    }

    @DeleteMapping("/{presetId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archive(Authentication auth,
                        @PathVariable UUID organizationId,
                        @PathVariable UUID presetId) {
        service.archive(FarmAccessGuard.userId(auth), organizationId, presetId);
    }
}
