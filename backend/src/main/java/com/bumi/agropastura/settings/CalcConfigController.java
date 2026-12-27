package com.bumi.agropastura.settings;

import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.settings.CalcConfigDtos.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Organization calculation configs (append-only) and operational defaults. Org manager+ only. */
@RestController
@RequestMapping("/api/v1/organizations/{organizationId}")
@RequiredArgsConstructor
public class CalcConfigController {

    private final CalcConfigService service;

    @GetMapping("/calc-configs")
    public List<CalcConfigSummaryDto> listConfigs(Authentication auth, @PathVariable UUID organizationId) {
        return service.listConfigs(FarmAccessGuard.userId(auth), organizationId);
    }

    @PostMapping("/calc-configs/{moduleKey}")
    public CalcConfigSummaryDto publishConfig(Authentication auth,
                                              @PathVariable UUID organizationId,
                                              @PathVariable String moduleKey,
                                              @Valid @RequestBody PublishCalcConfigRequest req) {
        return service.publishConfig(FarmAccessGuard.userId(auth), organizationId, moduleKey, req);
    }

    @GetMapping("/settings")
    public OrgSettingsDto getSettings(Authentication auth, @PathVariable UUID organizationId) {
        return service.getSettings(FarmAccessGuard.userId(auth), organizationId);
    }

    @PutMapping("/settings")
    public OrgSettingsDto updateSettings(Authentication auth,
                                         @PathVariable UUID organizationId,
                                         @Valid @RequestBody UpdateOrgSettingsRequest req) {
        return service.updateSettings(FarmAccessGuard.userId(auth), organizationId, req);
    }
}
