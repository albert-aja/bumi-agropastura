package com.bumi.agropastura.manure;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Request and response shapes of {@code /manure}. Missing values stay {@code null}. */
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
}
