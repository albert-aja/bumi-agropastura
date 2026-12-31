package com.bumi.agropastura.plantation;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Wire DTOs for H2 Slice 6 plantation stands, palm counts, nursery batches, and replanting plans. */
public final class PlantationDtos {
    private PlantationDtos() {}

    public record StandCreateRequest(
            @NotNull UUID blockId,
            @NotBlank @Size(max = 40) String standCode,
            @NotNull @Min(1950) @Max(2100) Integer plantingYear,
            @Size(max = 120) String cropVariety,
            @Positive BigDecimal areaHa,
            @NotNull @Min(0) Integer initialPalmCount,
            @Pattern(regexp = "immature|mature|replanting|cleared") String status,
            @Size(max = 1000) String notes) {}

    public record PalmCountRequest(
            @NotNull UUID id,
            @NotNull LocalDate countedOn,
            @NotBlank @Pattern(regexp = "census|infill|mortality|cull|replant_clear") String eventType,
            @NotNull @Min(0) Integer count,
            @Size(max = 500) String reason) {}

    public record PlantationStandDto(
            UUID id,
            UUID blockId,
            String blockCode,
            String blockName,
            String standCode,
            int plantingYear,
            int ageYears,
            String ageGroup,
            String cropVariety,
            BigDecimal areaHa,
            int initialPalmCount,
            int currentPalmCount,
            BigDecimal densityPerHa,
            String status,
            String notes) {}

    public record NurseryBatchCreateRequest(
            @NotBlank @Size(max = 40) String batchCode,
            @NotBlank @Size(max = 120) String variety,
            @Size(max = 160) String seedSource,
            @NotNull LocalDate sownOn,
            LocalDate expectedReadyOn,
            @NotNull @Min(1) Integer initialSeedlings,
            @DecimalMin("0") BigDecimal unitCostIdr,
            @Size(max = 1000) String notes) {}

    public record NurseryMovementRequest(
            @NotNull UUID id,
            @NotNull LocalDate movedOn,
            @NotBlank @Pattern(regexp = "transfer_main|cull|mortality|transplant_out") String movementType,
            @Min(0) Integer quantity,
            UUID destBlockId,
            UUID destStandId,
            @Size(max = 500) String reason) {}

    public record NurseryBatchDto(
            UUID id,
            String batchCode,
            String variety,
            String seedSource,
            String stage,
            LocalDate sownOn,
            LocalDate expectedReadyOn,
            int initialSeedlings,
            int liveSeedlings,
            int culledCount,
            int transplantedCount,
            BigDecimal survivalPct,
            BigDecimal unitCostIdr,
            String currency,
            String notes) {}

    public record ReplantingPlanCreateRequest(
            @NotNull UUID blockId,
            UUID standId,
            @NotBlank @Size(max = 40) String planCode,
            @NotNull @Min(2000) @Max(2100) Integer plannedYear,
            @Positive BigDecimal areaHa,
            @NotNull @Min(1) Integer targetSeedlings,
            UUID nurseryBatchId,
            @DecimalMin("0") BigDecimal estimatedCostIdr,
            @Size(max = 1000) String notes) {}

    public record ReplantingPlanUpdateRequest(
            @Pattern(regexp = "planned|approved|in_progress|completed|cancelled") String status,
            UUID nurseryBatchId,
            @DecimalMin("0") BigDecimal estimatedCostIdr,
            @Size(max = 1000) String notes) {}

    public record ReplantingPlanDto(
            UUID id,
            UUID blockId,
            String blockCode,
            UUID standId,
            String standCode,
            String planCode,
            int plannedYear,
            BigDecimal areaHa,
            int targetSeedlings,
            UUID nurseryBatchId,
            String nurseryBatchCode,
            Integer nurseryLiveSeedlings,
            Integer seedlingShortfall,
            String status,
            BigDecimal estimatedCostIdr,
            String currency,
            String notes) {}

    public record AgeGroupBucketDto(
            String ageGroup,
            int standCount,
            BigDecimal totalAreaHa,
            int totalPalms) {}

    public record PlantationSummaryDto(
            int standCount,
            BigDecimal totalAreaHa,
            int totalPalms,
            int activeNurseryBatches,
            int liveSeedlings,
            int replantingPlanCount,
            int totalTargetSeedlings,
            BigDecimal knownEstimatedCostIdr,
            int unpricedPlanCount,
            boolean costIncomplete,
            String currency,
            List<AgeGroupBucketDto> ageGroups) {}

    public enum HarvestPlanStatus {
        OVERDUE,
        DUE_SOON,
        ON_TRACK,
        NO_HISTORY
    }

    public record HarvestPlanTotalsDto(
            int overdueCount,
            int dueSoonCount,
            int onTrackCount,
            int noHistoryCount,
            BigDecimal totalEstimatedFfbKg,
            Integer totalSuggestedCrewCount,
            Integer totalSuggestedTruckTrips) {}

    public record HarvestPlanBlockDto(
            UUID blockId,
            String blockCode,
            String blockName,
            LocalDate lastHarvestDate,
            LocalDate nextHarvestDate,
            Integer daysSinceLastHarvest,
            int targetRotationDays,
            Integer overdueDays,
            HarvestPlanStatus status,
            String yieldBasis,
            BigDecimal estimatedFfbKg,
            Integer suggestedCrewCount,
            Integer suggestedTruckTrips) {
        public HarvestPlanBlockDto(
                UUID blockId,
                String blockCode,
                String blockName,
                LocalDate lastHarvestDate,
                Integer daysSinceLastHarvest,
                int targetRotationDays,
                Integer overdueDays,
                HarvestPlanStatus status,
                String yieldBasis,
                BigDecimal estimatedFfbKg,
                Integer suggestedCrewCount,
                Integer suggestedTruckTrips) {
            this(blockId, blockCode, blockName, lastHarvestDate, null, daysSinceLastHarvest,
                    targetRotationDays, overdueDays, status, yieldBasis, estimatedFfbKg,
                    suggestedCrewCount, suggestedTruckTrips);
        }
    }

    public record HarvestPlanDto(
            LocalDate asOf,
            String configSource,
            boolean isPlaceholder,
            int defaultTargetRotationDays,
            BigDecimal kgPerHarvesterDay,
            BigDecimal truckCapacityKg,
            HarvestPlanTotalsDto totals,
            List<HarvestPlanBlockDto> blocks) {}
}
