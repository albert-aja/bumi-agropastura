package com.bumi.agropastura.palm;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class PalmHarvestDtos {

    private PalmHarvestDtos() {
    }

    /** Optional weight/loss fields stay null when unrecorded — never coerced to 0. */
    public record PalmHarvestRequest(
            @NotNull UUID id,
            @NotNull UUID blockId,
            UUID zoneId,
            @NotNull LocalDate harvestDate,
            @NotNull @Min(0) Integer bunchCount,
            @DecimalMin("0") BigDecimal totalWeightKg,
            @Min(0) Integer unharvestedBunches,
            @Min(0) Integer uncollectedBunches,
            @DecimalMin("0") BigDecimal looseFruitLossKg,
            @Size(max = 120) String harvesterName,
            @Size(max = 2000) String note,
            @NotNull OffsetDateTime observedAt,
            UUID correctsId,
            Boolean voided,
            @Size(max = 40) String grade,
            @DecimalMin("0") BigDecimal rejectedQuantity) {
        public PalmHarvestRequest(UUID id, UUID blockId, UUID zoneId, LocalDate harvestDate, Integer bunchCount,
                                  BigDecimal totalWeightKg, Integer unharvestedBunches, Integer uncollectedBunches,
                                  BigDecimal looseFruitLossKg, String harvesterName, String note,
                                  OffsetDateTime observedAt, UUID correctsId, Boolean voided) {
            this(id, blockId, zoneId, harvestDate, bunchCount, totalWeightKg, unharvestedBunches,
                    uncollectedBunches, looseFruitLossKg, harvesterName, note, observedAt, correctsId, voided,
                    null, null);
        }
    }

    public record PalmBlockZoneDto(UUID id, String code, String name) {}

    public record PalmBlockProfileRequest(
            @Min(1950) @Max(2100) Integer plantingYear,
            @Min(1) @Max(60) Integer targetRotationDays,
            @Positive BigDecimal areaM2,
            @Min(1) @Max(1000000) Integer palmCount) {
    }

    public record PalmBlockDto(
            UUID id,
            UUID farmId,
            String code,
            String name,
            BigDecimal areaM2,
            BigDecimal areaHa,
            Integer plantingYear,
            Integer targetRotationDays,
            Integer palmCount,
            List<PalmBlockZoneDto> zones) {
    }

    public record PalmRainDelayRequest(OffsetDateTime at) {
    }

    public record PalmHarvestEntryDto(
            UUID id,
            UUID blockId,
            String blockCode,
            String blockName,
            UUID zoneId,
            LocalDate harvestDate,
            int bunchCount,
            BigDecimal totalWeightKg,
            BigDecimal avgBunchWeightKg,
            Integer unharvestedBunches,
            Integer uncollectedBunches,
            BigDecimal looseFruitLossKg,
            String harvesterName,
            String note,
            OffsetDateTime observedAt,
            UUID recordedBy,
            String delayReason,
            BigDecimal delayRainfallMm,
            OffsetDateTime delayedAt,
            UUID delayedBy) {
    }

    public record PalmBlockSummaryDto(
            UUID blockId,
            String blockCode,
            String blockName,
            Integer plantingYear,
            Integer targetRotationDays,
            BigDecimal areaM2,
            BigDecimal areaHa,
            int entryCount,
            long bunchCount,
            long weighedBunchCount,
            BigDecimal totalWeightKg,
            BigDecimal avgBunchWeightKg,
            BigDecimal yieldTonPerHa,
            Integer palmCount,
            BigDecimal palmsPerHa,
            BigDecimal kgPerPalm,
            Long unharvestedBunches,
            Long uncollectedBunches,
            Long totalBunchLosses,
            BigDecimal looseFruitLossKg,
            BigDecimal lossRatePct,
            LocalDate lastHarvestDate,
            Integer latestRotationDays,
            BigDecimal avgRotationDays,
            Integer daysSinceLastHarvest,
            boolean rotationOverdue,
            List<PalmBlockZoneDto> zones) {
    }

    public record PalmPlantingYearSummaryDto(
            Integer plantingYear,
            int blockCount,
            BigDecimal areaHa,
            long bunchCount,
            long weighedBunchCount,
            BigDecimal totalWeightKg,
            BigDecimal avgBunchWeightKg,
            BigDecimal yieldTonPerHa,
            Long totalBunchLosses,
            BigDecimal looseFruitLossKg,
            BigDecimal lossRatePct) {
    }

    public record PalmHarvestSummaryDto(
            LocalDate from,
            LocalDate to,
            LocalDate asOf,
            int entryCount,
            long totalBunches,
            long weighedBunches,
            BigDecimal totalWeightKg,
            BigDecimal avgBunchWeightKg,
            BigDecimal totalAreaHa,
            BigDecimal yieldTonPerHa,
            Long totalBunchLosses,
            BigDecimal looseFruitLossKg,
            BigDecimal lossRatePct,
            List<PalmBlockSummaryDto> blocks,
            List<PalmPlantingYearSummaryDto> byPlantingYear) {
    }
}
