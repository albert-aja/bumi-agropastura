package com.bumi.agropastura.bioconversion;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** DTOs for Phase 3 bioconversion substrate catalog profiles and farm lots. */
public final class BioconversionDtos {

    public static final String SUBSTRATE_KIND_RE = "insect_bioconversion|mushroom_substrate|other";
    public static final String OUTPUT_KIND_RE = "larvae_protein|frass|mushroom_fresh|spent_substrate|other";
    public static final String LOT_STATUS_RE = "active|harvested|cancelled";

    private BioconversionDtos() {}

    public record BioconversionProfileDto(
            UUID profileId,
            String source,
            String code,
            String name,
            String substrateKind,
            List<String> primaryOutputs,
            boolean isActive,
            UUID latestVersionId,
            Integer latestVersionNo,
            boolean isPlaceholder,
            String notes,
            OffsetDateTime createdAt,
            boolean hasOrgOverride
    ) {}

    public record BioconversionProfileVersionDto(
            UUID versionId,
            UUID profileId,
            int version,
            LocalDate effectiveFrom,
            List<String> feedstockExamples,
            Integer cycleDaysMin,
            Integer cycleDaysMax,
            BigDecimal expectedTempMinC,
            BigDecimal expectedTempMaxC,
            BigDecimal expectedRhMinPct,
            BigDecimal expectedRhMaxPct,
            BigDecimal expectedYieldPct,
            Map<String, Object> params,
            String notes,
            boolean isPlaceholder,
            OffsetDateTime createdAt
    ) {}

    public record CreateBioconversionProfileRequest(
            @NotBlank @Size(max = 60) String code,
            @NotBlank @Size(max = 160) String name,
            @NotBlank @Pattern(regexp = SUBSTRATE_KIND_RE) String substrateKind,
            List<@Pattern(regexp = OUTPUT_KIND_RE) String> primaryOutputs,
            @Size(max = 1000) String notes
    ) {}

    public record PublishBioconversionVersionRequest(
            LocalDate effectiveFrom,
            List<String> feedstockExamples,
            @Positive Integer cycleDaysMin,
            @Positive Integer cycleDaysMax,
            BigDecimal expectedTempMinC,
            BigDecimal expectedTempMaxC,
            @DecimalMin("0") @DecimalMax("100") BigDecimal expectedRhMinPct,
            @DecimalMin("0") @DecimalMax("100") BigDecimal expectedRhMaxPct,
            @DecimalMin("0") @DecimalMax("100") BigDecimal expectedYieldPct,
            Map<String, Object> params,
            @Size(max = 1000) String notes
    ) {}

    public record BioconversionLotDto(
            UUID id,
            UUID farmId,
            String lotCode,
            UUID profileVersionId,
            String profileCode,
            String profileName,
            String substrateKind,
            LocalDate startedOn,
            LocalDate expectedHarvestOn,
            LocalDate closedOn,
            String feedstockSource,
            BigDecimal feedstockKg,
            Integer substrateUnits,
            String status,
            String notes,
            OffsetDateTime createdAt
    ) {}

    public record CreateBioconversionLotRequest(
            @NotBlank @Size(max = 60) String lotCode,
            @NotNull UUID profileVersionId,
            @NotNull LocalDate startedOn,
            LocalDate expectedHarvestOn,
            @Size(max = 200) String feedstockSource,
            @DecimalMin("0") BigDecimal feedstockKg,
            @Min(0) Integer substrateUnits,
            @Size(max = 1000) String notes
    ) {}

    public record UpdateBioconversionLotStatusRequest(
            @NotBlank @Pattern(regexp = LOT_STATUS_RE) String status,
            LocalDate closedOn,
            @Size(max = 1000) String notes
    ) {}

    public record BioconversionLotOutputDto(
            UUID id,
            UUID farmId,
            UUID lotId,
            LocalDate recordedOn,
            String outputKind,
            BigDecimal qtyKg,
            BigDecimal moisturePct,
            String note,
            UUID recordedBy,
            OffsetDateTime createdAt
    ) {}

    public record RecordBioconversionOutputRequest(
            @NotNull LocalDate recordedOn,
            @NotBlank @Pattern(regexp = OUTPUT_KIND_RE) String outputKind,
            @DecimalMin("0") BigDecimal qtyKg,
            @DecimalMin("0") @DecimalMax("100") BigDecimal moisturePct,
            @Size(max = 1000) String note
    ) {}
}
