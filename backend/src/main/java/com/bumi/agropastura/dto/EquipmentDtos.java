package com.bumi.agropastura.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class EquipmentDtos {

    private EquipmentDtos() {
    }

    public record EquipmentRequest(@NotBlank @Size(max = 40) String code, @NotBlank @Size(max = 100) String name,
                                   @NotBlank @Pattern(regexp = "tractor|vehicle|pump|generator|implement|facility|other")
                                   String category,
                                   @Size(max = 100) String location,
                                   @DecimalMin("0") BigDecimal initialHours) {
    }

    /** {@code status} is operational, under_repair or retired. {@code engineHours} is null for facilities. */
    public record EquipmentDto(UUID id, String code, String name, String category, String location,
                               BigDecimal engineHours, String status, BigDecimal serviceIntervalHours,
                               Integer serviceIntervalDays, OffsetDateTime serviceBaselineAt,
                               BigDecimal serviceBaselineHours) {
    }

    public record ServiceIntervalRequest(
                                         @DecimalMin(value = "0", inclusive = false)
                                         @Digits(integer = 9, fraction = 1) BigDecimal intervalHours,
                                         @Min(1) Integer intervalDays,
                                         @NotNull OffsetDateTime observedAt) {
    }

    public record LogRequest(@NotNull UUID id,
                             @NotBlank @Pattern(regexp = "hours|fuel|maintenance|breakdown|repair") String type,
                             @DecimalMin("0") BigDecimal engineHours,
                             @DecimalMin(value = "0", inclusive = false) BigDecimal fuelLitres,
                             @Size(max = 2000) String description, boolean backInService,
                             @NotNull OffsetDateTime observedAt,
                             @DecimalMin("0") BigDecimal costIdr,
                             @DecimalMin("0") BigDecimal unitFuelPriceIdr,
                             @Size(max = 120) String vendorName,
                             UUID invLedgerId) {
        public LogRequest(UUID id, String type, BigDecimal engineHours, BigDecimal fuelLitres,
                          String description, boolean backInService, OffsetDateTime observedAt) {
            this(id, type, engineHours, fuelLitres, description, backInService, observedAt,
                    null, null, null, null);
        }
    }

    public record LogDto(UUID id, String type, BigDecimal engineHours, BigDecimal fuelLitres, String description,
                         boolean backInService, OffsetDateTime observedAt,
                         BigDecimal costIdr, BigDecimal unitFuelPriceIdr, String currency,
                         String vendorName, UUID invLedgerId) {
    }

    public record EquipmentUnitCostDto(
            UUID equipmentId,
            String code,
            String name,
            String category,
            BigDecimal totalFuelLitres,
            BigDecimal hoursLogged,
            BigDecimal knownFuelCostIdr,
            BigDecimal knownMaintenanceRepairCostIdr,
            BigDecimal knownPartsCostIdr,
            BigDecimal knownTotalCostIdr,
            BigDecimal totalCostIdr,
            BigDecimal costPerHourIdr,
            int unpricedLogCount,
            int unpricedIssueCount,
            boolean incomplete) {
    }

    public record EquipmentCostSummaryDto(
            LocalDate from,
            LocalDate to,
            String currency,
            int equipmentCount,
            int incompleteCount,
            BigDecimal knownFuelCostIdr,
            BigDecimal knownRepairCostIdr,
            BigDecimal knownPartsCostIdr,
            BigDecimal knownTotalCostIdr,
            List<EquipmentUnitCostDto> units) {
    }
}
