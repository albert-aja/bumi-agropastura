package com.bumi.agropastura.aquaculture;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Requests and responses of the aquaculture API. A null number is "not measured", never zero. */
public final class AquacultureDtos {

    private AquacultureDtos() {}

    public record AquaProfileDto(UUID id, UUID organizationId, String code, String name, String commodityGroup,
                                 boolean usesFeed, UUID versionId, int versionNo, LocalDate effectiveFrom,
                                 BigDecimal tempMinC, BigDecimal tempMaxC, BigDecimal doMinMgL, BigDecimal phMin,
                                 BigDecimal phMax, BigDecimal salinityMinPsu, BigDecimal salinityMaxPsu,
                                 BigDecimal nh3MaxMgL, String stockingUnit, BigDecimal maxStockingDensity,
                                 BigDecimal targetFcr, BigDecimal expectedMoistureLossPct,
                                 BigDecimal targetHarvestWeightG) {
        public AquaProfileDto(UUID id, UUID organizationId, String code, String name, String commodityGroup,
                              boolean usesFeed, UUID versionId, int versionNo, LocalDate effectiveFrom,
                              BigDecimal tempMinC, BigDecimal tempMaxC, BigDecimal doMinMgL, BigDecimal phMin,
                              BigDecimal phMax, BigDecimal salinityMinPsu, BigDecimal salinityMaxPsu,
                              BigDecimal nh3MaxMgL, String stockingUnit, BigDecimal maxStockingDensity,
                              BigDecimal targetFcr, BigDecimal expectedMoistureLossPct) {
            this(id, organizationId, code, name, commodityGroup, usesFeed, versionId, versionNo,
                    effectiveFrom, tempMinC, tempMaxC, doMinMgL, phMin, phMax, salinityMinPsu,
                    salinityMaxPsu, nh3MaxMgL, stockingUnit, maxStockingDensity, targetFcr,
                    expectedMoistureLossPct, null);
        }
    }

    public record ProfileVersionRequest(
            @NotNull LocalDate effectiveFrom,
            @DecimalMin("-5") @DecimalMax("60") BigDecimal tempMinC,
            @DecimalMin("-5") @DecimalMax("60") BigDecimal tempMaxC,
            @DecimalMin("0") @DecimalMax("50") BigDecimal doMinMgL,
            @DecimalMin("0") @DecimalMax("14") BigDecimal phMin,
            @DecimalMin("0") @DecimalMax("14") BigDecimal phMax,
            @DecimalMin("0") @DecimalMax("100") BigDecimal salinityMinPsu,
            @DecimalMin("0") @DecimalMax("100") BigDecimal salinityMaxPsu,
            @DecimalMin("0") @DecimalMax("1000") BigDecimal nh3MaxMgL,
            @Pattern(regexp = "head_per_m3|kg_per_m3|head_per_m2|kg_per_m2|kg_per_line_m")
            String stockingUnit,
            @Positive BigDecimal maxStockingDensity,
            @Positive BigDecimal targetFcr,
            @DecimalMin("0") @DecimalMax("100") BigDecimal expectedMoistureLossPct,
            @Positive BigDecimal targetHarvestWeightG) {
        public ProfileVersionRequest(
                LocalDate effectiveFrom, BigDecimal tempMinC, BigDecimal tempMaxC, BigDecimal doMinMgL,
                BigDecimal phMin, BigDecimal phMax, BigDecimal salinityMinPsu, BigDecimal salinityMaxPsu,
                BigDecimal nh3MaxMgL, String stockingUnit, BigDecimal maxStockingDensity,
                BigDecimal targetFcr, BigDecimal expectedMoistureLossPct) {
            this(effectiveFrom, tempMinC, tempMaxC, doMinMgL, phMin, phMax, salinityMinPsu,
                    salinityMaxPsu, nh3MaxMgL, stockingUnit, maxStockingDensity, targetFcr,
                    expectedMoistureLossPct, null);
        }
    }

    public record MoveProfileRequest(
            @NotNull UUID profileVersionId,
            @NotBlank @Size(max = 500) String reason) {}

    public record WaterUnitDto(UUID id, String code, String name, String unitType, String waterType,
                               BigDecimal volumeM3, BigDecimal areaM2, BigDecimal depthM, BigDecimal lineLengthM,
                               boolean active, String ownershipMode, UUID partnerId, String partnerName) {
        public WaterUnitDto(UUID id, String code, String name, String unitType, String waterType,
                            BigDecimal volumeM3, BigDecimal areaM2, BigDecimal depthM, BigDecimal lineLengthM,
                            boolean active) {
            this(id, code, name, unitType, waterType, volumeM3, areaM2, depthM, lineLengthM, active,
                    "own", null, null);
        }
    }

    public record WaterUnitRequest(
            @NotBlank @Size(max = 40) String code,
            @NotBlank @Size(max = 120) String name,
            @NotNull @Pattern(regexp = "earthen_pond|biofloc_tank|ras_tank|marine_cage|raft_rack|longline_plot")
            String unitType,
            @NotNull @Pattern(regexp = "freshwater|brackish|marine") String waterType,
            @Positive BigDecimal volumeM3,
            @Positive BigDecimal areaM2,
            @Positive BigDecimal depthM,
            @Positive BigDecimal lineLengthM,
            @Pattern(regexp = "own|inti_plasma|gaduhan") String ownershipMode,
            UUID partnerId) {
        public WaterUnitRequest(String code, String name, String unitType, String waterType,
                                BigDecimal volumeM3, BigDecimal areaM2, BigDecimal depthM, BigDecimal lineLengthM) {
            this(code, name, unitType, waterType, volumeM3, areaM2, depthM, lineLengthM, null, null);
        }
    }

    /** densityStatus: ok, exceeded, or unknown (no limit, no dimension or no stocking figure). Never a block. */
    public record AquaCohortDto(UUID id, String code, UUID waterUnitId, String waterUnitCode, String unitType,
                                String profileCode, UUID profileVersionId, int profileVersionNo,
                                String commodityGroup, boolean usesFeed, String status,
                                String cultureMode, String subSlotKey, LocalDate startDate, LocalDate endDate,
                                Long initialCount, BigDecimal initialBiomassKg, UUID originLotId,
                                LocalDate withdrawalUntilDate, boolean withdrawalActive, String densityStatus,
                                BigDecimal stockingDensity, BigDecimal maxStockingDensity, String stockingUnit,
                                LocalDate plannedHarvestOn, String waterLayer) {
        public AquaCohortDto(UUID id, String code, UUID waterUnitId, String waterUnitCode, String unitType,
                             String profileCode, UUID profileVersionId, int profileVersionNo,
                             String commodityGroup, boolean usesFeed, String status,
                             String cultureMode, String subSlotKey, LocalDate startDate, LocalDate endDate,
                             Long initialCount, BigDecimal initialBiomassKg, UUID originLotId,
                             LocalDate withdrawalUntilDate, boolean withdrawalActive, String densityStatus,
                             BigDecimal stockingDensity, BigDecimal maxStockingDensity, String stockingUnit,
                             LocalDate plannedHarvestOn) {
            this(id, code, waterUnitId, waterUnitCode, unitType, profileCode, profileVersionId, profileVersionNo,
                    commodityGroup, usesFeed, status, cultureMode, subSlotKey, startDate, endDate,
                    initialCount, initialBiomassKg, originLotId, withdrawalUntilDate, withdrawalActive,
                    densityStatus, stockingDensity, maxStockingDensity, stockingUnit, plannedHarvestOn, null);
        }
    }

    /** Null clears the planned date. */
    public record PlannedHarvestRequest(LocalDate plannedHarvestOn) {}

    public record AquaCohortRequest(
            @NotBlank @Size(max = 40) String code,
            @NotNull UUID waterUnitId,
            @NotNull UUID profileVersionId,
            @Pattern(regexp = "planned|active") String status,
            @Pattern(regexp = "monoculture|polyculture") String cultureMode,
            @Size(max = 40) String subSlotKey,
            @NotNull LocalDate startDate,
            LocalDate endDate,
            @Positive Long initialCount,
            @Positive BigDecimal initialBiomassKg,
            UUID originLotId,
            @Pattern(regexp = "surface|midwater|bottom") String waterLayer) {
        public AquaCohortRequest(String code, UUID waterUnitId, UUID profileVersionId, String status,
                                 String cultureMode, String subSlotKey, LocalDate startDate, LocalDate endDate,
                                 Long initialCount, BigDecimal initialBiomassKg, UUID originLotId) {
            this(code, waterUnitId, profileVersionId, status, cultureMode, subSlotKey, startDate, endDate,
                    initialCount, initialBiomassKg, originLotId, null);
        }
    }

    public record CohortStatusRequest(
            @NotNull @Pattern(regexp = "active|quarantined|harvested|cancelled") String status,
            LocalDate endDate) {}

    /** nh3MgL is direct unionized ammonia in mg/L NH3-N; tanMgL is Total Ammonia Nitrogen in mg/L TAN. */
    public record WaterReadingDto(UUID id, UUID waterUnitId, OffsetDateTime readingAt, BigDecimal tempC,
                                  BigDecimal doMgL, BigDecimal ph, BigDecimal salinityPsu, BigDecimal nh3MgL,
                                  BigDecimal tanMgL, BigDecimal computedNh3NMgL, String nh3Unit, String tanUnit,
                                  String source, String quality, int revision) {}

    /** quality is ignored as input when nothing was measured: the row is then 'missing'. */
    public record WaterReadingRequest(
            @NotNull OffsetDateTime readingAt,
            @DecimalMin("-5") @DecimalMax("60") BigDecimal tempC,
            @DecimalMin("0") @DecimalMax("50") BigDecimal doMgL,
            @DecimalMin("0") @DecimalMax("14") BigDecimal ph,
            @DecimalMin("0") @DecimalMax("100") BigDecimal salinityPsu,
            @DecimalMin("0") @DecimalMax("1000") BigDecimal nh3MgL,
            @DecimalMin("0") @DecimalMax("1000") BigDecimal tanMgL,
            @NotNull @Pattern(regexp = "manual|iot_sensor|lab|imported|simulated") String source,
            @Pattern(regexp = "measured|imported|estimated|missing") String quality) {}

    public record WaterQualityAnalysisDto(
            UUID waterUnitId, OffsetDateTime evaluatedAt, int freshWindowHours,
            BigDecimal tanMgL, String tanUnit,
            BigDecimal nh3NMgL, String nh3Unit,
            BigDecimal emersonPKa, BigDecimal emersonFraction, String nh3Source,
            BigDecimal standingDensity, BigDecimal maxStockingDensity, String stockingUnit,
            List<String> flags, boolean incomplete, List<String> missing,
            boolean placeholder, List<Object> trace) {}

    public record HarvestGrade(
            @NotBlank @Size(max = 40) String sizeClass,
            @NotNull @Positive BigDecimal weightKg,
            @Positive Long countQty) {}

    public record CohortEventDto(UUID id, UUID cohortId, OffsetDateTime eventAt, String eventType, Long countQty,
                                 BigDecimal weightKg, BigDecimal avgWeightG, BigDecimal moisturePct,
                                 Integer withdrawalDays, UUID referenceId, String notes, UUID correctsEventId,
                                 UUID recordedBy, boolean superseded,
                                 String stockStatus, BigDecimal requestedKg, BigDecimal issuedKg,
                                 UUID lotId, String lotCode, String lotStatus, List<HarvestGrade> grades,
                                 String lossStatus) {}

    public record CohortEventRequest(
            @NotNull OffsetDateTime eventAt,
            @NotNull @Pattern(regexp = "stocking|sampling|mortality|feeding|treatment|cutting_harvest"
                    + "|full_harvest|drying_yield")
            String eventType,
            @Positive Long countQty,
            @PositiveOrZero BigDecimal weightKg,
            @Positive BigDecimal avgWeightG,
            @DecimalMin("0") @DecimalMax("100") BigDecimal moisturePct,
            @Min(0) @Max(3650) Integer withdrawalDays,
            UUID referenceId,
            @Size(max = 2000) String notes,
            UUID correctsEventId,
            UUID itemId,
            List<@jakarta.validation.Valid HarvestGrade> grades,
            // chosen by the client so that a retry is recognised; left out of the request hash when absent
            @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
            UUID id) {}

    public record AquaLedgerLineDto(UUID ledgerId, UUID itemId, String itemCode, String itemName,
                                    BigDecimal quantity, String uomCode, UUID cohortId, String cohortCode,
                                    UUID linkedEventId, OffsetDateTime createdAt) {}

    public record AquaUnsettledFeedingDto(UUID eventId, UUID cohortId, String cohortCode, BigDecimal weightKg,
                                          BigDecimal requestedKg, BigDecimal issuedKg, String stockStatus,
                                          boolean heldStockPresent, UUID correctsEventId, UUID itemId,
                                          OffsetDateTime eventAt, List<AquaLedgerLineDto> priorLedgerLines) {}

    public record AquaUnsettledFeedingsResponse(List<AquaUnsettledFeedingDto> feedings,
                                                List<AquaLedgerLineDto> unlinkedIssues) {}

    public record AquaSettleResultDto(UUID eventId, String stockStatus, BigDecimal requestedKg,
                                      BigDecimal issuedKg, boolean heldStockPresent) {}

    /** Non-financial cohort performance. Zero money fields; missing reasons never default to 0. */
    public record CohortPerformanceDto(UUID cohortId, BigDecimal stockedKg, BigDecimal feedKg,
                                       BigDecimal harvestedKg, Long aliveCount, BigDecimal survivalPct,
                                       BigDecimal standingKg, LocalDate sampledOn, BigDecimal fcr,
                                       BigDecimal targetFcr, List<String> missing) {}

    /** Advisory biomass estimate and daily feed advice (never enters Task 6 FCR). */
    public record AquaGrowthDto(UUID cohortId, LocalDate asOfDate, LocalDate sampledOn,
                                BigDecimal estimatedAvgWeightG, BigDecimal estimatedBiomassKg,
                                BigDecimal feedAdviceKg, BigDecimal feedStockDays,
                                boolean estimate, boolean placeholderConfig, String configNotes,
                                List<String> missing) {}

    /** Append-only pond preparation activity recorded against a water unit. */
    public record PondPrepLogDto(UUID id, UUID waterUnitId, UUID previousCohortId, UUID nextCohortId,
                                 String activityType, OffsetDateTime performedAt, BigDecimal quantity,
                                 String uom, BigDecimal waterExchangePct, String notes,
                                 UUID recordedBy, OffsetDateTime createdAt) {}

    public record PondPrepLogRequest(
            @NotNull @Pattern(regexp = "drying|liming|water_exchange|fertilizing|disinfection|other")
            String activityType,
            @NotNull OffsetDateTime performedAt,
            UUID previousCohortId,
            UUID nextCohortId,
            @PositiveOrZero BigDecimal quantity,
            @Size(max = 32) String uom,
            @DecimalMin("0") @DecimalMax("100") BigDecimal waterExchangePct,
            @Size(max = 2000) String notes) {}

    /** Append-only observational (non-diagnostic) aquaculture health visit record. */
    public record AquaHealthVisitDto(
            UUID id,
            UUID waterUnitId,
            UUID cohortId,
            OffsetDateTime visitedAt,
            String visitorName,
            String visitType,
            String observations,
            String nonDiagnosticNotes,
            String recommendedActions,
            Integer treatmentWithdrawalDays,
            UUID recordedBy,
            OffsetDateTime createdAt) {}

    public record AquaHealthVisitRequest(
            UUID cohortId,
            @NotNull OffsetDateTime visitedAt,
            @NotBlank @Size(max = 160) String visitorName,
            @NotNull @Pattern(regexp = "routine_check|mortality_investigation|water_incident|treatment_followup|biosecurity|other")
            String visitType,
            @Size(max = 2000) String observations,
            @Size(max = 2000) String nonDiagnosticNotes,
            @Size(max = 2000) String recommendedActions,
            @Min(0) @Max(3650) Integer treatmentWithdrawalDays) {}
}
