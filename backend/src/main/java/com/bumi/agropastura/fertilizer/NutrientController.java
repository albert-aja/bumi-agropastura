package com.bumi.agropastura.fertilizer;

import com.bumi.agropastura.dto.ApiDtos.IdDto;
import com.bumi.agropastura.fertilizer.FertilizerAccess.Caller;
import com.bumi.agropastura.fertilizer.FertilizerDtos.*;
import com.bumi.agropastura.security.Role;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

import static com.bumi.agropastura.fertilizer.FertilizerAccess.INVENTORY;

/** Policy, block nutrient ledger and season plans. */
@RestController
@RequestMapping("/api/v1/farms/{farmId}/fertilizer")
@RequiredArgsConstructor
public class NutrientController {

    private final FertilizerAccess access;
    private final FertilizerPolicyService policies;

    @GetMapping("/policy")
    public PolicyOverview policy(Authentication auth, @PathVariable UUID farmId) {
        return policies.overview(access.reader(auth, farmId).organizationId());
    }

    @PostMapping("/policy")
    @ResponseStatus(HttpStatus.CREATED)
    public IdDto createPolicy(Authentication auth, @PathVariable UUID farmId, @Valid @RequestBody PolicyRequest r) {
        Caller c = access.writer(auth, farmId, Role.MANAGER, INVENTORY);
        return new IdDto(policies.create(c.organizationId(), r, c.user()));
    }
}
