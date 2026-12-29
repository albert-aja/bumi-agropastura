package com.bumi.agropastura.fertilizer;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class FertilizerDtos {

    private FertilizerDtos() {
    }

    public record BomLineRequest(
            @NotNull @Pattern(regexp = "internal_manure|internal_residue|purchased_booster") String sourceKind,
            @NotBlank String itemLabel,
            UUID sourceTraceLotId,
            @NotNull @Positive @Digits(integer = 10, fraction = 4) BigDecimal quantity,
            @PositiveOrZero BigDecimal unitCost,
            @PositiveOrZero @DecimalMax("100") BigDecimal nPct,
            @PositiveOrZero @DecimalMax("100") BigDecimal pPct,
            @PositiveOrZero @DecimalMax("100") BigDecimal kPct,
            // what leaves a manure lot, in the lot's unit; quantity stays the recipe amount in the batch unit
            @Positive @Digits(integer = 10, fraction = 4) BigDecimal drawQuantity) {
    }

    public record BatchRequest(
            @NotBlank @Size(max = 80) String batchCode,
            @NotNull @Pattern(regexp = "solid|liquid") String form,
            @NotNull @PastOrPresent LocalDate startedOn,
            @NotNull @Positive @Digits(integer = 10, fraction = 4) BigDecimal outputQuantity,
            @PositiveOrZero BigDecimal laborCost,
            @PositiveOrZero BigDecimal freightCost,
            @Pattern(regexp = "element|oxide") String pkUnit,
            @NotEmpty List<@Valid BomLineRequest> lines) {
    }

    public record QaLogRequest(
            BigDecimal temperatureC,
            @PositiveOrZero @DecimalMax("100") BigDecimal moisturePct,
            @Positive BigDecimal cnRatio,
            String labCertificateRef,
            @PositiveOrZero @DecimalMax("100") BigDecimal labNPct,
            @PositiveOrZero @DecimalMax("100") BigDecimal labPPct,
            @PositiveOrZero @DecimalMax("100") BigDecimal labKPct,
            @Future LocalDate expiresOn) {
    }

    public record DispositionRequest(
            @NotNull @Pattern(regexp = "CURING|QA_HOLD|INTERNAL_READY|SELLABLE") String to,
            @NotBlank String reason,
            @Positive @Digits(integer = 10, fraction = 4) BigDecimal measuredQuantity) {
    }

    public record TransferRequest(
            @NotNull UUID batchId,
            @NotNull UUID blockId,
            @NotNull @Positive @Digits(integer = 10, fraction = 4) BigDecimal quantity,
            @NotNull @PastOrPresent LocalDate transferDate,
            @PositiveOrZero BigDecimal freightCost,
            UUID reservationId) {
    }

    public record SkuComponentRequest(
            @NotNull @Pattern(regexp = "packaging_material|labor") String kind,
            @NotBlank String label,
            @NotNull @Positive BigDecimal quantityPerPack,
            @NotNull @PositiveOrZero BigDecimal unitCost) {
    }

    public record SkuRequest(
            @NotBlank @Size(max = 60) String code,
            @NotBlank String name,
            @NotNull @Pattern(regexp = "bulk|tote|bag") String packType,
            @NotNull @Positive BigDecimal netQuantity,
            @NotNull @Pattern(regexp = "kg|L") String uomCode,
            @PositiveOrZero @DecimalMax(value = "100", inclusive = false) BigDecimal lossPct,
            List<@Valid SkuComponentRequest> components) {
    }

    public record PackingRequest(@NotNull UUID batchId, @NotNull UUID skuId, @Positive int packs) {
    }

    /** Bulk holds send quantity; packed holds send skuId and packs. */
    public record ReservationRequest(
            @NotNull @Pattern(regexp = "internal_block|b2b|retail") String type,
            @NotNull UUID batchId,
            @Positive @Digits(integer = 10, fraction = 4) BigDecimal quantity,
            UUID skuId,
            @Positive Integer packs,
            UUID blockId,
            String customerRef,
            @PositiveOrZero BigDecimal freightCost,
            LocalDate neededBy) {
    }

    public record BatchDto(UUID id, String batchCode, String form, String uomCode, String disposition,
                           BigDecimal onHandBulk, BigDecimal reservedInternal, BigDecimal reservedCommercial,
                           BigDecimal availableBulk, BigDecimal unitCost, BigDecimal yieldPct,
                           BigDecimal estimatedNPct, BigDecimal estimatedPPct, BigDecimal estimatedKPct,
                           LocalDate expiresOn, String pkUnit) {
    }

    public record TransferDto(UUID id, BigDecimal unitCost, BigDecimal totalCost, BigDecimal estimatedNKg,
                              BigDecimal estimatedPKg, BigDecimal estimatedKKg, String basis) {
    }

    public record NutrientCreditDto(UUID id, UUID blockId, UUID batchId, UUID manureLotId, LocalDate creditDate, BigDecimal estimatedNKg,
                                    BigDecimal estimatedPKg, BigDecimal estimatedKKg, String basis,
                                    String pkUnit) {
    }

    public record ConfirmPkUnitRequest(@NotNull @Pattern(regexp = "element|oxide") String pkUnit) {
    }

    public record PackingDto(UUID id, BigDecimal bulkConsumed, BigDecimal lossQuantity, BigDecimal unitCostPerPack) {
    }

    /** landedUnitCost is per bulk unit or per pack, including this hold's freight. */
    public record ReservationDto(UUID id, String status, BigDecimal landedUnitCost) {
    }

    /** Lab-verified values only; internal estimates are never offered to buyers. */
    public record AvailabilityDto(UUID batchId, String batchCode, UUID skuId, String skuCode,
                                  BigDecimal availableBulk, Integer availablePacks, String uomCode,
                                  BigDecimal unitCost, LocalDate expiresOn, String labCertificateRef,
                                  BigDecimal labNPct, BigDecimal labPPct, BigDecimal labKPct) {
    }

    /** Omit quantity and packs to ship all that is left on the hold. */
    public record DispatchRequest(
            @Positive @Digits(integer = 10, fraction = 4) BigDecimal quantity,
            @Positive Integer packs,
            @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 4) BigDecimal unitPrice,
            @PositiveOrZero @Digits(integer = 12, fraction = 4) BigDecimal freightCost,
            @NotNull @PastOrPresent LocalDate dispatchDate,
            @Size(max = 80) String documentRef) {
    }

    public record DispatchDto(UUID id, UUID reservationId, UUID batchId, UUID skuId, Integer packs,
                              BigDecimal quantity, BigDecimal unitPrice, BigDecimal revenue, BigDecimal costOfGoods,
                              BigDecimal freightCost, String currency, LocalDate dispatchDate, String documentRef) {
    }

    public record PolicyRequest(
            @NotNull LocalDate effectiveFrom,
            @NotNull @Min(1) @Max(365) Integer minDaysSolid,
            @NotNull @Min(1) @Max(365) Integer minDaysLiquid,
            @NotNull @DecimalMin("20") @DecimalMax("80") BigDecimal maxTemperatureC,
            @NotNull @DecimalMin("10") @DecimalMax("95") BigDecimal maxMoisturePct,
            @NotNull @DecimalMin("5") @DecimalMax("60") BigDecimal maxCnRatio,
            @NotNull @DecimalMin("0") @DecimalMax("90") BigDecimal nLossPctSolid,
            @NotNull @DecimalMin("0") @DecimalMax("90") BigDecimal nLossPctLiquid,
            @Size(max = 120) String reviewerName,
            LocalDate reviewedOn,
            @Size(max = 1000) String note) {
    }

    public record PolicyDto(UUID id, Integer version, LocalDate effectiveFrom, int minDaysSolid, int minDaysLiquid,
                            BigDecimal maxTemperatureC, BigDecimal maxMoisturePct, BigDecimal maxCnRatio,
                            BigDecimal nLossPctSolid, BigDecimal nLossPctLiquid, String reviewerName,
                            LocalDate reviewedOn, String note, boolean isDefault, boolean reviewed) {
    }

    public record PolicyOverview(PolicyDto current, List<PolicyDto> history, boolean canEdit) {
    }

    /** An active hold for a block; {@code outstanding} is what has not been transferred yet. */
    public record BlockHoldDto(UUID id, UUID batchId, String batchCode, UUID blockId, BigDecimal outstanding,
                               String uomCode, LocalDate neededBy) {
    }

    public record Npk(BigDecimal n, BigDecimal p, BigDecimal k) {
        static final Npk ZERO = new Npk(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

        Npk plus(Npk o) {
            return new Npk(n.add(o.n), p.add(o.p), k.add(o.k));
        }

        Npk minus(Npk o) {
            return new Npk(n.subtract(o.n), p.subtract(o.p), k.subtract(o.k));
        }
    }

    public record NutrientEntryRequest(
            @NotNull UUID blockId,
            @NotNull @Pattern(regexp = "soil_baseline|purchased_input|crop_removal") String kind,
            @NotNull LocalDate entryDate,
            @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 4) BigDecimal nKg,
            @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 4) BigDecimal pKg,
            @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 4) BigDecimal kKg,
            @Size(max = 1000) String note,
            @Pattern(regexp = "element|oxide") String pkUnit,
            UUID zoneId) {
        public NutrientEntryRequest(UUID blockId, String kind, LocalDate entryDate,
                                    BigDecimal nKg, BigDecimal pKg, BigDecimal kKg,
                                    String note, String pkUnit) {
            this(blockId, kind, entryDate, nKg, pKg, kKg, note, pkUnit, null);
        }
    }

    public record NutrientEntryDto(UUID id, UUID blockId, String kind, LocalDate entryDate, BigDecimal nKg,
                                   BigDecimal pKg, BigDecimal kKg, String note, boolean voided,
                                   String pkUnit, UUID zoneId,
                                   String sourceType, UUID sourceId, boolean isPlaceholder, boolean autoFed) {
        public NutrientEntryDto(UUID id, UUID blockId, String kind, LocalDate entryDate, BigDecimal nKg,
                                BigDecimal pKg, BigDecimal kKg, String note, boolean voided,
                                String pkUnit, UUID zoneId) {
            this(id, blockId, kind, entryDate, nKg, pKg, kKg, note, voided, pkUnit, zoneId, "manual", null, false, false);
        }
        public NutrientEntryDto(UUID id, UUID blockId, String kind, LocalDate entryDate, BigDecimal nKg,
                                BigDecimal pKg, BigDecimal kKg, String note, boolean voided,
                                String pkUnit) {
            this(id, blockId, kind, entryDate, nKg, pKg, kKg, note, voided, pkUnit, null, "manual", null, false, false);
        }
    }

    public record NpkFeedReconcileDto(int postedStock, int postedHarvest, int skippedIncomplete,
                                      int skippedMissingCoefficient, int skippedNonMass,
                                      int skippedNoBlock, int alreadyLinked) {
    }

    public record BlockBalanceDto(UUID blockId, LocalDate asOf, String status, LocalDate baselineDate, Npk baseline,
                                  Npk homemade, BigDecimal nitrogenLostKg, Npk purchased, Npk removed, Npk closing) {
    }

    public record NutrientPlanRequest(
            @NotNull UUID blockId,
            @NotBlank @Size(max = 80) String season,
            @NotNull LocalDate startsOn,
            @NotNull LocalDate endsOn,
            @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 4) BigDecimal nKg,
            @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 4) BigDecimal pKg,
            @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 4) BigDecimal kKg,
            @Pattern(regexp = "element|oxide") String pkUnit) {
        public NutrientPlanRequest(UUID blockId, String season, LocalDate startsOn, LocalDate endsOn,
                                   BigDecimal nKg, BigDecimal pKg, BigDecimal kKg) {
            this(blockId, season, startsOn, endsOn, nKg, pKg, kKg, null);
        }
    }

    public record PlanCoverageDto(UUID id, UUID blockId, String season, LocalDate startsOn, LocalDate endsOn,
                                  String status, Npk planned, Npk supplied, Npk held, Npk shortfall,
                                  boolean covered, String pkUnit) {
    }
}
