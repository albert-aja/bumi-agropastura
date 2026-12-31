package com.bumi.agropastura.backuppower;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Record-only backup-power readiness DTOs. Zero actuator, switching, or start/stop fields. */
public final class BackupPowerDtos {

    private BackupPowerDtos() {
    }

    public record GeneratorSpecRequest(
            @NotNull LocalDate effectiveFrom,
            @DecimalMin(value = "0", inclusive = false) BigDecimal ratedKva,
            @DecimalMin(value = "0", inclusive = false) BigDecimal ratedKw,
            @DecimalMin(value = "0", inclusive = false) BigDecimal fuelConsumptionLPerHr,
            @DecimalMin(value = "0", inclusive = false) BigDecimal dayTankCapacityL,
            UUID fuelItemId,
            UUID fuelTankId,
            @DecimalMin(value = "0", inclusive = false) BigDecimal targetRuntimeHours,
            @Min(1) Integer drillIntervalDays,
            @Size(max = 1000) String notes) {
    }

    public record GeneratorSpecDto(
            UUID id,
            LocalDate effectiveFrom,
            BigDecimal ratedKva,
            BigDecimal ratedKw,
            BigDecimal fuelConsumptionLPerHr,
            BigDecimal dayTankCapacityL,
            UUID fuelItemId,
            String fuelItemCode,
            String fuelItemName,
            String fuelItemUomCode,
            UUID fuelTankId,
            String fuelTankCode,
            String fuelTankName,
            BigDecimal targetRuntimeHours,
            Integer drillIntervalDays,
            String notes,
            OffsetDateTime createdAt) {
    }

    public record GeneratorAssetLinkRequest(
            @NotNull UUID generatorEquipmentId,
            @NotBlank @Pattern(regexp = "cold_room|water_unit|pump") String assetType,
            @NotNull UUID assetId,
            @Pattern(regexp = "primary|secondary") String backupRole,
            @DecimalMin(value = "0", inclusive = false) BigDecimal estimatedLoadKw,
            @Min(1) @Max(99) Integer transferPriority,
            @Size(max = 500) String notes) {
    }

    public record GeneratorAssetLinkDto(
            UUID id,
            UUID generatorEquipmentId,
            String assetType,
            UUID assetId,
            String assetCode,
            String assetName,
            String assetSubtype,
            String backupRole,
            BigDecimal estimatedLoadKw,
            BigDecimal referenceLoadKw,
            BigDecimal effectiveLoadKw,
            Integer transferPriority,
            String notes,
            OffsetDateTime linkedAt) {
    }

    public record TestedAssetRef(
            @NotBlank @Pattern(regexp = "cold_room|water_unit|pump") String assetType,
            @NotNull UUID assetId,
            String code,
            String name) {
    }

    public record TransferDrillRequest(
            UUID id,
            @NotNull UUID generatorEquipmentId,
            @NotNull OffsetDateTime drillAt,
            @NotBlank @Pattern(regexp = "pass|pass_with_issues|fail") String outcome,
            @Min(0) Integer transferTimeSec,
            @Min(1) Integer durationMin,
            @DecimalMin(value = "0", inclusive = false) BigDecimal loadTestedKw,
            @DecimalMin("0") BigDecimal fuelLevelBeforeL,
            @DecimalMin("0") BigDecimal fuelLevelAfterL,
            List<@Valid TestedAssetRef> testedAssets,
            @Size(max = 2000) String issuesFound,
            @Size(max = 2000) String notes) {
    }

    public record TransferDrillDto(
            UUID id,
            UUID generatorEquipmentId,
            String generatorCode,
            String generatorName,
            OffsetDateTime drillAt,
            String outcome,
            Integer transferTimeSec,
            Integer durationMin,
            BigDecimal loadTestedKw,
            BigDecimal fuelLevelBeforeL,
            BigDecimal fuelLevelAfterL,
            List<TestedAssetRef> testedAssets,
            String issuesFound,
            String notes,
            UUID recordedBy,
            OffsetDateTime createdAt) {
    }

    public record FuelItemOptionDto(
            UUID id,
            String code,
            String name,
            String uomCode,
            boolean volumeConvertible,
            BigDecimal availableQuantity,
            BigDecimal availableLitres) {
    }

    public record FuelTankOptionDto(
            UUID id,
            String code,
            String name,
            BigDecimal capacityL,
            BigDecimal latestLevelPct,
            BigDecimal estimatedLitres,
            OffsetDateTime latestReadingAt) {
    }

    public record CriticalAssetOptionDto(
            String assetType,
            UUID assetId,
            String code,
            String name,
            String subtype,
            boolean criticalPriority,
            BigDecimal referenceLoadKw,
            boolean linked) {
    }

    public record GeneratorReadinessDto(
            UUID equipmentId,
            String code,
            String name,
            String location,
            String equipmentStatus,
            BigDecimal engineHours,
            GeneratorSpecDto currentSpec,
            String fuelSource,
            String fuelSourceIssue,
            BigDecimal inventoryFuelAvailableL,
            BigDecimal tankFuelEstimatedL,
            OffsetDateTime tankReadingAt,
            BigDecimal effectiveFuelL,
            BigDecimal standaloneRuntimeHours,
            BigDecimal sharedPoolRuntimeHours,
            int sharedFuelGeneratorCount,
            boolean sharedPoolIncomplete,
            String fuelStatus,
            List<GeneratorAssetLinkDto> linkedAssets,
            BigDecimal knownConnectedLoadKw,
            BigDecimal totalConnectedLoadKw,
            boolean loadSumIncomplete,
            BigDecimal loadUtilizationPct,
            boolean overloadWarning,
            TransferDrillDto lastDrill,
            Long daysSinceLastDrill,
            Long daysUntilDrillDue,
            String drillStatus,
            String readinessStatus) {
    }

    public record BackupPowerOverviewDto(
            LocalDate asOfDate,
            int generatorCount,
            int readyCount,
            int warningCount,
            int criticalCount,
            int retiredCount,
            int unlinkedCriticalAssetCount,
            int unlinkedTotalAssetCount,
            List<GeneratorReadinessDto> generators,
            List<CriticalAssetOptionDto> linkableAssets,
            List<FuelItemOptionDto> fuelItems,
            List<FuelTankOptionDto> fuelTanks,
            List<TransferDrillDto> recentDrills) {
    }
}
