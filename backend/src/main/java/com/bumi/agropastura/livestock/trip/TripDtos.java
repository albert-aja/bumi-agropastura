package com.bumi.agropastura.livestock.trip;

import com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto;
import com.bumi.agropastura.livestock.vaccine.VaccinationService.LastShot;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Request and response records for movement trips and papers. */
public final class TripDtos {

    public static final String PURPOSE = "sale|slaughter|own_farm|there_and_back";
    public static final String ROUTE = "within_regency|between_regencies|between_provinces|between_islands";
    public static final String PAPER_TYPE = "vet_certificate|entry_letter|exit_letter|quarantine|health_letter|other";

    private TripDtos() {
    }

    public record HeadsRequest(@NotNull UUID groupId, @Positive int heads) {
    }

    public record TripRequest(
            @NotNull UUID id,
            @NotNull @Pattern(regexp = PURPOSE) String purpose,
            @NotNull @Pattern(regexp = ROUTE) String route,
            UUID destFarmId,
            @Size(max = 200) String destName,
            @Size(max = 500) String destAddress,
            @Size(max = 120) String destRegency,
            @Size(max = 120) String destProvince,
            @Size(max = 100) String vehicleType,
            @Size(max = 40) String vehiclePlate,
            @Size(max = 120) String driver,
            LocalDate plannedOn,
            @Size(max = 2000) String note,
            List<UUID> animalIds,
            List<@Valid HeadsRequest> untagged) {
    }

    public record PaperRequest(
            @NotNull UUID id,
            @NotNull @Pattern(regexp = PAPER_TYPE) String type,
            @Size(max = 200) String name,
            @Size(max = 120) String number,
            @Size(max = 200) String issuer,
            LocalDate issuedOn,
            LocalDate validUntil) {
    }

    public record LeaveRequest(
            @NotNull LocalDate on,
            List<UUID> animalIds,
            List<@Valid HeadsRequest> untagged,
            List<String> confirmedWarnings) {
    }

    public record CloseRequest(@NotNull LocalDate on) {
    }

    public record ReturnedAnimal(@NotNull UUID animalId, @Size(max = 60) String newTag) {
    }

    public record CameBackRequest(
            List<@Valid ReturnedAnimal> animals,
            List<@Valid HeadsRequest> untagged,
            @NotBlank @Size(max = 500) String reason) {
    }

    public record ArrivedAnimal(
            @NotNull UUID animalId,
            @NotNull @Pattern(regexp = "arrived|died|missing") String outcome,
            @Size(max = 60) String newTag,
            @Size(max = 500) String reason) {
    }

    public record ArrivedHeads(
            @NotNull UUID fromGroupId,
            int arrived,
            @Size(max = 500) String reason) {
    }

    public record ArriveRequest(
            @NotNull LocalDate on,
            @NotNull UUID toGroupId,
            List<@Valid ArrivedAnimal> animals,
            List<@Valid ArrivedHeads> untagged) {
    }

    public record Finding(String code, UUID groupId, UUID animalId, String paperType, String detail) {
    }

    public record PaperState(String type, boolean needed, String state) {
    }

    public record TripChecksDto(LocalDate on, List<Finding> blocks, List<Finding> warnings, List<PaperState> papers) {
    }

    public record TripAnimalDto(UUID animalId, UUID groupId, String groupName, String tag, String species,
                                String sex, LocalDate birthDate, boolean open, String outcome, String outcomeReason,
                                UUID newAnimalId, List<LastShot> lastShots) {
    }

    public record TripHeadsDto(UUID groupId, String groupName, int heads, int cameBack, int arrived, int lost,
                               String lostReason) {
    }

    public record PaperDto(UUID id, String type, String name, String number, String issuer, LocalDate issuedOn,
                           LocalDate validUntil, OffsetDateTime createdAt, List<AttachmentRefDto> photos) {
    }

    public record TripDto(UUID id, UUID farmId, String code, String purpose, String route, String species,
                          UUID destFarmId, String destName, String destAddress, String destRegency,
                          String destProvince, String vehicleType, String vehiclePlate, String driver,
                          LocalDate plannedOn, String note, String status, LocalDate leftOn,
                          LocalDate closedOn, OffsetDateTime createdAt, List<TripAnimalDto> animals,
                          List<TripHeadsDto> untagged, List<PaperDto> papers, TripChecksDto checks,
                          List<Finding> leftWarnings) {
    }

    public record TripSummaryDto(UUID id, UUID farmId, String code, String purpose, String route, String species,
                                 UUID destFarmId, String destName, LocalDate plannedOn, LocalDate leftOn,
                                 LocalDate closedOn, String status, int totalHeads, String paperState) {
    }

    public record DestinationFarmDto(UUID id, String name) {
    }
}
