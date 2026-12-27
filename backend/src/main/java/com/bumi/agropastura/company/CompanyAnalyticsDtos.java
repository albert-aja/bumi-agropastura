package com.bumi.agropastura.company;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * H6 Whole Company DTOs (Slices 17-20).
 * Read-only analytics & stateless what-if simulation only — NO banking, NO payment processing,
 * NO general ledger, NO equipment control. Missing costs / zero denominators stay null.
 */
public final class CompanyAnalyticsDtos {

    private CompanyAnalyticsDtos() {}

    // Slice 17: Season Comparison
    public record SeasonMetricsDto(
            LocalDate from,
            LocalDate to,
            int lotCount,
            BigDecimal yieldKg,
            BigDecimal incomeIdr,
            BigDecimal knownCostIdr,
            BigDecimal totalCostIdr,
            BigDecimal marginIdr,
            BigDecimal costPerKgIdr,
            BigDecimal marginPerKgIdr,
            boolean incomplete
    ) {}

    public record FarmSeasonComparisonDto(
            UUID farmId,
            String farmCode,
            String farmName,
            SeasonMetricsDto seasonA,
            SeasonMetricsDto seasonB,
            BigDecimal yieldDeltaPct,
            BigDecimal costDeltaPct,
            BigDecimal marginDeltaIdr
    ) {}

    public record SeasonComparisonDto(
            UUID organizationId,
            String currency,
            SeasonMetricsDto orgSeasonA,
            SeasonMetricsDto orgSeasonB,
            BigDecimal orgYieldDeltaPct,
            BigDecimal orgCostDeltaPct,
            BigDecimal orgMarginDeltaIdr,
            List<FarmSeasonComparisonDto> farms
    ) {}

    // Slice 18: What-If Planning
    public record WhatIfRequest(
            @NotNull LocalDate from,
            @NotNull LocalDate to,
            @NotNull @DecimalMin("-80") @DecimalMax("300") BigDecimal waterCostDeltaPct,
            @NotNull @DecimalMin("-80") @DecimalMax("300") BigDecimal feedCostDeltaPct,
            @NotNull @DecimalMin("-80") @DecimalMax("300") BigDecimal priceDeltaPct,
            @NotNull @DecimalMin("-80") @DecimalMax("200") BigDecimal yieldDeltaPct,
            boolean includeOrgFarms
    ) {}

    public record WhatIfResultDto(
            LocalDate from,
            LocalDate to,
            String currency,
            int farmCount,
            boolean incomplete,
            List<String> missingReasons,
            BigDecimal baselineIncomeIdr,
            BigDecimal baselineWaterCostIdr,
            BigDecimal baselineFeedCostIdr,
            BigDecimal baselineOtherCostIdr,
            BigDecimal baselineKnownCostIdr,
            BigDecimal baselineTotalCostIdr,
            BigDecimal baselineMarginIdr,
            BigDecimal projectedIncomeIdr,
            BigDecimal projectedWaterCostIdr,
            BigDecimal projectedFeedCostIdr,
            BigDecimal projectedOtherCostIdr,
            BigDecimal projectedKnownCostIdr,
            BigDecimal projectedTotalCostIdr,
            BigDecimal projectedMarginIdr,
            BigDecimal incomeDeltaIdr,
            BigDecimal knownCostDeltaIdr,
            BigDecimal marginDeltaIdr
    ) {}

    // Slice 19: Machine Failure Warning (ZERO money fields — safe for supervisors)
    public record MachineRiskItemDto(
            UUID equipmentId,
            String code,
            String name,
            String category,
            String location,
            int logCount,
            int spanDays,
            boolean sufficientHistory,
            BigDecimal latestHours,
            BigDecimal hoursInWindow,
            int breakdownCount,
            int repairCount,
            int maintenanceCount,
            boolean currentlyDown,
            BigDecimal estimatedDowntimeHours,
            Integer daysSinceLastMaintenance,
            int riskScore,
            String riskLevel,
            List<String> reasonCodes
    ) {}

    public record MachineRiskReportDto(
            UUID farmId,
            LocalDate asOf,
            int lookbackDays,
            int totalMachines,
            int highRiskCount,
            int mediumRiskCount,
            int currentlyDownCount,
            int insufficientHistoryCount,
            List<MachineRiskItemDto> machines
    ) {}

    // Slice 20: Sustainability Report
    public record FarmSustainabilityDto(
            UUID farmId,
            String farmCode,
            String farmName,
            BigDecimal outputTonnes,
            BigDecimal waterAppliedM3,
            BigDecimal purchasedNutrientKg,
            BigDecimal reusedNutrientKg,
            BigDecimal circularReuseKg,
            int circularTransferCount,
            BigDecimal waterM3PerTonne,
            BigDecimal purchasedNutrientKgPerTonne,
            BigDecimal reusedNutrientKgPerTonne,
            BigDecimal circularReuseKgPerTonne,
            BigDecimal nutrientReuseSharePct,
            boolean incomplete,
            List<String> missingNotes
    ) {}

    public record SustainabilityReportDto(
            UUID organizationId,
            LocalDate from,
            LocalDate to,
            int farmCount,
            BigDecimal totalOutputTonnes,
            BigDecimal totalWaterAppliedM3,
            BigDecimal totalPurchasedNutrientKg,
            BigDecimal totalReusedNutrientKg,
            BigDecimal totalCircularReuseKg,
            int totalCircularTransfers,
            BigDecimal orgWaterM3PerTonne,
            BigDecimal orgPurchasedNutrientKgPerTonne,
            BigDecimal orgReusedNutrientKgPerTonne,
            BigDecimal orgCircularReuseKgPerTonne,
            BigDecimal orgNutrientReuseSharePct,
            boolean incomplete,
            List<FarmSustainabilityDto> farms
    ) {}
}
