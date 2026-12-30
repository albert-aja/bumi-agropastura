package com.bumi.agropastura.fielddrills;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** DTOs for opt-in Field Drill badge sharing and supervisor readiness overview. */
public final class FieldDrillDtos {

    private FieldDrillDtos() {}

    public record SharingRequest(@NotNull Boolean enabled) {}

    public record BadgeInput(
            @NotBlank @Pattern(regexp = "^[a-z0-9_]{1,40}$") String drillId,
            @NotNull OffsetDateTime lastPractisedAt
    ) {}

    public record BadgesRequest(@NotNull @Size(max = 50) List<@Valid BadgeInput> badges) {}

    public record DrillBadgeDto(String drillId, OffsetDateTime lastPractisedAt) {}

    public record MyDrillsDto(boolean sharing, List<DrillBadgeDto> badges) {}

    public record MemberReadinessDto(
            UUID userId,
            String displayName,
            boolean sharing,
            List<DrillBadgeDto> badges
    ) {}
}
