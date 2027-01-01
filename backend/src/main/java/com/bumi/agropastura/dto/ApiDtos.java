package com.bumi.agropastura.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Wire types. Units: mm, degC, m2, L/min, minutes. Missing values are null, never 0. */
public final class ApiDtos {
    private ApiDtos() {}

    public static final String SOURCE_RE = "manual|weather_api|simulated|iot_sensor";
    public static final String QUALITY_RE = "measured|imported|estimated|carried_forward|missing";

    // ------------------------------------------------------------------ reads

    /** role = caller's effective role on this farm (owner|manager|supervisor|field_operator); the UI uses it to hide actions. */
    public record FarmDto(UUID id, UUID organizationId, String code, String name, String timezone, String role,
                          BigDecimal latitude, BigDecimal longitude, BigDecimal elevationM, Integer utmSrid,
                          String provinceCode) {}

    public record ZoneAttributeRequest(@NotNull UUID zoneId, @NotNull LocalDate effectiveFrom,
                                       @NotNull @DecimalMin("0.001") BigDecimal exposureIndex,
                                       @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal fCover, String notes) {}

    public record ZoneAttributeDto(UUID id, UUID zoneId, LocalDate effectiveFrom, BigDecimal exposureIndex,
                                   BigDecimal fCover, String notes) {}

    public record FarmLocationRequest(@DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
                                      @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude,
                                      BigDecimal elevationM) {}

    /** Null or blank provinceCode clears the farm's province so benchmarks fall back to national prices. */
    public record FarmSettingsRequest(String provinceCode) {}

    /** wettedFraction (f_w) and waterEcDsM (EC_w) are null when unknown. */
    public record LineAttributeRequest(@NotNull UUID irrigationLineId, @NotNull LocalDate effectiveFrom,
                                       @NotNull @Pattern(regexp = "drip|micro_sprinkler|sprinkler|furrow|flood") String method,
                                       @DecimalMin("0.001") @DecimalMax("1") BigDecimal wettedFraction,
                                       @DecimalMin("0") BigDecimal waterEcDsM, String notes,
                                       @DecimalMin("0.1") @DecimalMax("999999") BigDecimal nominalPressureKpa) {
        public LineAttributeRequest(UUID irrigationLineId, LocalDate effectiveFrom, String method,
                                    BigDecimal wettedFraction, BigDecimal waterEcDsM, String notes) {
            this(irrigationLineId, effectiveFrom, method, wettedFraction, waterEcDsM, notes, null);
        }
    }

    public record LineAttributeDto(UUID id, UUID irrigationLineId, LocalDate effectiveFrom, String method,
                                   BigDecimal wettedFraction, BigDecimal waterEcDsM, BigDecimal nominalPressureKpa, String notes) {}

    public record ZoneSummaryDto(UUID id, UUID farmId, String farmName, String code, String name, BigDecimal areaM2,
                                 String soilCode, BigDecimal fieldCapacityMm, BigDecimal wiltingPointMm,
                                 String cropCode, String stage,
                                 UUID latestSnapshotId, UUID latestRunId, LocalDate latestSnapshotDate, BigDecimal latestClosingMm,
                                 String latestWaterStatus, long openAlertCount, LocalDate activePhiUntilDate) {}

    /** A count is null when it is not known: no zone measured, or the caller's scope hides that part. */
    public record FarmOverviewSummaryDto(int zoneCount, BigDecimal totalAreaM2, Integer stressedZoneCount,
                                         Integer openAlertCount, Integer pendingRecommendationCount) {}

    public record FarmOverviewDto(UUID farmId, FarmOverviewSummaryDto summary, List<ZoneSummaryDto> zones,
                                  List<AnomalyAlertDto> alerts, List<IrrigationPlanDto> pendingRecommendations) {}

    public record AnomalyAlertDto(UUID id, UUID zoneId, String code, String severity, String status, String message,
                                  Map<String, Object> details, LocalDate firstSeenDate, LocalDate lastSeenDate,
                                  int occurrenceCount, OffsetDateTime resolvedAt, UUID lastRunId) {}

    public record SnapshotDto(UUID id, UUID runId, UUID zoneId, LocalDate snapshotDate, String acceptanceStatus,
                              boolean latestAccepted, BigDecimal openingMm, BigDecimal closingMm, String waterStatus,
                              BigDecimal plannedIrrigationMm, BigDecimal actualIrrigationMm,
                              BigDecimal effectiveIrrigationMm,
                              Map<String, Object> outputs, Map<String, Object> completeness,
                              Map<String, Object> activeFlags, List<Map<String, Object>> trace,
                              Map<String, Object> inputs,
                              int moduleVersion, BigDecimal surfaceDepletionCloseMm) {}

    public record InputRefDto(String refType, UUID refId, Map<String, Object> detail) {}

    /** The stored calculation behind a value: a water balance day or any other module's result. */
    public record RunDetailDto(UUID runId, String moduleKey, int moduleVersion, String subjectType, UUID subjectId,
                               LocalDate calcDate, String status, Map<String, Object> outputs,
                               Map<String, Object> activeFlags, Map<String, Object> completeness, int traceVersion,
                               List<Map<String, Object>> traceSteps, List<InputRefDto> inputRefs,
                               boolean unconfirmedValues) {}

    /** Result of POST /runs. snapshot is null for a failed run. */
    public record RunResultDto(UUID runId, String status, boolean replayed, String errorDetail, UUID supersedesRunId,
                               SnapshotDto snapshot, List<AnomalyAlertDto> openAlerts) {}

    // ------------------------------------------------------------------ writes

    /**
     * value null requires quality 'missing' and vice versa (validated in InputService + DB check). The tempMin, rhMean
     * and et0Forecast groups are optional: a group without a quality keeps what the day already has, so a client that
     * does not know them never erases them; quality 'missing' clears. et0ForecastMm is for the day after readingDate.
     */
    public record ReadingRequest(
            @NotNull UUID zoneId,
            @NotNull LocalDate readingDate,
            @DecimalMin("0") BigDecimal rainfallMm,
            @NotNull @Pattern(regexp = SOURCE_RE) String rainfallSource,
            @NotNull @Pattern(regexp = QUALITY_RE) String rainfallQuality,
            BigDecimal tempMaxC,
            @NotNull @Pattern(regexp = SOURCE_RE) String tempMaxSource,
            @NotNull @Pattern(regexp = QUALITY_RE) String tempMaxQuality,
            @DecimalMin("0") BigDecimal et0Mm,
            @NotNull @Pattern(regexp = SOURCE_RE) String et0Source,
            @NotNull @Pattern(regexp = QUALITY_RE) String et0Quality,
            @DecimalMin("0") BigDecimal soilMoistureMm,
            @Pattern(regexp = SOURCE_RE) String soilMoistureSource,
            @Pattern(regexp = QUALITY_RE) String soilMoistureQuality,
            BigDecimal tempMinC,
            @Pattern(regexp = SOURCE_RE) String tempMinSource,
            @Pattern(regexp = QUALITY_RE) String tempMinQuality,
            @DecimalMin("0") @DecimalMax("100") BigDecimal rhMeanPct,
            @Pattern(regexp = SOURCE_RE) String rhMeanSource,
            @Pattern(regexp = QUALITY_RE) String rhMeanQuality,
            @DecimalMin("0") BigDecimal et0ForecastMm,
            @Pattern(regexp = SOURCE_RE) String et0ForecastSource,
            @Pattern(regexp = QUALITY_RE) String et0ForecastQuality) {

        /** Without the optional water_balance@2 groups. */
        public ReadingRequest(UUID zoneId, LocalDate readingDate, BigDecimal rainfallMm, String rainfallSource,
                              String rainfallQuality, BigDecimal tempMaxC, String tempMaxSource, String tempMaxQuality,
                              BigDecimal et0Mm, String et0Source, String et0Quality, BigDecimal soilMoistureMm,
                              String soilMoistureSource, String soilMoistureQuality) {
            this(zoneId, readingDate, rainfallMm, rainfallSource, rainfallQuality, tempMaxC, tempMaxSource,
                    tempMaxQuality, et0Mm, et0Source, et0Quality, soilMoistureMm, soilMoistureSource,
                    soilMoistureQuality, null, null, null, null, null, null, null, null, null);
        }
    }

    /** An optional start can be supplied as an instant or as a local time on eventDate. */
    public record IrrigationEventRequest(
            @NotNull UUID zoneId,
            @NotNull UUID irrigationLineId,
            UUID planId,
            @NotNull LocalDate eventDate,
            @NotNull @DecimalMin("0") @DecimalMax("1440") BigDecimal durationMin,
            @DecimalMin("0") BigDecimal volumeL,
            @NotNull @Pattern(regexp = SOURCE_RE) String source,
            @NotNull @Pattern(regexp = "measured|imported|estimated|carried_forward") String quality,
            OffsetDateTime startedAt,
            @JsonInclude(JsonInclude.Include.NON_NULL) LocalTime startTime) {
        public IrrigationEventRequest(UUID zoneId, UUID irrigationLineId, UUID planId, LocalDate eventDate,
                                      BigDecimal durationMin, BigDecimal volumeL, String source, String quality,
                                      OffsetDateTime startedAt) {
            this(zoneId, irrigationLineId, planId, eventDate, durationMin, volumeL, source, quality, startedAt, null);
        }

        public IrrigationEventRequest(UUID zoneId, UUID irrigationLineId, UUID planId, LocalDate eventDate,
                                      BigDecimal durationMin, BigDecimal volumeL, String source, String quality) {
            this(zoneId, irrigationLineId, planId, eventDate, durationMin, volumeL, source, quality, null);
        }
    }

    /** startTime (farm-local) and durationMin come together and need a line; without them hydraulics.capacity cannot check. */
    public record IrrigationPlanRequest(
            @NotNull UUID zoneId,
            UUID irrigationLineId,
            @NotNull LocalDate planDate,
            @NotNull @DecimalMin("0") BigDecimal plannedDepthMm,
            String note,
            LocalTime startTime,
            @DecimalMin("0.1") @DecimalMax("1440") BigDecimal durationMin) {
        public IrrigationPlanRequest(UUID zoneId, UUID irrigationLineId, LocalDate planDate, BigDecimal plannedDepthMm,
                                     String note) {
            this(zoneId, irrigationLineId, planDate, plannedDepthMm, note, null, null);
        }
    }

    public record PowerSupplyRequest(@NotBlank @Size(max = 40) String code, @NotBlank @Size(max = 120) String name,
                                     @NotNull LocalDate effectiveFrom, @NotNull @DecimalMin("0.1") @DecimalMax("99999999999") BigDecimal maxPowerW) {}

    public record PowerLimitRequest(@NotNull LocalDate effectiveFrom,
                                    @NotNull @DecimalMin("0.1") @DecimalMax("99999999999") BigDecimal maxPowerW) {}

    /** Rated electrical power of a pump and the supply it hangs on. A record, not a control. */
    public record PowerLoadRequest(@NotNull UUID pumpId, @NotNull LocalDate effectiveFrom,
                                   @NotNull @DecimalMin("0.1") @DecimalMax("99999999999") BigDecimal ratedPowerW) {}

    public record PowerLimitDto(UUID id, LocalDate effectiveFrom, BigDecimal maxPowerW) {}

    public record PowerLoadDto(UUID id, UUID pumpId, String pumpCode, LocalDate effectiveFrom, BigDecimal ratedPowerW) {}

    public record PowerSupplyDto(UUID id, String code, String name, List<PowerLimitDto> limits, List<PowerLoadDto> loads) {}

    public record StorageBaselineRequest(
            @NotNull UUID zoneId,
            @NotNull LocalDate asOfDate,
            @NotNull @DecimalMin("0") BigDecimal storageMm,
            @NotNull @Pattern(regexp = SOURCE_RE) String source,
            @NotNull @Pattern(regexp = "measured|imported|estimated") String quality) {}

    /** EC_e: electrical conductivity of the saturation extract, from a laboratory (not a probe's bulk EC). */
    /**
     * At least one of {@code ecEDsM} and the available N, P, K is required. Nutrients are read in {@code inputUnit}
     * (kg_ha, default, or mg_kg with depth and bulk density); P and K also need {@code pkBasis}.
     */
    public record SoilTestRequest(
            @NotNull UUID zoneId,
            @NotNull LocalDate sampleDate,
            @DecimalMin("0") @DecimalMax("999") BigDecimal ecEDsM,
            @DecimalMin("0") @DecimalMax("100000") BigDecimal availableN,
            @DecimalMin("0") @DecimalMax("100000") BigDecimal availableP,
            @DecimalMin("0") @DecimalMax("100000") BigDecimal availableK,
            @DecimalMin("0") @DecimalMax("100000") BigDecimal organicN,
            @Pattern(regexp = "kg_ha|mg_kg") String inputUnit,
            @Pattern(regexp = "elemental|oxide") String pkBasis,
            @Positive @DecimalMax("500") BigDecimal sampleDepthCm,
            @Positive @DecimalMax("3") BigDecimal bulkDensityGCm3,
            @NotNull @Pattern(regexp = SOURCE_RE) String source,
            @NotNull @Pattern(regexp = "measured|imported|estimated") String quality,
            String notes) {

        /** An EC_e-only test. */
        public SoilTestRequest(UUID zoneId, LocalDate sampleDate, BigDecimal ecEDsM, String source, String quality,
                               String notes) {
            this(zoneId, sampleDate, ecEDsM, null, null, null, null, null, null, null, null, source, quality, notes);
        }
    }

    /** Nutrients are elemental kg/ha whatever they were entered as ({@code inputUnit}, {@code pkBasis}). */
    public record SoilTestDto(UUID id, UUID zoneId, LocalDate sampleDate, BigDecimal ecEDsM,
                              BigDecimal availableNKgHa, BigDecimal availablePKgHa, BigDecimal availableKKgHa,
                              BigDecimal organicNKgHa, BigDecimal sampleDepthCm, BigDecimal bulkDensityGCm3,
                              String inputUnit, String pkBasis, String source, String quality, String notes) {}

    public record RunRequest(@NotNull UUID zoneId, @NotNull LocalDate date) {}

    public record AlertActionRequest(@Size(max = 500) String reason) {}

    public record IrrigationPlanCancelRequest(@Size(max = 500) String reason) {}

    public record IrrigationPlanRejectRequest(@NotBlank @Size(max = 500) String reason) {}

    public record IrrigationPlanReplaceRequest(
            UUID irrigationLineId,
            @NotNull LocalDate planDate,
            @NotNull @DecimalMin("0") BigDecimal plannedDepthMm,
            LocalTime startTime,
            @DecimalMin("0.1") @DecimalMax("1440") BigDecimal durationMin,
            @Size(max = 500) String note,
            @NotBlank @Size(max = 500) String reason) {}

    public record CandidateLineDto(UUID lineId, String code, BigDecimal flowLMin, BigDecimal estimatedDurationMin) {}

    public record IrrigationPlanDto(UUID id, UUID zoneId, UUID irrigationLineId, LocalDate planDate,
                                    BigDecimal plannedDepthMm, java.time.LocalTime startTime,
                                    BigDecimal durationMin, String status, String source, UUID sourceSnapshotId,
                                    String note, UUID approvedBy, OffsetDateTime approvedAt,
                                    UUID rejectedBy, OffsetDateTime rejectedAt, String rejectReason,
                                    UUID cancelledBy, OffsetDateTime cancelledAt, String cancelReason,
                                    UUID supersededByPlanId, UUID supersededBy, OffsetDateTime supersededAt,
                                    String replaceReason, List<CandidateLineDto> candidateLines) {}

    public record IrrigationEventDto(UUID id, UUID zoneId, UUID irrigationLineId, UUID planId,
                                     LocalDate eventDate, BigDecimal durationMin, BigDecimal volumeL,
                                     String source, String quality, boolean voided) {}

    public record IdDto(UUID id) {}

    // ------------------------------------------------------------------ mobile / H1 bootstrap & audit

    public record BootstrapFarmDto(UUID id, UUID organizationId, String code, String name, String timezone,
                                   String role, List<String> scopes, Map<String, Boolean> enabledModules,
                                   BigDecimal latitude, BigDecimal longitude, Integer utmSrid,
                                   String provinceCode) {}

    public record OrganizationDto(UUID id, String name, String role) {}

    public record BootstrapDto(UUID userId, String defaultLocale, OffsetDateTime serverTime,
                               List<BootstrapFarmDto> farms, List<OrganizationDto> organizations,
                               String displayName) {}

    public record UpdateProfileRequest(String displayName) {}

    public record ProfileDto(UUID userId, String displayName) {}

    public record AlertTransitionDto(UUID id, UUID alertId, String fromStatus, String toStatus,
                                     UUID actorUserId, String reason, OffsetDateTime createdAt) {}
}
