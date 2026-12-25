package com.bumi.agropastura.livestock.vaccine;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Request and response shapes for PMK and LSD shots. */
public final class VaccinationDtos {

    private VaccinationDtos() {
    }

    /** {@code id} is made by the client and makes a retry safe. */
    public record VaccinationRequest(
            @NotNull UUID id,
            @NotNull UUID groupId,
            @NotNull String disease,
            @NotNull String dose,
            @NotBlank String vaccine,
            String batchNo,
            LocalDate vaccineExpiresOn,
            @NotNull OffsetDateTime givenAt,
            String givenBy,
            @Min(0) @Max(3650) Integer withdrawalDays,
            boolean elsewhere,
            List<UUID> animalIds,
            @PositiveOrZero Integer untaggedHeads,
            String note) {
    }

    /** The missing facts of a shot that is already in the herd ledger. */
    public record DetailRequest(String disease, String dose, List<UUID> animalIds, Integer untaggedHeads) {
    }

    public record VoidRequest(@NotBlank String reason) {
    }

    /** Exactly one of {@code groupId} (its untagged heads) and {@code animalId}. */
    public record PostponeRequest(String disease, UUID groupId, UUID animalId, LocalDate untilOn,
                                  @NotBlank String reason) {
    }

    /** {@code untaggedHeads} leaves out the heads that got a tag since and are now in {@code animalIds}. */
    public record VaccinationDto(UUID id, UUID eventId, UUID groupId, String disease, String dose, String vaccine,
                                 String batchNo, LocalDate givenOn, boolean elsewhere, int untaggedHeads,
                                 List<UUID> animalIds, boolean vaccineExpired, OffsetDateTime voidedAt,
                                 String voidReason) {
    }

    /** A vaccination in the ledger without its disease. */
    public record UnnamedShotDto(UUID eventId, UUID groupId, String item, LocalDate givenOn, String note) {
    }
}
