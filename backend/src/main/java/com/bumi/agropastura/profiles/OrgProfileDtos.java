package com.bumi.agropastura.profiles;

import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/** DTOs for org-scoped biological profile management (crop, soil, species). */
public final class OrgProfileDtos {

    private OrgProfileDtos() {}

    public record OrgProfileSummaryDto(
            UUID profileId,
            String domain,
            String code,
            String name,
            String source,
            String speciesKey,
            String purpose,
            UUID latestVersionId,
            int latestVersionNo,
            String notes,
            OffsetDateTime createdAt,
            Map<String, Object> params,
            boolean hasOrgCopy
    ) {}

    public record OrgProfileVersionDto(
            UUID versionId,
            UUID profileId,
            int versionNo,
            String notes,
            OffsetDateTime createdAt,
            Map<String, Object> params
    ) {}

    public record CopyProfileRequest(
            String name,
            String notes
    ) {}

    public record PublishProfileVersionRequest(
            @NotNull Map<String, Object> params,
            String notes
    ) {}
}
