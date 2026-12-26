package com.bumi.agropastura.harvest;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Request and response records of harvest reconciliation. */
public final class HarvestDtos {

    private HarvestDtos() {}

    public record MillRequest(@NotBlank @Size(max = 100) String name) {}

    public record MillDto(UUID id, String name) {}

    public record BunchWeightRequest(@NotNull UUID id, @NotNull UUID zoneId,
                                     @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal avgKg,
                                     @NotNull @Positive Integer sampleBunches, @NotNull LocalDate effectiveFrom) {}

    public record BunchWeightDto(UUID id, UUID zoneId, BigDecimal avgKg, int sampleBunches, LocalDate effectiveFrom) {}

    public record SettingsRequest(@NotNull LocalDate startDate) {}

    /** {@code startDate} is null when it was never set. */
    public record SettingsDto(LocalDate startDate) {}

    public record LoadLine(@NotNull UUID zoneId, @NotNull @Positive Integer bunches) {}

    /** A correction, including a void, sends the full record. */
    public record TruckLoadRequest(@NotNull UUID id, @NotBlank @Size(max = 20) String plate,
                                   @NotBlank @Size(max = 100) String driverName,
                                   @NotEmpty List<@NotNull @Valid LoadLine> lines, @NotNull OffsetDateTime loadedAt,
                                   UUID correctsId, Boolean voided) {}

    public record MillTicketRequest(@NotNull UUID id, @NotNull UUID loadId, @NotNull UUID millId,
                                    @NotBlank @Size(max = 60) String ticketNo,
                                    @NotNull @Positive @Digits(integer = 11, fraction = 3) BigDecimal grossKg,
                                    @NotNull @PositiveOrZero @Digits(integer = 11, fraction = 3) BigDecimal tareKg,
                                    @PositiveOrZero @Digits(integer = 11, fraction = 3) BigDecimal deductionKg,
                                    @NotNull OffsetDateTime weighedAt, UUID correctsId, Boolean voided) {}

    /** No weights: field operators read this. */
    public record TruckLoadDto(UUID id, UUID rootId, String plate, String driverName, OffsetDateTime loadedAt,
                               List<LoadLine> lines, boolean hasTicket) {}
}
