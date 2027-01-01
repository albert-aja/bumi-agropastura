package com.bumi.agropastura.traits;

import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Read-only inspection of profile traits. Each engine keeps its own module and scope gate. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class TraitContractController {

    private static final Map<String, String> SCOPES = Map.of(
            "crop_plantation", "crop",
            "livestock", "livestock",
            "aquaculture", "aquaculture",
            "bioconversion_substrate", "bioconversion");

    private final FarmAccessGuard guard;
    private final ModuleConfigService modules;
    private final FarmMapper farms;
    private final TraitContractService service;

    @GetMapping("/farms/{farmId}/trait-profiles/{engine}")
    public List<TraitProfileDto> list(Authentication auth, @PathVariable UUID farmId, @PathVariable String engine,
                                      @RequestParam(required = false)
                                      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        String scope = SCOPES.get(engine);
        if (scope == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown engine");
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, scope);
        var farm = farms.selectById(farmId);
        modules.requireEnabled(farm.getOrganizationId(), engine);
        return service.list(engine, farm.getOrganizationId(),
                asOf != null ? asOf : LocalDate.now(ZoneId.of(farm.getTimezone())));
    }
}
