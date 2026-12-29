package com.bumi.agropastura.cropprotection;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/** DTOs for the versioned, org-overridable crop-protection product catalog. */
public final class CropProtectionDtos {

    private CropProtectionDtos() {
    }

    public record WaitingDaysResolution(
            int phiDays,
            Integer reiHours,
            boolean matchedCropOverride,
            boolean isPlaceholder
    ) {
    }

    public record CropProtectionProductDto(
            UUID productId,
            UUID versionId,
            String code,
            String name,
            String activeIngredient,
            String category,
            String source,
            boolean overridesGlobal,
            int versionNo,
            LocalDate effectiveFrom,
            int defaultPhiDays,
            Integer defaultReiHours,
            int phiDays,
            Integer reiHours,
            boolean matchedCropOverride,
            Map<String, Integer> cropPhiOverrides,
            boolean isPlaceholder,
            String notes,
            OffsetDateTime createdAt
    ) {
    }

    public record CreateCropProtectionProductRequest(
            @NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 200) String name,
            @NotBlank @Size(max = 200) String activeIngredient,
            @NotBlank
            @Pattern(regexp = "insecticide|fungicide|herbicide|bactericide|biological|other")
            String category,
            LocalDate effectiveFrom,
            @NotNull @Min(0) Integer defaultPhiDays,
            @Min(0) Integer defaultReiHours,
            Map<String, @Min(0) Integer> cropPhiOverrides,
            @Size(max = 2000) String notes
    ) {
    }
}
