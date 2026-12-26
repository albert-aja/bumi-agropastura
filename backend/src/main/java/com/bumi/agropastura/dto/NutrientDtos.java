package com.bumi.agropastura.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class NutrientDtos {

    private NutrientDtos() {}

    /**
     * Total kg applied to the zone (not per hectare); at least one of nKg, pKg, kKg above 0. {@code pkBasis} says
     * whether pKg and kKg are P and K or P2O5 and K2O, and is required when either is given.
     */
    public record NutrientApplicationRequest(
            @NotNull LocalDate appliedDate,
            @NotBlank @Size(max = 200) String productName,
            UUID inventoryItemId,
            @DecimalMin("0") @DecimalMax("1000000") BigDecimal nKg,
            @DecimalMin("0") @DecimalMax("1000000") BigDecimal pKg,
            @DecimalMin("0") @DecimalMax("1000000") BigDecimal kKg,
            @Pattern(regexp = "elemental|oxide") String pkBasis,
            @NotNull @Pattern(regexp = ApiDtos.SOURCE_RE) String source,
            @NotNull @Pattern(regexp = "measured|imported|estimated") String quality,
            @Size(max = 2000) String notes) {}

    public record NutrientApplicationDto(UUID id, UUID zoneId, LocalDate appliedDate, String productName,
                                         UUID inventoryItemId, BigDecimal nKg, BigDecimal pKg, BigDecimal kKg,
                                         String pkBasis, BigDecimal elementalNKgHa, BigDecimal elementalPKgHa,
                                         BigDecimal elementalKKgHa, String source, String quality, String notes,
                                         boolean voided, OffsetDateTime voidedAt, UUID voidedBy, String voidReason,
                                         OffsetDateTime createdAt) {}

    public record VoidRequest(@NotBlank @Size(max = 500) String reason) {}

    /**
     * The latest accepted flora.npk@1 day. Before the first one {@code date}, {@code runId} and every number are null.
     * {@code nOrgCloseKgHa} null: unknown. {@code nLeachedKgHa} null: no drainage for that day.
     * {@code activeFlags}: codes of the zone's live flora.npk alerts.
     */
    public record NutrientBalanceDto(UUID zoneId, LocalDate date, UUID runId,
                                     Double nCloseKgHa, Double pCloseKgHa, Double kCloseKgHa, Double nOrgCloseKgHa,
                                     Double actualUptakeNKgHa, Double actualUptakePKgHa, Double actualUptakeKKgHa,
                                     Double shortfallNKgHa, Double shortfallPKgHa, Double shortfallKKgHa,
                                     Double nLeachedKgHa,
                                     Double creditNKgHa, Double creditPKgHa, Double creditKKgHa,
                                     List<String> activeFlags) {}
}
