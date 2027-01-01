package com.bumi.agropastura.livestock.parasite;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** DTOs for Livestock Parasite Control V1 (advisory only). */
public final class ParasiteControlDtos {

    private ParasiteControlDtos() {
    }

    public record ScheduleRequest(
            @NotNull UUID id,
            @NotNull UUID groupId,
            boolean enabled,
            @Min(7) @Max(365) Integer intervalDays,
            @Min(1) @Max(60) Integer dueSoonDays,
            @Size(max = 300) String targetNote) {
    }

    public record ScheduleDto(
            UUID id,
            UUID groupId,
            String groupCode,
            String groupName,
            boolean enabled,
            Integer intervalDays,
            Integer dueSoonDays,
            String targetNote,
            UUID createdBy,
            OffsetDateTime createdAt) {
    }

    public record CueEventRequest(
            @NotNull UUID id,
            @NotNull UUID groupId,
            @NotBlank @Size(max = 160) String cueKey,
            LocalDate deferUntil,
            @NotBlank @Size(max = 500) String reason) {
    }

    public record CueEventDto(
            UUID id,
            UUID groupId,
            String cueKey,
            String action,
            LocalDate deferUntil,
            String reason,
            UUID actedBy,
            OffsetDateTime createdAt) {
    }

    public record RotationHintDto(
            String lastModeOfActionGroup,
            int consecutiveCount,
            boolean warning,
            String alertCode) {
    }

    public record CueRowDto(
            String cueKey,
            String cueType,
            String state,
            UUID groupId,
            String groupCode,
            String groupName,
            UUID visitId,
            Integer intervalDays,
            Integer dueSoonDays,
            LocalDate lastTreatmentDate,
            LocalDate nextDueDate,
            Integer daysUntilDue,
            boolean deferred,
            LocalDate deferredUntil,
            boolean acknowledged,
            String latestAction,
            String latestReason,
            RotationHintDto rotationHint,
            String targetNote) {
    }

    public record CueListDto(
            LocalDate asOf,
            String timezone,
            List<CueRowDto> cues) {
    }
}
