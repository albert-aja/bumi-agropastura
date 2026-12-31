package com.bumi.agropastura.handover;

import jakarta.validation.constraints.NotBlank;
import java.time.OffsetDateTime;
import java.util.UUID;

/** DTOs for the append-only farm shift handover logbook. */
public final class ShiftHandoverDtos {

    private ShiftHandoverDtos() {}

    public record ShiftHandoverDto(
            UUID id,
            UUID farmId,
            String shiftLabel,
            String domain,
            String note,
            UUID recordedBy,
            String recordedByName,
            OffsetDateTime createdAt,
            Integer openCriticalAlerts,
            Integer unsettledFeedings,
            Integer pendingIrrigationPlans
    ) {}

    public record CreateShiftHandoverRequest(
            @NotBlank String shiftLabel,
            String domain,
            @NotBlank String note
    ) {}
}
