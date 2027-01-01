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

/** DTOs for Livestock Parasite Control V1 & V2 (advisory only). */
public final class ParasiteControlDtos {

    private ParasiteControlDtos() {
    }

    public record ScheduleRequest(
            @NotNull UUID id,
            @NotNull UUID groupId,
            boolean enabled,
            @Min(7) @Max(365) Integer intervalDays,
            @Min(1) @Max(60) Integer dueSoonDays,
            @Size(max = 300) String targetNote,
            Boolean paddockMoveEnabled,
            @Min(0) @Max(60) Integer paddockMoveOffsetDays,
            Boolean seasonEnabled,
            @Min(1) @Max(12) Integer seasonStartMonth,
            @Min(1) @Max(31) Integer seasonStartDay,
            @Min(1) @Max(12) Integer seasonEndMonth,
            @Min(1) @Max(31) Integer seasonEndDay,
            @Size(max = 80) String seasonLabel) {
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
            boolean paddockMoveEnabled,
            Integer paddockMoveOffsetDays,
            boolean seasonEnabled,
            Integer seasonStartMonth,
            Integer seasonStartDay,
            Integer seasonEndMonth,
            Integer seasonEndDay,
            String seasonLabel,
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
            String triggerSource,
            String state,
            UUID groupId,
            String groupCode,
            String groupName,
            UUID visitId,
            Integer intervalDays,
            Integer dueSoonDays,
            LocalDate lastTreatmentDate,
            LocalDate triggerDate,
            LocalDate nextDueDate,
            Integer daysUntilDue,
            String paddockLabel,
            String seasonLabel,
            LocalDate seasonStartDate,
            LocalDate seasonEndDate,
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
