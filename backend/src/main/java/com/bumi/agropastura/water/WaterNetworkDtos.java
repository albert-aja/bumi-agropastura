package com.bumi.agropastura.water;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Wire DTOs for the Unified Water-Network Model API (advisory only; zero control endpoints). */
public final class WaterNetworkDtos {
    private WaterNetworkDtos() {}

    public static final String WATER_SOURCE_TYPE_RE =
            "river_intake|reservoir|borehole|well|pond|canal_intake|rainwater_tank|municipal|other";
    public static final String WATER_SOURCE_STATUS_RE = "planned|active|seasonal|inactive|retired";
    public static final String NODE_KIND_RE =
            "water_source|reservoir|storage|pump|manifold|junction|outlet|zone_intake|drainage_outfall";
    public static final String LINKED_TABLE_RE =
            "water_sources|pumps|manifolds|irrigation_lines|zones|spatial_assets";
    public static final String EDGE_KIND_RE =
            "intake_pipe|main_line|sub_main|canal|lateral_line|distribution|drainage_channel|gravity_feed";
    public static final String STATUS_RE = "planned|active|inactive|retired";

    // ------------------------------------------------------------------ unified graph read

    public record WaterNetworkNodeDto(
            UUID id,
            UUID farmId,
            String nodeKind,
            String code,
            String name,
            String linkedTable,
            UUID linkedId,
            UUID spatialAssetId,
            BigDecimal elevationM,
            String status,
            String operationalStatus,
            BigDecimal ratedFlowLMin,
            BigDecimal ratedPowerW,
            UUID powerSupplyId,
            Map<String, Object> geometry,
            BigDecimal centroidLon,
            BigDecimal centroidLat,
            Map<String, Object> metadata
    ) {}

    public record WaterNetworkEdgeDto(
            UUID id,
            UUID farmId,
            String code,
            String name,
            String edgeKind,
            UUID fromNodeId,
            UUID toNodeId,
            UUID linkedIrrigationLineId,
            String linkedLineCode,
            String linkedLineName,
            BigDecimal lineFlowRateLMin,
            BigDecimal nominalPressureKpa,
            UUID spatialAssetId,
            BigDecimal diameterMm,
            BigDecimal ratedFlowLMin,
            BigDecimal allocationFraction,
            String status,
            String operationalStatus,
            Map<String, Object> geometry,
            BigDecimal lengthM,
            Map<String, Object> metadata
    ) {}

    public record WaterNetworkZoneLinkDto(
            UUID id,
            UUID farmId,
            UUID zoneId,
            String zoneCode,
            String zoneName,
            UUID irrigationLineId,
            String lineCode,
            String lineName,
            BigDecimal allocationFraction
    ) {}

    // ------------------------------------------------------------------ validation report

    public record WaterNetworkValidationIssueDto(
            String code,
            String severity,
            String entityType,
            UUID entityId,
            String message
    ) {}

    public record WaterNetworkValidationDto(
            UUID farmId,
            int waterSourceCount,
            int nodeCount,
            int edgeCount,
            int zoneLinkCount,
            int cycleCount,
            int orphanNodeCount,
            int orphanLineCount,
            int disconnectedZoneCount,
            int unplacedAssetCount,
            int driftCount,
            List<WaterNetworkValidationIssueDto> issues
    ) {}

    // ------------------------------------------------------------------ mutation requests

    public record WaterSourceWriteRequest(
            @NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 200) String name,
            @NotBlank @Pattern(regexp = WATER_SOURCE_TYPE_RE) String sourceType,
            @DecimalMin("0") BigDecimal capacityM3,
            @DecimalMin("0") BigDecimal reliableFlowLMin,
            @Pattern(regexp = WATER_SOURCE_STATUS_RE) String status,
            Map<String, Object> geometry,
            Integer sourceSrid,
            @Size(max = 500) String changeReason,
            Map<String, Object> metadata
    ) {}

    public record WaterNodeWriteRequest(
            @NotBlank @Pattern(regexp = NODE_KIND_RE) String nodeKind,
            @NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 200) String name,
            @Pattern(regexp = LINKED_TABLE_RE) String linkedTable,
            UUID linkedId,
            BigDecimal elevationM,
            @DecimalMin(value = "0", inclusive = false) BigDecimal ratedFlowLMin,
            @Pattern(regexp = STATUS_RE) String status,
            Map<String, Object> geometry,
            Integer sourceSrid,
            @Size(max = 500) String changeReason,
            Map<String, Object> metadata
    ) {}

    public record WaterEdgeWriteRequest(
            @NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 200) String name,
            @NotBlank @Pattern(regexp = EDGE_KIND_RE) String edgeKind,
            @NotNull UUID fromNodeId,
            @NotNull UUID toNodeId,
            UUID linkedIrrigationLineId,
            Boolean createIrrigationLine,
            @DecimalMin(value = "0", inclusive = false) BigDecimal diameterMm,
            @DecimalMin(value = "0", inclusive = false) BigDecimal ratedFlowLMin,
            @DecimalMin(value = "0", inclusive = false) @DecimalMax("1") BigDecimal allocationFraction,
            @Pattern(regexp = STATUS_RE) String status,
            Map<String, Object> geometry,
            Integer sourceSrid,
            @Size(max = 500) String changeReason,
            Map<String, Object> metadata
    ) {}

    public record WaterZoneLinkWriteRequest(
            @NotNull UUID zoneId,
            @NotNull UUID irrigationLineId,
            @NotNull @DecimalMin(value = "0", inclusive = false) @DecimalMax("1") BigDecimal allocationFraction
    ) {}

    public record WaterDeleteResultDto(
            UUID id,
            String action,
            String status
    ) {}
}
