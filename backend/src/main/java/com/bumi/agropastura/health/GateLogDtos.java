package com.bumi.agropastura.health;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Gate and visitor log: a record of arrivals and departures, never a barrier command or a health judgement. */
public final class GateLogDtos {

    public static final String CATEGORIES = "feed_truck|buyer|contractor|vet|visitor|other";
    public static final String RISKS = "PMK|ASF|WSSV|GENERAL";

    private GateLogDtos() {
    }

    /** {@code id} is client-supplied for offline entry, so a departure can name a check-in not yet synced. */
    public record GateLogRequest(
            UUID id,
            @Size(max = 60) String gateCode,
            @Size(max = 120) String gateName,
            @NotBlank @Pattern(regexp = CATEGORIES) String visitorCategory,
            @Size(max = 120) String visitorName,
            @Size(max = 160) String organizationName,
            @Size(max = 20) String vehiclePlate,
            Boolean wheelDipVerified,
            @Size(max = 120) String disinfectionMethod,
            @Size(max = 1000) String notes,
            @Size(max = 160) String priorFarmVisited,
            List<@Pattern(regexp = RISKS) String> riskFocus,
            @Size(max = 1024) String qrPayloadRef,
            OffsetDateTime checkedInAt,
            @Pattern(regexp = "web|mobile") String sourceClient
    ) {
    }

    public record GateCheckOutRequest(
            OffsetDateTime checkedOutAt,
            @Size(max = 1000) String notes,
            @Pattern(regexp = "web|mobile") String sourceClient
    ) {
    }

    public record GateLogDto(
            UUID id,
            String gateCode,
            String gateName,
            String visitorCategory,
            String visitorName,
            String organizationName,
            String vehiclePlate,
            boolean wheelDipVerified,
            String disinfectionMethod,
            String notes,
            String priorFarmVisited,
            List<String> riskFocus,
            String qrPayloadRef,
            OffsetDateTime checkedInAt,
            OffsetDateTime checkedOutAt,
            String checkOutNotes,
            UUID recordedBy,
            String sourceClient
    ) {
    }
}
