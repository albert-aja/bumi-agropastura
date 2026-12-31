package com.bumi.agropastura.health;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Wire DTOs for sick animal care cases & worker treatment guides (vet/supervisor authored, append-only). */
public final class CareCaseDtos {

    private CareCaseDtos() {}

    public record CareChecklistStepRequest(
            @NotBlank @Size(max = 200) String label,
            Boolean required,
            @Size(max = 200) String watchOut) {}

    public record CareCaseCreateRequest(
            UUID id,
            UUID animalId,
            UUID groupId,
            @NotBlank @Size(max = 200) String conditionName,
            @NotBlank @Pattern(regexp = "mild|moderate|critical") String severity,
            @NotBlank @Size(max = 4000) String careInstructions,
            Boolean isolationRequired,
            UUID vetVisitId,
            UUID quarantineHoldId,
            LocalDate openedOn,
            Boolean createWorkOrder,
            UUID assignedTo,
            LocalDate dueDate,
            @Size(max = 30) List<@Valid @NotNull CareChecklistStepRequest> checklistItems) {}

    public record CareCaseEventRequest(
            UUID id,
            @NotBlank @Pattern(regexp = "active|recovering|cleared|deceased") String status,
            @Size(max = 2000) String note,
            @Size(max = 4000) String updatedInstructions,
            Boolean createWorkOrder,
            UUID assignedTo,
            LocalDate dueDate,
            @Size(max = 30) List<@Valid @NotNull CareChecklistStepRequest> checklistItems) {}

    public record CareCaseDto(
            UUID id,
            UUID farmId,
            UUID animalId,
            String animalTag,
            UUID groupId,
            String groupCode,
            String groupName,
            String penName,
            String conditionName,
            String severity,
            String status,
            String careInstructions,
            boolean isolationRequired,
            boolean quarantineActive,
            LocalDate withdrawalUntilDate,
            UUID vetVisitId,
            UUID quarantineHoldId,
            UUID workOrderId,
            String workOrderStatus,
            LocalDate openedOn,
            UUID openedBy,
            String latestNote,
            OffsetDateTime lastRecordedAt,
            OffsetDateTime createdAt) {}
}
