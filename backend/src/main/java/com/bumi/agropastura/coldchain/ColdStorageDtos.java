package com.bumi.agropastura.coldchain;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** DTOs for cold rooms, specs, rates, energy logs, heat load, MKT storage, and mass-day unit cost (Slice 4B). */
public final class ColdStorageDtos {

    private ColdStorageDtos() {}

    public record ColdRoomSummaryDto(UUID id, String code, String name, int activeLotCount,
                                     BigDecimal totalBalanceKg, boolean hasSpec, boolean hasPlaceholderSpec) {}

    public record SurfaceSpecDto(String surface, @PositiveOrZero double uWM2K, @PositiveOrZero double areaM2) {}

    public record DefrostWindowDto(@NotNull String startTime, @Positive int durationMin) {}

    public record ColdRoomSpecDto(UUID id, UUID coldRoomId, int version, LocalDate effectiveFrom,
                                  BigDecimal volumeM3, List<SurfaceSpecDto> surfaces,
                                  BigDecimal designTempC, BigDecimal designRhPct,
                                  BigDecimal installedCapacityW, BigDecimal compressorRunTimeH,
                                  BigDecimal achPerDay, BigDecimal equipLoadW, BigDecimal pulldownHours,
                                  List<DefrostWindowDto> defrostWindows, BigDecimal defrostHeatKwhDay,
                                  boolean placeholder, String notes) {}

    public record ColdRoomSpecCreateRequest(
            @NotNull LocalDate effectiveFrom,
            @NotNull @Positive BigDecimal volumeM3,
            List<SurfaceSpecDto> surfaces,
            @NotNull @DecimalMin("-40") @DecimalMax("40") BigDecimal designTempC,
            @DecimalMin("0") @DecimalMax("100") BigDecimal designRhPct,
            @Positive BigDecimal installedCapacityW,
            @DecimalMin("1") @DecimalMax("24") BigDecimal compressorRunTimeH,
            @PositiveOrZero BigDecimal achPerDay,
            @PositiveOrZero BigDecimal equipLoadW,
            @DecimalMin(value = "0", inclusive = false) @DecimalMax("168") BigDecimal pulldownHours,
            List<DefrostWindowDto> defrostWindows,
            @PositiveOrZero BigDecimal defrostHeatKwhDay,
            @Size(max = 1000) String notes) {}

    public record ColdRoomRateDto(UUID id, UUID coldRoomId, int version, LocalDate effectiveFrom,
                                  BigDecimal tariffPerKwh, BigDecimal maintenancePerDay,
                                  BigDecimal laborPerDay, String currency,
                                  boolean placeholder, String notes) {}

    public record ColdRoomRateCreateRequest(
            @NotNull LocalDate effectiveFrom,
            @PositiveOrZero BigDecimal tariffPerKwh,
            @PositiveOrZero BigDecimal maintenancePerDay,
            @PositiveOrZero BigDecimal laborPerDay,
            @Size(min = 3, max = 3) String currency,
            @Size(max = 1000) String notes) {}

    public record ColdRoomEnergyLogDto(UUID id, UUID coldRoomId, LocalDate logDate,
                                       BigDecimal kwh, String source, String notes) {}

    public record ColdRoomEnergyLogCreateRequest(
            @NotNull UUID id,
            @NotNull LocalDate logDate,
            @NotNull @PositiveOrZero BigDecimal kwh,
            @Pattern(regexp = "manual|meter_photo|utility_bill") String source,
            @Size(max = 500) String notes) {}

    public record HeatLoadAnalysisDto(UUID coldRoomId, LocalDate calcDate, UUID runId,
                                      BigDecimal qTransW, BigDecimal qInfW, BigDecimal qEquipW,
                                      BigDecimal qProductDayKwh, BigDecimal qProductPeakW,
                                      BigDecimal qDefrostKwh, BigDecimal qDailyKwh,
                                      BigDecimal requiredCapacityW, BigDecimal peakPulldownW,
                                      BigDecimal installedCapacityW,
                                      BigDecimal dailyUtilizationPct, BigDecimal peakUtilizationPct,
                                      BigDecimal ambientEnthalpyKjKg, BigDecimal roomEnthalpyKjKg,
                                      List<String> flags, boolean incomplete, List<String> missing,
                                      boolean placeholder) {}

    public record LotShrinkPostingDto(UUID lotId, BigDecimal shrinkKg, long holdDays, boolean agingWarn) {}

    public record ColdStorageAnalysisDto(UUID coldRoomId, LocalDate calcDate, UUID runId,
                                         BigDecimal mktC, BigDecimal tempMinObservedC,
                                         BigDecimal tempMaxObservedC, BigDecimal rhMeanPct,
                                         BigDecimal doorOpenTotalMin,
                                         int defrostExcursionHours, int nonDefrostExcursionHours,
                                         BigDecimal totalShrinkKg,
                                         List<LotShrinkPostingDto> shrinkPostings,
                                         List<String> flags, boolean incomplete, List<String> missing) {}

    public record LotCostAllocationDto(UUID lotId, BigDecimal openingMassKg,
                                       BigDecimal massSharePct, BigDecimal allocatedCost,
                                       BigDecimal costPerKgDay) {}

    public record ColdUnitCostAnalysisDto(UUID coldRoomId, LocalDate calcDate, UUID runId,
                                          BigDecimal energyCost, BigDecimal maintenanceCost,
                                          BigDecimal laborCost, BigDecimal totalDailyCost,
                                          BigDecimal totalMassKg, BigDecimal avgCostPerKgDay,
                                          String currency,
                                          List<LotCostAllocationDto> lotAllocations,
                                          List<String> flags, boolean incomplete, List<String> missing) {}
}
