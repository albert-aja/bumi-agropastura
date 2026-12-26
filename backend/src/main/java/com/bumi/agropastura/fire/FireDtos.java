package com.bumi.agropastura.fire;

import com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto;
import jakarta.validation.constraints.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class FireDtos {

    private FireDtos() {
    }

    public record StartPatrolRequest(@NotNull UUID id, @NotNull OffsetDateTime startedAt) {
    }

    public record StopRequest(@NotNull UUID id, @NotNull OffsetDateTime at,
                              @DecimalMin("-90") @DecimalMax("90") Double lat,
                              @DecimalMin("-180") @DecimalMax("180") Double lon,
                              @PositiveOrZero @Max(100000) Double accuracyM,
                              @NotNull Map<String, Boolean> answers, @Size(max = 2000) String note,
                              @Min(0) @Max(3) int photoCount, UUID pointId) {
    }

    public record PatrolPointRequest(@NotBlank @Size(max = 100) String name,
                                     @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
                                     @NotNull @DecimalMin("-180") @DecimalMax("180") Double lon,
                                     @Min(10) @Max(500) Integer radiusM,
                                     @Size(max = 500) String note) {
    }

    public record PatrolPointDto(UUID id, String name, double lat, double lon, int radiusM,
                                 String note, OffsetDateTime createdAt, OffsetDateTime retiredAt) {
    }

    public record PatrolPointVisitDto(UUID pointId, String name, double lat, double lon, int radiusM,
                                      OffsetDateTime visitedAt, boolean proven, OffsetDateTime lastVisitedAt) {
    }

    public record FinishRequest(@NotNull OffsetDateTime at) {
    }

    public record HotspotDto(UUID id, String source, OffsetDateTime acquiredAt, double lat, double lon,
                             String confidence, Double frp, double distanceKm, String bearing) {
    }

    public record FireWeatherPointDto(LocalDate date, double fwi) {
    }

    public record FireWeatherDto(LocalDate date, double fwi, double ffmc, double dmc, double dc,
                                 double isi, double bui, double tempC, double rhPct, double windKmh,
                                 double rain24Mm, boolean settling, List<FireWeatherPointDto> history) {
    }

    public record FireSummaryDto(int dryDays, boolean atLeast, String level, LocalDate asOf,
                                 boolean hasCoordinates, boolean hotspotsConfigured, Double lat, Double lon,
                                 OffsetDateTime lastFetchedAt, String lastStatus, List<HotspotDto> hotspots,
                                 double radiusKm, int watchDays, int highDays, FireWeatherDto fireWeather) {
    }

    public record FireSettingsDto(double radiusKm, int watchDays, int highDays, boolean isDefault, boolean canEdit,
                                  OffsetDateTime updatedAt) {
    }

    /** Ranges are checked in the service so every bad value gets the same 400. */
    public record UpdateFireSettingsRequest(double radiusKm, int watchDays, int highDays) {
    }

    public record PatrolDto(UUID id, UUID startedBy, String startedByName, OffsetDateTime startedAt,
                            OffsetDateTime finishedAt, int stopCount, boolean smokeSeen) {
    }

    public record StopDto(UUID id, OffsetDateTime at, Double lat, Double lon, Double accuracyM,
                          Map<String, Boolean> answers, String note, List<AttachmentRefDto> photos,
                          UUID pointId, String pointName, Double pointDistanceM, Boolean pointProven) {
    }

    public record PatrolDetailDto(PatrolDto patrol, List<StopDto> stops) {
    }
}
