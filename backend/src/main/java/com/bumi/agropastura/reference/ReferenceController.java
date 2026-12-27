package com.bumi.agropastura.reference;

import com.bumi.agropastura.reference.ReferenceDtos.ReferenceListsDto;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Farm-scoped read-only reference metadata (UOMs, device types, stock categories, roles, scopes). */
@RestController
@RequestMapping("/api/v1/farms/{farmId}")
@RequiredArgsConstructor
public class ReferenceController {

    private final FarmAccessGuard guard;
    private final ReferenceService references;

    @GetMapping("/reference-lists")
    public ReferenceListsDto getReferenceLists(Authentication auth, @PathVariable UUID farmId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return references.getReferenceLists();
    }
}
