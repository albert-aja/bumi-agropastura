package com.bumi.agropastura.horticulture;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** DTOs for short crop cycles, growing media, and append-only nutrient readings. */
public final class HorticultureDtos {
    private HorticultureDtos() {}

    public static final String MEDIUM_KIND_RE =
            "nft_solution|dwc_solution|aeroponic_mist|coco_coir|rockwool|perlite_mix|peat_mix|sand_gravel|other";
    public static final String SYSTEM_KIND_RE =
            "open_bed|raised_bed|greenhouse_soil|nft|dwc|drip_substrate|aeroponic|other";
    public static final String CYCLE_STATUS_RE =
            "planned|seeding|active|harvesting|completed|cancelled";
    public static final String RESERVOIR_ACTION_RE =
            "reading|top_up|nutrient_dose|ph_adjust|full_change";

    public record GrowingMediumDto(
            UUID profileId,
            UUID versionId,
            UUID organizationId,
            String code,
            String name,
            String mediumKind,
            int version,
            BigDecimal targetEcMin,
            BigDecimal targetEcMax,
            BigDecimal targetPhMin,
            BigDecimal targetPhMax,
            BigDecimal targetTempMinC,
            BigDecimal targetTempMaxC,
            String notes
    ) {}

    public record MediumCreateRequest(
            @NotBlank @Size(max = 40) String code,
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Pattern(regexp = MEDIUM_KIND_RE) String mediumKind,
            @DecimalMin("0") BigDecimal targetEcMin,
            @DecimalMin("0") BigDecimal targetEcMax,
            @DecimalMin("0") @DecimalMax("14") BigDecimal targetPhMin,
            @DecimalMin("0") @DecimalMax("14") BigDecimal targetPhMax,
            @DecimalMin("-5") @DecimalMax("60") BigDecimal targetTempMinC,
            @DecimalMin("-5") @DecimalMax("60") BigDecimal targetTempMaxC,
            @Size(max = 500) String notes
    ) {}

    public record HortCycleDto(
            UUID id,
            UUID farmId,
            UUID zoneId,
            String zoneCode,
            String zoneName,
            String cycleCode,
            String cropName,
            String variety,
            String systemKind,
            UUID growingMediumVersionId,
            String mediumName,
            String mediumLabel,
            LocalDate sownOn,
            LocalDate transplantedOn,
            LocalDate expectedHarvestOn,
            LocalDate harvestedOn,
            Integer plantCount,
            BigDecimal targetEcMin,
            BigDecimal targetEcMax,
            BigDecimal targetPhMin,
            BigDecimal targetPhMax,
            String status,
            BigDecimal yieldKg,
            String notes,
            Long cycleDays,
            BigDecimal latestEcMsCm,
            BigDecimal latestPh,
            OffsetDateTime latestReadingAt,
            boolean outOfRange
    ) {}

    public record HydroSolutionAdviceDto(
            UUID cycleId,
            UUID runId,
            BigDecimal ec25MsCm,
            BigDecimal targetEcMid,
            BigDecimal stockAMl,
            BigDecimal stockBMl,
            BigDecimal drainReplaceL,
            String dilutionMethod,
            String phDirection,
            Integer daysSinceFlush,
            Integer flushIntervalDays,
            java.util.List<String> flags,
            boolean incomplete,
            java.util.List<String> missing,
            boolean placeholder
    ) {}

    public record CycleCreateRequest(
            @NotNull UUID zoneId,
            @NotBlank @Size(max = 40) String cycleCode,
            @NotBlank @Size(max = 120) String cropName,
            @Size(max = 120) String variety,
            @NotBlank @Pattern(regexp = SYSTEM_KIND_RE) String systemKind,
            UUID growingMediumVersionId,
            @Size(max = 120) String mediumLabel,
            @NotNull LocalDate sownOn,
            LocalDate transplantedOn,
            LocalDate expectedHarvestOn,
            @Min(0) Integer plantCount,
            @DecimalMin("0") BigDecimal targetEcMin,
            @DecimalMin("0") BigDecimal targetEcMax,
            @DecimalMin("0") @DecimalMax("14") BigDecimal targetPhMin,
            @DecimalMin("0") @DecimalMax("14") BigDecimal targetPhMax,
            @Pattern(regexp = CYCLE_STATUS_RE) String status,
            @Size(max = 1000) String notes
    ) {}

    public record CycleUpdateRequest(
            @Pattern(regexp = CYCLE_STATUS_RE) String status,
            LocalDate transplantedOn,
            LocalDate expectedHarvestOn,
            LocalDate harvestedOn,
            @Min(0) Integer plantCount,
            @DecimalMin("0") BigDecimal yieldKg,
            @Size(max = 1000) String notes
    ) {}

    public record NutrientReadingDto(
            UUID id,
            UUID farmId,
            UUID zoneId,
            String zoneCode,
            UUID cycleId,
            String cycleCode,
            OffsetDateTime observedAt,
            BigDecimal ecMsCm,
            BigDecimal ph,
            BigDecimal waterTempC,
            BigDecimal doMgL,
            String reservoirAction,
            BigDecimal solutionVolumeL,
            String note,
            UUID correctsId,
            boolean voided,
            boolean ecOutOfRange,
            boolean phOutOfRange
    ) {}

    public record NutrientReadingRequest(
            UUID id,
            @NotNull UUID zoneId,
            UUID cycleId,
            @NotNull OffsetDateTime observedAt,
            @DecimalMin("0") BigDecimal ecMsCm,
            @DecimalMin("0") @DecimalMax("14") BigDecimal ph,
            @DecimalMin("-5") @DecimalMax("60") BigDecimal waterTempC,
            @DecimalMin("0") BigDecimal doMgL,
            @Pattern(regexp = RESERVOIR_ACTION_RE) String reservoirAction,
            @DecimalMin("0") BigDecimal solutionVolumeL,
            @Size(max = 1000) String note,
            UUID correctsId,
            Boolean voided
    ) {}

    public record HortSummaryDto(
            int activeCycles,
            int completedCycles,
            int activePlants,
            int readingsLast30d,
            int outOfRangeLast30d,
            BigDecimal totalYieldKg
    ) {}
}
