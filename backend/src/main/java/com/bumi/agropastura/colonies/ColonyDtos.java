package com.bumi.agropastura.colonies;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class ColonyDtos {

    private ColonyDtos() {
    }

    public record SplitRequest(
            @NotBlank @Size(max = 60) String newTag,
            @NotNull LocalDate splitOn,
            @Size(max = 300) String note) {
    }

    public record ColonyDto(UUID id, UUID groupId, String tag, String status, UUID parentColonyId,
                            LocalDate startedOn) {
    }

    /** At least one observation is needed besides the date. {@code correctsId}: the inspection this one replaces. */
    public record InspectionRequest(
            @NotNull LocalDate inspectedOn,
            Boolean queenSeen,
            @Pattern(regexp = "none|low|normal|high") String brood,
            @Pattern(regexp = "none|low|normal|high") String stores,
            @Pattern(regexp = "calm|nervous|aggressive") String temperament,
            @Size(max = 300) String pestNote,
            @Size(max = 500) String note,
            UUID correctsId) {
    }

    public record InspectionDto(UUID id, LocalDate inspectedOn, Boolean queenSeen, String brood, String stores,
                                String temperament, String pestNote, String note) {
    }

    /** A herd whose species profile counts colonies. {@code colonyCount} is its head count. */
    public record ColonyHerdDto(UUID id, String code, String name, int colonyCount) {
    }

    /**
     * {@code honeyKg} is null when no honey was recorded for the hive in the period, or when some of it was measured
     * in another unit than kilograms.
     */
    public record ColonyRowDto(UUID id, UUID groupId, String tag, String status, UUID parentColonyId, String parentTag,
                               LocalDate startedOn, BigDecimal honeyKg, LocalDate lastHarvestOn,
                               InspectionDto lastInspection) {
    }

    public record ColonyListDto(LocalDate from, LocalDate to, List<ColonyHerdDto> herds, List<ColonyRowDto> colonies) {
    }
}
