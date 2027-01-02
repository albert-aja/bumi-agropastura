package com.bumi.agropastura.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CoreOpsDtos {

    private CoreOpsDtos() {
    }

    /** Every measurement is optional: blank stays missing, never 0. */
    public record ObservationRequest(@NotNull UUID id, @NotNull UUID zoneId,
                                     @DecimalMin("0") BigDecimal ecMsCm,
                                     @DecimalMin("0") @DecimalMax("14") BigDecimal ph,
                                     @DecimalMin("0") BigDecimal doMgL, BigDecimal waterTempC,
                                     @Size(max = 200) String problem,
                                     @Pattern(regexp = "low|medium|high") String severity,
                                     @Size(max = 2000) String note,
                                     @NotNull OffsetDateTime observedAt) {
    }

    public record HarvestRequest(@NotNull UUID id, @NotNull UUID zoneId,
                                 @NotNull @DecimalMin("0") @Digits(integer = 11, fraction = 3) BigDecimal quantity,
                                 @NotNull @Pattern(regexp = "kg|t|bunch|crate|piece") String uom,
                                 @Size(max = 40) String grade, @Size(max = 2000) String note,
                                 @NotNull OffsetDateTime observedAt, UUID correctsId, Boolean voided,
                                 @DecimalMin("0") @Digits(integer = 11, fraction = 3) BigDecimal rejectedQuantity,
                                 UUID batchId) {
        public HarvestRequest(UUID id, UUID zoneId, BigDecimal quantity, String uom, String grade, String note,
                              OffsetDateTime observedAt, UUID correctsId, Boolean voided) {
            this(id, zoneId, quantity, uom, grade, note, observedAt, correctsId, voided, null, null);
        }

        public HarvestRequest(UUID id, UUID zoneId, BigDecimal quantity, String uom, String grade, String note,
                              OffsetDateTime observedAt, UUID correctsId, Boolean voided,
                              BigDecimal rejectedQuantity) {
            this(id, zoneId, quantity, uom, grade, note, observedAt, correctsId, voided, rejectedQuantity, null);
        }
    }

    public record IrrigationLineDto(String id, UUID zoneId, UUID lineId, String code, String name) {
    }

    public record CropObservationDto(UUID id, UUID zoneId, BigDecimal ecMsCm, BigDecimal ph, BigDecimal doMgL,
                                     BigDecimal waterTempC, String problem, String severity, String note,
                                     OffsetDateTime observedAt) {
    }

    public record HarvestReportDto(UUID id, UUID zoneId, BigDecimal quantity, String uom, String grade, String note,
                                   OffsetDateTime observedAt) {
    }

    public record CropStageForecastDto(String stage, LocalDate expectedOn) {
    }

    public record CropStageTimelineDto(UUID zoneId, String zoneCode, String zoneName, UUID cropProfileVersionId,
                                       String cropCode, String currentStage, LocalDate batchStartDate,
                                       LocalDate stageUpdatedOn, List<String> lifecycle,
                                       Map<String, Integer> durationsDays, List<CropStageForecastDto> upcoming) {
    }

    public record CropStageDurationRequest(@NotNull UUID cropProfileVersionId, @NotBlank String stage,
                                           @NotNull @Min(1) @Max(730) Integer durationDays) {
    }

    public record PenRequest(@NotBlank @Size(max = 40) String code, @NotBlank @Size(max = 100) String name,
                             boolean quarantine, @Positive Integer capacity,
                             @Positive BigDecimal areaM2) {
    }

    public record PenDto(UUID id, String code, String name, boolean quarantine, Integer capacity, BigDecimal areaM2) {
    }

    public record PenAreaRequest(@NotNull @Positive BigDecimal areaM2) {
    }

    public record FaunaThiSummary(UUID runId, LocalDate date, String status, Double maxThi, Double meanThi,
                                  Integer hoursMild, Integer hoursCritical) {
    }

    public record FaunaStockingSummary(UUID runId, LocalDate date, String status, Integer totalHeads,
                                       Double utilizationRatio) {
    }

    /**
     * Latest fauna.ration figures of a herd (null = not computed) and the codes of its open ration alerts. The
     * nutrient figures come only from a version 2 run; {@code energy*} is MJ ME or kg TDN as {@code energyBasis} says.
     */
    public record GroupAnalyticsDto(UUID groupId, UUID runId, LocalDate date, String status, Double expectedFeedKg,
                                    Double actualFeedKg, Double fcr, Double runwayDays, List<String> activeCodes,
                                    Integer moduleVersion, Double dmiKg, Double targetDmiKg, Double cpKg,
                                    Double targetCpKg, Double cpPctDm, String energyBasis, Double energy,
                                    Double targetEnergy) {
    }

    public record PenHeatForecastWarningDto(LocalDate forecastDate, String code, String severity,
                                            Double projectedThi, Double heatIndexC, Double tempMaxC,
                                            Double rhMeanPct, Double rainMm, Double thresholdThi,
                                            boolean isPlaceholder, List<String> species) {
    }

    public record PenAnalyticsDto(UUID penId, String code, String name, BigDecimal areaM2, FaunaThiSummary thi,
                                  FaunaStockingSummary stocking, Boolean sensorAttached,
                                  PenHeatForecastWarningDto forecastWarning) {
    }

    public record GroupRequest(@NotBlank @Size(max = 40) String code, @NotBlank @Size(max = 100) String name,
                               @NotBlank @Pattern(regexp = "cattle|buffalo|goat|sheep|pig|poultry|fish|bee|other")
                               String species,
                               @NotNull UUID penId, @NotNull @PositiveOrZero Integer initialHead,
                               @Pattern(regexp = "own|inti_plasma|gaduhan") String ownershipMode,
                               UUID partnerId,
                               LocalDate placedOn,
                               LocalDate hatchSetOn) {
        public GroupRequest(String code, String name, String species, UUID penId, Integer initialHead) {
            this(code, name, species, penId, initialHead, null, null, null, null);
        }

        public GroupRequest(String code, String name, String species, UUID penId, Integer initialHead,
                            String ownershipMode, UUID partnerId) {
            this(code, name, species, penId, initialHead, ownershipMode, partnerId, null, null);
        }
    }

    public record GroupDatesRequest(LocalDate placedOn, LocalDate hatchSetOn) {
    }

    public record GroupDto(UUID id, String code, String name, String species, UUID penId, long headCount,
                           boolean quarantined, OffsetDateTime withdrawalUntil,
                           String ownershipMode, UUID partnerId, String partnerName,
                           LocalDate placedOn, LocalDate hatchSetOn, Integer ageDays, Integer placedAgeDays,
                           LocalDate closedOn) {
        public GroupDto(UUID id, String code, String name, String species, UUID penId, long headCount,
                        boolean quarantined, OffsetDateTime withdrawalUntil) {
            this(id, code, name, species, penId, headCount, quarantined, withdrawalUntil, "own", null, null,
                    null, null, null, null, null);
        }

        public GroupDto(UUID id, String code, String name, String species, UUID penId, long headCount,
                        boolean quarantined, OffsetDateTime withdrawalUntil,
                        String ownershipMode, UUID partnerId, String partnerName) {
            this(id, code, name, species, penId, headCount, quarantined, withdrawalUntil,
                    ownershipMode, partnerId, partnerName, null, null, null, null, null);
        }
    }

    /** A null {@code placedOn} clears the placement; a null age counts as 0 (placed at hatch or birth). */
    public record GroupPlacementRequest(LocalDate placedOn, @Min(0) @Max(1000) Integer placedAgeDays) {
    }

    public record LivestockEventRequest(
            @NotNull UUID id,
            @NotBlank @Pattern(regexp = "feeding|weighing|health|treatment|vaccination|birth|mortality|movement|output")
            String type,
            @Positive Integer head, @DecimalMin("0") BigDecimal quantity,
            @Pattern(regexp = "kg|l|piece|head") String uom, @Size(max = 200) String item,
            @Pattern(regexp = "milk|egg|wool|honey|beeswax|live_animal") String product, UUID toPenId,
            @Min(0) @Max(3650) Integer withdrawalDays, @Size(max = 2000) String note,
            @NotNull OffsetDateTime observedAt,
            /* a tagged animal that died or was sold (head is then 1), or the hive of a honey or beeswax harvest */
            UUID animalId,
            UUID invLotId,
            UUID invLedgerId,
            UUID itemId) {
        public LivestockEventRequest(UUID id, String type, Integer head, BigDecimal quantity, String uom,
                                     String item, String product, UUID toPenId, Integer withdrawalDays,
                                     String note, OffsetDateTime observedAt, UUID animalId) {
            this(id, type, head, quantity, uom, item, product, toPenId, withdrawalDays, note, observedAt,
                    animalId, null, null, null);
        }

        public LivestockEventRequest(UUID id, String type, Integer head, BigDecimal quantity, String uom,
                                     String item, String product, UUID toPenId, Integer withdrawalDays,
                                     String note, OffsetDateTime observedAt, UUID animalId,
                                     UUID invLotId, UUID invLedgerId) {
            this(id, type, head, quantity, uom, item, product, toPenId, withdrawalDays, note, observedAt,
                    animalId, invLotId, invLedgerId, null);
        }
    }

    public record QuarantineRequest(@NotBlank @Size(max = 500) String reason, @NotNull OffsetDateTime at) {
    }

    public record ReleaseRequest(@NotNull OffsetDateTime at) {
    }

    public record TreatmentRequest(@NotBlank @Size(max = 200) String productName, UUID inventoryItemId,
                                   @NotNull OffsetDateTime appliedAt,
                                   @jakarta.validation.constraints.Min(0)
                                   @jakarta.validation.constraints.Max(3650) Integer phiDays,
                                   @Size(max = 2000) String notes,
                                   UUID invLotId,
                                   UUID invLedgerId,
                                   @Positive BigDecimal quantityUsed,
                                   @Size(max = 20) String uomCode,
                                   java.util.Map<String, Boolean> ppeChecklist,
                                   @jakarta.validation.constraints.DecimalMin("0")
                                   @jakarta.validation.constraints.DecimalMax("8760") BigDecimal reiHours,
                                   UUID productVersionId,
                                   Boolean deductStock) {
        public TreatmentRequest(String productName, UUID inventoryItemId, OffsetDateTime appliedAt,
                                Integer phiDays, String notes) {
            this(productName, inventoryItemId, appliedAt, phiDays, notes, null, null, null, null, null, null, null, null);
        }
        public TreatmentRequest(String productName, UUID inventoryItemId, OffsetDateTime appliedAt,
                                Integer phiDays, String notes, UUID invLotId, UUID invLedgerId,
                                BigDecimal quantityUsed, String uomCode,
                                java.util.Map<String, Boolean> ppeChecklist, BigDecimal reiHours) {
            this(productName, inventoryItemId, appliedAt, phiDays, notes, invLotId, invLedgerId,
                    quantityUsed, uomCode, ppeChecklist, reiHours, null, null);
        }
        public TreatmentRequest(String productName, UUID inventoryItemId, OffsetDateTime appliedAt,
                                Integer phiDays, String notes, UUID invLotId, UUID invLedgerId,
                                BigDecimal quantityUsed, String uomCode) {
            this(productName, inventoryItemId, appliedAt, phiDays, notes, invLotId, invLedgerId,
                    quantityUsed, uomCode, null, null, null, null);
        }
        public TreatmentRequest(String productName, UUID inventoryItemId, OffsetDateTime appliedAt,
                                Integer phiDays, String notes, UUID invLotId, UUID invLedgerId,
                                BigDecimal quantityUsed, String uomCode,
                                java.util.Map<String, Boolean> ppeChecklist, BigDecimal reiHours,
                                UUID productVersionId) {
            this(productName, inventoryItemId, appliedAt, phiDays, notes, invLotId, invLedgerId,
                    quantityUsed, uomCode, ppeChecklist, reiHours, productVersionId, null);
        }
    }

    public record TreatmentDto(UUID id, UUID zoneId, String productName, OffsetDateTime appliedAt,
                               java.time.LocalDate appliedDate, int phiDays, java.time.LocalDate phiUntilDate,
                               String notes, UUID invLotId, String invLotCode, UUID invLedgerId,
                               BigDecimal quantityUsed, String uomCode,
                               java.util.Map<String, Boolean> ppeChecklist,
                               BigDecimal reiHours,
                               OffsetDateTime reentryAllowedAt,
                               boolean reiActive,
                               UUID productVersionId,
                               String modeOfActionGroup,
                               com.bumi.agropastura.cropprotection.CropProtectionDtos.RotationWarningDto rotationWarning) {
        public TreatmentDto(UUID id, UUID zoneId, String productName, OffsetDateTime appliedAt,
                            java.time.LocalDate appliedDate, int phiDays, java.time.LocalDate phiUntilDate,
                            String notes, UUID invLotId, String invLotCode, UUID invLedgerId,
                            BigDecimal quantityUsed, String uomCode) {
            this(id, zoneId, productName, appliedAt, appliedDate, phiDays, phiUntilDate, notes,
                    invLotId, invLotCode, invLedgerId, quantityUsed, uomCode, null, null, null, false, null, null, null);
        }
        public TreatmentDto(UUID id, UUID zoneId, String productName, OffsetDateTime appliedAt,
                            java.time.LocalDate appliedDate, int phiDays, java.time.LocalDate phiUntilDate,
                            String notes, UUID invLotId, String invLotCode, UUID invLedgerId,
                            BigDecimal quantityUsed, String uomCode,
                            java.util.Map<String, Boolean> ppeChecklist,
                            BigDecimal reiHours,
                            OffsetDateTime reentryAllowedAt,
                            boolean reiActive) {
            this(id, zoneId, productName, appliedAt, appliedDate, phiDays, phiUntilDate, notes,
                    invLotId, invLotCode, invLedgerId, quantityUsed, uomCode,
                    ppeChecklist, reiHours, reentryAllowedAt, reiActive, null, null, null);
        }
        public TreatmentDto(UUID id, UUID zoneId, String productName, OffsetDateTime appliedAt,
                            java.time.LocalDate appliedDate, int phiDays, java.time.LocalDate phiUntilDate,
                            String notes, UUID invLotId, String invLotCode, UUID invLedgerId,
                            BigDecimal quantityUsed, String uomCode,
                            java.util.Map<String, Boolean> ppeChecklist,
                            BigDecimal reiHours,
                            OffsetDateTime reentryAllowedAt,
                            boolean reiActive,
                            UUID productVersionId) {
            this(id, zoneId, productName, appliedAt, appliedDate, phiDays, phiUntilDate, notes,
                    invLotId, invLotCode, invLedgerId, quantityUsed, uomCode,
                    ppeChecklist, reiHours, reentryAllowedAt, reiActive, productVersionId, null, null);
        }
    }

    public record TreatmentListDto(java.time.LocalDate activePhiUntilDate, List<TreatmentDto> treatments) {
    }

    public record LivestockEventDto(UUID id, String type, Integer head, BigDecimal quantity, String uom, String item,
                                    String product, UUID fromPenId, UUID toPenId, Integer withdrawalDays, String note,
                                    OffsetDateTime observedAt, UUID recordedBy, UUID animalId,
                                    UUID invLotId, UUID invLedgerId,
                                    String lossStatus) {
    }

    public record QuarantineHoldDto(UUID id, String reason, OffsetDateTime startsAt, OffsetDateTime releasedAt,
                                    UUID createdBy, UUID releasedBy) {
    }
}
