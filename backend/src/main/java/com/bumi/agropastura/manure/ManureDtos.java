package com.bumi.agropastura.manure;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Request and response shapes of {@code /manure} and {@code /biogas}. Missing values stay {@code null}. */
public final class ManureDtos {

    private ManureDtos() {
    }

    /** Dates are checked against the farm's day in the service, so no {@code @PastOrPresent}. */
    public record CollectRequest(
            @NotNull UUID id,
            @NotNull UUID penId,
            @NotNull LocalDate collectedOn,
            @NotNull @Pattern(regexp = "solid|liquid") String form,
            @NotNull @Positive @Digits(integer = 10, fraction = 20) BigDecimal quantity,
            @NotNull @Pattern(regexp = "measured|estimated") String basis,
            @DecimalMin("0") @DecimalMax("100") BigDecimal nPct,
            @DecimalMin("0") @DecimalMax("100") BigDecimal pPct,
            @DecimalMin("0") @DecimalMax("100") BigDecimal kPct,
            String note) {
    }

    public record LotDto(UUID id, UUID traceLotId, String lotCode, String kind, UUID penId, UUID digesterId,
                         LocalDate collectedOn, String form, String uomCode, BigDecimal quantity, BigDecimal onHand,
                         String basis, BigDecimal nPct, BigDecimal pPct, BigDecimal kPct, boolean held,
                         boolean voided, String note) {
    }

    /** Body of release and void. */
    public record ReasonRequest(@NotBlank String reason) {
    }

    /** {@code id} is the client's id of the movement. */
    public record DiscardRequest(
            @NotNull UUID id,
            @NotNull @Positive @Digits(integer = 10, fraction = 20) BigDecimal quantity,
            @NotNull LocalDate movedOn,
            @NotBlank String reason) {
    }

    public record StockDto(BigDecimal onHand) {
    }

    public record DigesterRequest(
            @NotBlank @Size(max = 40) String code,
            @NotBlank @Size(max = 120) String name,
            @Positive @Digits(integer = 8, fraction = 2) BigDecimal volumeM3,
            @Min(1) @Max(365) int retentionDays) {
    }

    public record DigesterDto(UUID id, String code, String name, BigDecimal volumeM3, int retentionDays,
                              LocalDate retiredOn) {
    }

    public record RetireRequest(@NotNull LocalDate retiredOn) {
    }

    /** {@code id} is the client's id of the movement. */
    public record FeedRequest(
            @NotNull UUID id,
            @NotNull UUID lotId,
            @NotNull @Positive @Digits(integer = 10, fraction = 20) BigDecimal quantity,
            @NotNull LocalDate fedOn) {
    }

    /** {@code id} becomes the id of the digestate lot. */
    public record DigestateRequest(
            @NotNull UUID id,
            @NotNull LocalDate collectedOn,
            @NotNull @Pattern(regexp = "solid|liquid") String form,
            @NotNull @Positive @Digits(integer = 10, fraction = 20) BigDecimal quantity,
            @NotNull @Pattern(regexp = "measured|estimated") String basis,
            @DecimalMin("0") @DecimalMax("100") BigDecimal nPct,
            @DecimalMin("0") @DecimalMax("100") BigDecimal pPct,
            @DecimalMin("0") @DecimalMax("100") BigDecimal kPct,
            String note) {
    }

    /** At least one of gas and electricity; zero is a value, {@code null} is unknown. */
    public record GasLogRequest(
            @NotNull UUID id,
            @NotNull LocalDate loggedOn,
            @DecimalMin("0") @Digits(integer = 9, fraction = 20) BigDecimal gasM3,
            @DecimalMin("0") @Digits(integer = 9, fraction = 20) BigDecimal electricityKwh,
            @Pattern(regexp = "cooking|generator|heating|flared|other") String gasUse,
            String note) {
    }

    public record GasLogDto(UUID id, LocalDate loggedOn, BigDecimal gasM3, BigDecimal electricityKwh, String gasUse,
                            String note, boolean voided) {
    }

    /** A sum with no values is {@code null}. */
    public record BiogasSummaryDto(BigDecimal gasM3, BigDecimal electricityKwh, BigDecimal fedKg, BigDecimal fedL,
                                   BigDecimal digestateKg, BigDecimal digestateL, BigDecimal gasPerFedKg,
                                   int daysLogged) {
    }
}
