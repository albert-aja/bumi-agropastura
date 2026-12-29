package com.bumi.agropastura.livestock.vaccine;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Request and response shapes for PMK and LSD shots. */
public final class VaccinationDtos {

    private static final String DISEASE = "PMK|LSD";
    private static final String DOSE = "first|second|repeat";

    private VaccinationDtos() {
    }

    /** {@code id} is made by the client and makes a retry safe. */
    public record VaccinationRequest(
            @NotNull UUID id,
            @NotNull UUID groupId,
            @NotNull @Pattern(regexp = DISEASE) String disease,
            @NotNull @Pattern(regexp = DOSE) String dose,
            @NotBlank @Size(max = 200) String vaccine,
            @Size(max = 100) String batchNo,
            LocalDate vaccineExpiresOn,
            @NotNull OffsetDateTime givenAt,
            @Size(max = 120) String givenBy,
            @Min(0) @Max(3650) Integer withdrawalDays,
            boolean elsewhere,
            List<UUID> animalIds,
            @PositiveOrZero Integer untaggedHeads,
            @Size(max = 2000) String note,
            UUID invItemId) {
        public VaccinationRequest(UUID id, UUID groupId, String disease, String dose, String vaccine,
                                  String batchNo, LocalDate vaccineExpiresOn, OffsetDateTime givenAt,
                                  String givenBy, Integer withdrawalDays, boolean elsewhere,
                                  List<UUID> animalIds, Integer untaggedHeads, String note) {
            this(id, groupId, disease, dose, vaccine, batchNo, vaccineExpiresOn, givenAt, givenBy,
                    withdrawalDays, elsewhere, animalIds, untaggedHeads, note, null);
        }
    }

    /** The missing facts of a shot that is already in the herd ledger. */
    public record DetailRequest(
            @NotNull @Pattern(regexp = DISEASE) String disease,
            @NotNull @Pattern(regexp = DOSE) String dose,
            List<UUID> animalIds,
            @PositiveOrZero Integer untaggedHeads) {
    }

    public record VoidRequest(@NotBlank @Size(max = 500) String reason) {
    }

    /** Exactly one of {@code groupId} (its untagged heads) and {@code animalId}. */
    public record PostponeRequest(
            @NotNull @Pattern(regexp = DISEASE) String disease,
            UUID groupId,
            UUID animalId,
            @NotNull LocalDate untilOn,
            @NotBlank @Size(max = 500) String reason) {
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

    /**
     * A new schedule version. {@code active = false} turns the schedule off and reads only the disease and
     * {@code validFrom} (empty: today). With {@code active = true} the ages, {@code repeatDays}, species, vet and
     * dates are required too; the service checks them.
     */
    public record ScheduleRequest(
            @NotNull @Pattern(regexp = DISEASE) String disease,
            @NotNull Boolean active,
            Set<String> species,
            Integer firstAgeDays,
            Integer firstAgeDamDays,
            Integer dose2GapDays,
            Integer repeatDays,
            Integer withdrawalDays,
            @Size(max = 120) String vetName,
            LocalDate confirmedOn,
            LocalDate validFrom,
            UUID invItemId) {
        public ScheduleRequest(String disease, Boolean active, Set<String> species, Integer firstAgeDays,
                               Integer firstAgeDamDays, Integer dose2GapDays, Integer repeatDays,
                               Integer withdrawalDays, String vetName, LocalDate confirmedOn,
                               LocalDate validFrom) {
            this(disease, active, species, firstAgeDays, firstAgeDamDays, dose2GapDays, repeatDays,
                    withdrawalDays, vetName, confirmedOn, validFrom, null);
        }
    }

    /**
     * {@code draft}: starting values only, never saved; it has no id, vet or dates. {@code upcomingFrom}: the first
     * day after today on which a saved version turns the schedule on or changes it, or null.
     */
    public record ScheduleDto(String disease, boolean active, Set<String> species, int firstAgeDays,
                              int firstAgeDamDays, Integer dose2GapDays, int repeatDays, Integer withdrawalDays,
                              String vetName, LocalDate confirmedOn, LocalDate validFrom, boolean draft, UUID id,
                              LocalDate upcomingFrom) {

        ScheduleDto withUpcomingFrom(LocalDate day) {
            return new ScheduleDto(disease, active, species, firstAgeDays, firstAgeDamDays, dose2GapDays, repeatDays,
                    withdrawalDays, vetName, confirmedOn, validFrom, draft, id, day);
        }
    }

    /**
     * One tagged animal, or the untagged heads of a herd when {@code animalId} is null. {@code dueOn} is null when no
     * date is known; {@code postponedUntil} is set only while the row is postponed.
     */
    public record DueRowDto(String disease, UUID groupId, String groupName, UUID animalId, String tag, String dose,
                            LocalDate dueOn, String state, Integer covered, Integer needed, String missing,
                            LocalDate postponedUntil) {
    }

    /**
     * No {@code activeDiseases} means no schedule is turned on, not that every animal is up to date.
     * {@code withdrawalDays}: meat waiting days per disease; a schedule without them is left out.
     * {@code singleDose}: diseases whose schedule in force has no second dose.
     */
    public record DueListDto(LocalDate asOf, List<String> activeDiseases, List<DueRowDto> rows,
                             Map<String, Integer> withdrawalDays, List<String> singleDose) {
    }

    /** 30-day (or N-day) dose demand forecast per disease against unheld inventory stock. */
    public record VaccinationDemandItemDto(String disease, UUID invItemId, int requiredDoses,
                                           BigDecimal availableDoses, BigDecimal shortfallDoses) {
    }

    public record VaccinationDemandForecastDto(LocalDate asOf, int horizonDays,
                                               List<VaccinationDemandItemDto> items) {
    }
}
