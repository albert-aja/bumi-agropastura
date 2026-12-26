package com.bumi.agropastura.controller;

import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Turns an organization's modules on and off. Owner only, the same rule as the table's RLS. */
@RestController
@RequestMapping("/api/v1/organizations/{organizationId}/modules")
@RequiredArgsConstructor
public class OrgModuleController {

    public record ModuleToggleRequest(@NotNull Boolean enabled) {}

    private final ModuleConfigService modules;

    @PutMapping("/{moduleKey}")
    public Map<String, Boolean> set(Authentication auth, @PathVariable UUID organizationId,
                                    @PathVariable String moduleKey, @Valid @RequestBody ModuleToggleRequest req) {
        modules.setEnabled(FarmAccessGuard.userId(auth), organizationId, moduleKey, req.enabled());
        return modules.enabledModules(organizationId);
    }
}
