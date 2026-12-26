package com.bumi.agropastura.harvest;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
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
}
