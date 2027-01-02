package com.bumi.agropastura.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public final class PositionDtos {

    private PositionDtos() {
    }

    public record FixDto(OffsetDateTime ts, double lat, double lon, Double accuracyM) {}

    /** {@code kind} is {@code animal} or {@code tractor}; {@code latest} is null until the tracker has sent a fix. */
    public record TrackerDto(
            UUID deviceId,
            String kind,
            UUID subjectId,
            String label,
            FixDto latest,
            BigDecimal batteryV,
            boolean stale,
            boolean outside,
            boolean immobile,
            Long stationaryMinutes,
            OffsetDateTime lastKnownFixAt,
            Double lastLat,
            Double lastLon,
            Double accuracyM,
            String source,
            boolean rainingOutsideCue,
            Double rainMmWindow,
            String rainSource,
            Boolean outsideShelter
    ) {}

    /** Active or resolved PADDOCK_EXIT alert associated with an animal worn by a collar device. */
    public record PaddockAlertDto(UUID id, UUID animalId, String animalTag, String paddockName, String severity,
                                  String status, String message, OffsetDateTime openedAt, OffsetDateTime resolvedAt,
                                  String resolutionReason, boolean autoResolved) {}
}
