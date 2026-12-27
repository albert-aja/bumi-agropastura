package com.bumi.agropastura.profiles;

import com.bumi.agropastura.profiles.OrgProfileDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Org-scoped biological profile editor (crop, soil, species). Aquaculture stays in AquaProfileController. */
@RestController
@RequestMapping("/api/v1/organizations/{organizationId}/profiles/{domain}")
@RequiredArgsConstructor
public class OrgProfileController {

    private final OrgProfileService profiles;

    @GetMapping
    public List<OrgProfileSummaryDto> list(Authentication auth,
                                           @PathVariable UUID organizationId,
                                           @PathVariable String domain) {
        return profiles.list(FarmAccessGuard.userId(auth), organizationId, domain);
    }

    @GetMapping("/{profileId}/versions")
    public List<OrgProfileVersionDto> versions(Authentication auth,
                                               @PathVariable UUID organizationId,
                                               @PathVariable String domain,
                                               @PathVariable UUID profileId) {
        return profiles.versions(FarmAccessGuard.userId(auth), organizationId, domain, profileId);
    }

    @PostMapping("/{profileId}/copy")
    public OrgProfileSummaryDto copy(Authentication auth,
                                     @PathVariable UUID organizationId,
                                     @PathVariable String domain,
                                     @PathVariable UUID profileId,
                                     @RequestBody(required = false) CopyProfileRequest req) {
        return profiles.copy(FarmAccessGuard.userId(auth), organizationId, domain, profileId, req);
    }

    @PostMapping("/{profileId}/versions")
    public OrgProfileVersionDto publishVersion(Authentication auth,
                                               @PathVariable UUID organizationId,
                                               @PathVariable String domain,
                                               @PathVariable UUID profileId,
                                               @Valid @RequestBody PublishProfileVersionRequest req) {
        return profiles.publishVersion(FarmAccessGuard.userId(auth), organizationId, domain, profileId, req);
    }
}
