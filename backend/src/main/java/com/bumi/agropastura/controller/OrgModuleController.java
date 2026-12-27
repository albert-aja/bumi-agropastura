package com.bumi.agropastura.controller;

import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.service.ModuleConfigService;
import com.bumi.agropastura.service.ModuleConfigService.OrgModuleConfigDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Reads and toggles an organization's module switches. GET: org manager+; PUT: owner only. */
@RestController
@RequestMapping("/api/v1/organizations/{organizationId}/modules")
@RequiredArgsConstructor
public class OrgModuleController {

    public record ModuleToggleRequest(@NotNull Boolean enabled) {}

    private final ModuleConfigService modules;

    @GetMapping
    public List<OrgModuleConfigDto> list(Authentication auth, @PathVariable UUID organizationId) {
        return modules.listModules(FarmAccessGuard.userId(auth), organizationId);
    }

    @PutMapping("/{moduleKey}")
    public OrgModuleConfigDto set(Authentication auth, @PathVariable UUID organizationId,
                                  @PathVariable String moduleKey, @Valid @RequestBody ModuleToggleRequest req) {
        return modules.setEnabled(FarmAccessGuard.userId(auth), organizationId, moduleKey, req.enabled());
    }
}
