package com.bumi.agropastura.settings;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/** DTOs for organization calculation configs (append-only) and operational defaults. */
public final class CalcConfigDtos {

    private CalcConfigDtos() {}

    public record CalcConfigSummaryDto(
            String module,
            int version,
            int revision,
            UUID supersedesId,
            LocalDate effectiveFrom,
            boolean isPlaceholder,
            boolean orgOverride,
            Map<String, Object> config,
            String notes,
            OffsetDateTime createdAt
    ) {}

    public record PublishCalcConfigRequest(
            @NotNull LocalDate effectiveFrom,
            @NotNull Map<String, Object> config,
            String notes
    ) {}

    public record OrgSettingsDto(
            UUID organizationId,
            String defaultHandoffBuyerName,
            OffsetDateTime updatedAt,
            UUID updatedBy
    ) {}

    public record UpdateOrgSettingsRequest(
            String defaultHandoffBuyerName
    ) {}
}
