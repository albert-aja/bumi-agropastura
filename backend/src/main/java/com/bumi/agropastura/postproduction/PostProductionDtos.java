package com.bumi.agropastura.postproduction;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** DTOs for H4 post-production: bulk storage, grading, processing, CoA, recall, and bulk handoff. */
public final class PostProductionDtos {
    private PostProductionDtos() {}

    public static final String UNIT_KIND_RE = "silo|tank|cold_room|warehouse_bay";
    public static final String MOVEMENT_TYPE_RE = "deposit|withdraw|transfer_in|transfer_out|loss|adjustment";
    public static final String CONTAINER_RE = "loose|sack|drum|tanker|ibc_tote|crate|bin|other";
    public static final String PROCESS_TYPE_RE = "milling|drying|extraction|sorting|fermentation|other";
    public static final String COA_STATUS_RE = "pass|fail|pending";

    public record StorageUnitDto(
            UUID id,
            UUID farmId,
            String code,
            String name,
            String unitKind,
            BigDecimal capacityKg,
            UUID coldRoomId,
            UUID tankId,
            BigDecimal tempMinC,
            BigDecimal tempMaxC,
            BigDecimal rhMaxPct,
            BigDecimal onHandKg,
            int activeLotCount,
            BigDecimal latestTempC,
            BigDecimal latestRhPct,
            OffsetDateTime latestSensorAt,
            boolean sensorOutOfRange,
            boolean active
    ) {}

    public record StorageUnitCreateRequest(
            @NotBlank @Size(max = 40) String code,
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Pattern(regexp = UNIT_KIND_RE) String unitKind,
            @DecimalMin("0.001") BigDecimal capacityKg,
            UUID coldRoomId,
            UUID tankId,
            BigDecimal tempMinC,
            BigDecimal tempMaxC,
            @DecimalMin("0") @DecimalMax("100") BigDecimal rhMaxPct
    ) {}

    public record StorageMovementRequest(
            UUID id,
            @NotNull UUID traceLotId,
            @NotBlank @Pattern(regexp = MOVEMENT_TYPE_RE) String movementType,
            @NotNull BigDecimal quantityKg,
            OffsetDateTime movedAt,
            @Size(max = 1000) String note
    ) {}

    public record StorageSensorPointDto(
            OffsetDateTime periodStart,
            String channel,
            BigDecimal meanValue,
            BigDecimal minValue,
            BigDecimal maxValue
    ) {}

    public record GradingOutputLine(
            @NotBlank @Size(max = 40) String grade,
            @NotBlank @Pattern(regexp = CONTAINER_RE) String containerType,
            @Min(1) Integer packageCount,
            @NotNull @DecimalMin("0.001") BigDecimal quantityKg
    ) {}

    public record GradingRunDto(
            UUID id,
            UUID farmId,
            String runCode,
            UUID sourceLotId,
            String sourceLotCode,
            UUID storageUnitId,
            LocalDate gradedOn,
            BigDecimal inputKg,
            BigDecimal outputKg,
            BigDecimal rejectedKg,
            int outputCount,
            String notes
    ) {}

    public record GradingRunRequest(
            UUID id,
            @NotBlank @Size(max = 40) String runCode,
            @NotNull UUID sourceLotId,
            UUID storageUnitId,
            @NotNull LocalDate gradedOn,
            @NotNull @DecimalMin("0.001") BigDecimal inputKg,
            @DecimalMin("0") BigDecimal rejectedKg,
            @NotEmpty @Valid List<GradingOutputLine> outputs,
            @Size(max = 1000) String notes
    ) {}

    public record ProcessingInputLine(
            @NotNull UUID inputLotId,
            @NotNull @DecimalMin("0.001") BigDecimal quantityKg
    ) {}

    public record ProcessingOutputLine(
            @NotBlank @Size(max = 60) String productCode,
            @Size(max = 40) String grade,
            @Pattern(regexp = CONTAINER_RE) String containerType,
            @NotNull @DecimalMin("0.001") BigDecimal quantityKg,
            UUID storageUnitId
    ) {}

    public record ProcessingRunDto(
            UUID id,
            UUID farmId,
            String runCode,
            String processType,
            LocalDate processedOn,
            BigDecimal totalInputKg,
            BigDecimal totalOutputKg,
            BigDecimal lossKg,
            BigDecimal yieldPct,
            BigDecimal processingCostIdr,
            String currency,
            int inputCount,
            int outputCount,
            String notes
    ) {}

    public record ProcessingRunRequest(
            UUID id,
            @NotBlank @Size(max = 40) String runCode,
            @NotBlank @Pattern(regexp = PROCESS_TYPE_RE) String processType,
            @NotNull LocalDate processedOn,
            @NotNull @DecimalMin("0") BigDecimal lossKg,
            @DecimalMin("0") BigDecimal processingCostIdr,
            @NotEmpty @Valid List<ProcessingInputLine> inputs,
            @NotEmpty @Valid List<ProcessingOutputLine> outputs,
            @Size(max = 1000) String notes
    ) {}

    public record CoaRecordDto(
            UUID id,
            UUID farmId,
            String coaNumber,
            UUID traceLotId,
            String lotCode,
            String labName,
            LocalDate testedOn,
            String status,
            BigDecimal moisturePct,
            BigDecimal impuritiesPct,
            BigDecimal ffaPct,
            BigDecimal aflatoxinPpb,
            String notes,
            UUID correctsId,
            boolean voided
    ) {}

    public record CoaRequest(
            UUID id,
            @NotBlank @Size(max = 60) String coaNumber,
            @NotNull UUID traceLotId,
            @NotBlank @Size(max = 160) String labName,
            @NotNull LocalDate testedOn,
            @NotBlank @Pattern(regexp = COA_STATUS_RE) String status,
            @DecimalMin("0") @DecimalMax("100") BigDecimal moisturePct,
            @DecimalMin("0") @DecimalMax("100") BigDecimal impuritiesPct,
            @DecimalMin("0") @DecimalMax("100") BigDecimal ffaPct,
            @DecimalMin("0") BigDecimal aflatoxinPpb,
            @Size(max = 1000) String notes,
            UUID correctsId,
            Boolean voided
    ) {}

    public record RecallLotNodeDto(
            UUID lotId,
            String lotCode,
            String lotKind,
            String status,
            String direction,
            int depth,
            BigDecimal quantity,
            String uomCode,
            LocalDate harvestedOn
    ) {}

    public record RecallTraceDto(
            UUID rootLotId,
            String rootLotCode,
            List<RecallLotNodeDto> upstream,
            List<RecallLotNodeDto> downstream,
            List<String> affectedStorageCodes,
            List<String> affectedHandoffCodes,
            int coaCount
    ) {}

    public record RecallQuarantineRequest(
            @NotBlank @Size(max = 500) String reason
    ) {}

    public record BulkHandoffDto(
            UUID id,
            UUID farmId,
            String handoffCode,
            String recipientName,
            LocalDate dispatchedOn,
            String vehiclePlate,
            String sealNumber,
            String deliveryDocRef,
            BigDecimal totalWeightKg,
            UUID coaId,
            String coaNumber,
            BigDecimal totalValueIdr,
            String currency,
            String status,
            int lotCount,
            String notes
    ) {}

    public record BulkHandoffRequest(
            UUID id,
            @NotBlank @Size(max = 40) String handoffCode,
            @Size(max = 160) String recipientName,
            @NotNull LocalDate dispatchedOn,
            @Size(max = 40) String vehiclePlate,
            @Size(max = 60) String sealNumber,
            @Size(max = 80) String deliveryDocRef,
            UUID coaId,
            @DecimalMin("0") BigDecimal totalValueIdr,
            @NotEmpty @Valid List<ProcessingInputLine> lots,
            @Size(max = 1000) String notes
    ) {}

    public record PostProdSummaryDto(
            int storageUnits,
            BigDecimal totalStoredKg,
            int sensorAlertUnits,
            int gradingRuns,
            int processingRuns,
            int coaPassCount,
            int coaFailCount,
            int handoffsDispatched
    ) {}
}
