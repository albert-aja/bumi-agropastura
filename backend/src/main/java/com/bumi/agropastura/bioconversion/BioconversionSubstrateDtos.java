package com.bumi.agropastura.bioconversion;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** DTOs for Domain Follow-Up #4B: Phase 3 bioconversion_substrate operations. */
public final class BioconversionSubstrateDtos {

    public static final String UNIT_TYPE_RE = "tray_rack|biopod|mushroom_house|bunker";
    public static final String BATCH_STATUS_RE = "active|harvested|cancelled";
    public static final String EVENT_TYPE_RE =
            "substrate_feed|harvest_primary|harvest_byproduct|contamination_discard|close";

    private BioconversionSubstrateDtos() {}

    public record SubstrateProfileDto(
            UUID id,
            UUID organizationId,
            String source,
            String code,
            String name,
            String category,
            UUID latestVersionId,
            Integer versionNo,
            String trackingUnit,
            String harvestMode,
            String primaryOutputType,
            List<String> byproductOutputTypes,
            Integer cycleDaysEst,
            BigDecimal targetTempMinC,
            BigDecimal targetTempMaxC,
            BigDecimal targetRhMinPct,
            BigDecimal targetRhMaxPct,
            BigDecimal targetCo2MaxPpm,
            BigDecimal targetSubstrateMoistureMinPct,
            BigDecimal targetSubstrateMoistureMaxPct,
            String notes,
            boolean isPlaceholder,
            OffsetDateTime createdAt
    ) {}

    public record SubstrateUnitDto(
            UUID id,
            UUID farmId,
            String code,
            String name,
            String unitType,
            Integer capacityUnits,
            boolean active,
            OffsetDateTime createdAt
    ) {}

    public record CreateSubstrateUnitRequest(
            @NotBlank @Size(max = 60) String code,
            @NotBlank @Size(max = 160) String name,
            @NotBlank @Pattern(regexp = UNIT_TYPE_RE) String unitType,
            @Positive Integer capacityUnits
    ) {}

    public record BioconversionBatchDto(
            UUID id,
            UUID farmId,
            UUID substrateUnitId,
            String unitCode,
            String unitName,
            UUID profileVersionId,
            String profileCode,
            String profileName,
            String category,
            String trackingUnit,
            String harvestMode,
            String primaryOutputType,
            List<String> byproductOutputTypes,
            String batchCode,
            LocalDate startedOn,
            String status,
            BigDecimal substrateInputKg,
            BigDecimal totalSubstrateInputKg,
            BigDecimal primaryHarvestKg,
            BigDecimal byproductHarvestKg,
            BigDecimal conversionRatio,
            String substrateSourceNotes,
            Integer unitCount,
            String notes,
            OffsetDateTime createdAt
    ) {}

    public record CreateBioconversionBatchRequest(
            @NotNull UUID substrateUnitId,
            @NotNull UUID profileVersionId,
            @NotBlank @Size(max = 60) String batchCode,
            @NotNull LocalDate startedOn,
            @DecimalMin("0") BigDecimal substrateInputKg,
            @Size(max = 500) String substrateSourceNotes,
            @Positive Integer unitCount,
            @Size(max = 1000) String notes
    ) {}

    public record BioconversionEventDto(
            UUID id,
            UUID farmId,
            UUID batchId,
            String eventType,
            LocalDate occurredOn,
            BigDecimal quantityKg,
            String outputType,
            UUID traceLotId,
            String traceLotCode,
            UUID invItemId,
            UUID invLotId,
            boolean qaHoldApplied,
            String notes,
            UUID recordedBy,
            OffsetDateTime createdAt,
            // substrate_feed only; null for every other event and wherever the figure is not known
            String stockStatus,
            BigDecimal requestedKg,
            BigDecimal issuedKg,
            Boolean heldStockPresent
    ) {}

    public record RecordBioconversionEventRequest(
            @NotBlank @Pattern(regexp = EVENT_TYPE_RE) String eventType,
            @NotNull LocalDate occurredOn,
            @DecimalMin("0") BigDecimal quantityKg,
            @Size(max = 60) String outputType,
            UUID invItemId,
            UUID invBinId,
            LocalDate expiresOn,
            @Size(max = 1000) String notes
    ) {}

    public record SubstrateClimateReadingDto(
            UUID id,
            UUID farmId,
            UUID substrateUnitId,
            OffsetDateTime measuredAt,
            BigDecimal tempC,
            BigDecimal rhPct,
            BigDecimal co2Ppm,
            BigDecimal substrateMoisturePct,
            List<String> advisoryFlags,
            UUID recordedBy,
            OffsetDateTime createdAt
    ) {}

    public record RecordSubstrateClimateRequest(
            @NotNull OffsetDateTime measuredAt,
            BigDecimal tempC,
            @DecimalMin("0") @DecimalMax("100") BigDecimal rhPct,
            @DecimalMin("0") BigDecimal co2Ppm,
            @DecimalMin("0") @DecimalMax("100") BigDecimal substrateMoisturePct
    ) {}
}
