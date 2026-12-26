package com.bumi.agropastura.gis.dto;

import jakarta.validation.constraints.*;

import java.time.LocalDate;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Wire types for Geospatial Intelligence & Farm Digital Twin APIs. */
public final class GisDtos {
    private GisDtos() {}

    public static final String SUBJECT_TYPE_RE = "farm|block|zone|hierarchy_node|spatial_asset";
    public static final String NODE_TYPE_RE = "farm|estate|sub_estate|division|block|plot|zone|agricultural_zone";
    public static final String NODE_LINKED_TABLE_RE = "farms|blocks|zones";
    public static final String ASSET_CATEGORY_RE =
            "warehouse|water_source|reservoir|water_storage|irrigation_canal|pipeline|pump_station|" +
            "manifold_node|irrigation_line|irrigation_outlet|irrigation_zone|drainage_channel|road|sensor_station|custom";
    public static final String ASSET_LINKED_TABLE_RE = "pumps|manifolds|irrigation_lines|devices|zones";
    public static final String ASSET_STATUS_RE = "planned|active|inactive|retired";
    public static final String SOURCE_TYPE_RE =
            "manual_draw|import_geojson|import_gpkg|import_shp|import_kml|import_csv|qgis_sync|gps_survey|revert";
    public static final String LAYER_GROUP_RE = "boundary|agronomy|irrigation|terrain|satellite|asset|flora";
    public static final String LAYER_SOURCE_KIND_RE = "mvt_vector|geojson|raster_xyz|cog_tile|wms";

    // ------------------------------------------------------------------ summary

    public record GisSummaryDto(
            UUID farmId,
            Integer utmSrid,
            boolean enforceNonOverlappingZones,
            List<Double> bbox,
            Map<String, Long> featureCounts,
            int layerCount
    ) {}

    // ------------------------------------------------------------------ hierarchy

    public record HierarchyNodeDto(
            UUID id,
            UUID farmId,
            UUID parentId,
            String nodeType,
            String code,
            String name,
            String linkedTable,
            UUID linkedId,
            Map<String, Object> metadata,
            boolean active
    ) {}

    public record HierarchyNodeCreateRequest(
            UUID parentId,
            @NotBlank @Pattern(regexp = NODE_TYPE_RE) String nodeType,
            @NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 200) String name,
            @Pattern(regexp = NODE_LINKED_TABLE_RE) String linkedTable,
            UUID linkedId,
            Map<String, Object> metadata
    ) {}

    // ------------------------------------------------------------------ spatial assets

    public record SpatialAssetDto(
            UUID id,
            UUID farmId,
            UUID hierarchyNodeId,
            String assetCategory,
            String code,
            String name,
            String linkedTable,
            UUID linkedId,
            Map<String, Object> attributes,
            String status,
            OffsetDateTime createdAt
    ) {}

    public record SpatialAssetCreateRequest(
            UUID hierarchyNodeId,
            @NotBlank @Pattern(regexp = ASSET_CATEGORY_RE) String assetCategory,
            @NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 200) String name,
            @Pattern(regexp = ASSET_LINKED_TABLE_RE) String linkedTable,
            UUID linkedId,
            Map<String, Object> attributes,
            @Pattern(regexp = ASSET_STATUS_RE) String status,
            Map<String, Object> geometry,
            Integer sourceSrid,
            @Pattern(regexp = SOURCE_TYPE_RE) String sourceType
    ) {}

    // ------------------------------------------------------------------ feature versions

    public record FeatureVersionDto(
            UUID id,
            UUID farmId,
            String subjectType,
            UUID subjectId,
            int version,
            boolean current,
            String validDuring,
            Map<String, Object> geometry,
            String geomType,
            int sourceSrid,
            Integer calcSrid,
            BigDecimal areaM2,
            BigDecimal perimeterM,
            BigDecimal lengthM,
            BigDecimal centroidLon,
            BigDecimal centroidLat,
            String sourceType,
            UUID importId,
            String changeReason,
            UUID createdBy,
            OffsetDateTime createdAt,
            BigDecimal areaDiscrepancyPct
    ) {}

    public record FeatureVersionCreateRequest(
            @NotNull Map<String, Object> geometry,
            Integer sourceSrid,
            @Pattern(regexp = SOURCE_TYPE_RE) String sourceType,
            @Size(max = 500) String changeReason
    ) {}

    public record ZoneAreaSyncResultDto(
            UUID zoneId,
            BigDecimal previousAreaM2,
            BigDecimal newAreaM2,
            UUID featureVersionId
    ) {}

    // ------------------------------------------------------------------ layers

    public record SpatialLayerDto(
            UUID id,
            UUID farmId,
            String code,
            String nameKey,
            String layerGroup,
            String sourceKind,
            Map<String, Object> styleJson,
            int zOrder,
            boolean defaultVisible,
            int minZoom,
            int maxZoom
    ) {}

    public record SpatialLayerUpsertRequest(
            @NotBlank @Size(max = 64) @Pattern(regexp = "[a-z0-9_\\-]+") String code,
            @NotBlank @Size(max = 128) String nameKey,
            @NotBlank @Pattern(regexp = LAYER_GROUP_RE) String layerGroup,
            @NotBlank @Pattern(regexp = LAYER_SOURCE_KIND_RE) String sourceKind,
            Map<String, Object> styleJson,
            Integer zOrder,
            Boolean defaultVisible,
            @Min(0) @Max(22) Integer minZoom,
            @Min(0) @Max(22) Integer maxZoom
    ) {}

    // ------------------------------------------------------------------ measure & search

    public record MeasureRequest(
            @NotNull Map<String, Object> geometry,
            Integer sourceSrid
    ) {}

    public record MeasureResultDto(
            String geomType,
            Integer calcSrid,
            String method,
            BigDecimal areaM2,
            BigDecimal areaHa,
            BigDecimal perimeterM,
            BigDecimal lengthM
    ) {}

    public record SpatialSearchResultDto(
            String subjectType,
            UUID subjectId,
            String code,
            String name,
            String category,
            BigDecimal centroidLon,
            BigDecimal centroidLat,
            BigDecimal areaM2
    ) {}

    // ------------------------------------------------------------------ import / export

    public record ImportValidationIssueDto(
            int featureIndex,
            String severity,
            String code,
            String message
    ) {}

    public record ImportSummaryDto(
            UUID id,
            UUID farmId,
            String fileName,
            String format,
            Integer detectedSrid,
            String targetType,
            String status,
            int featureCount,
            int validCount,
            int errorCount,
            List<ImportValidationIssueDto> validationReport,
            UUID uploadedBy,
            OffsetDateTime committedAt,
            OffsetDateTime revertedAt,
            OffsetDateTime createdAt,
            List<Map<String, Object>> previewFeatures
    ) {}

    public record ImportCommitRequest(
            String codeField,
            String nameField,
            String categoryField,
            boolean linkExistingByCode,
            boolean updateExistingGeometry,
            @Pattern(regexp = ASSET_CATEGORY_RE) String defaultCategory,
            @Size(max = 500) String changeReason,
            UUID newZoneSoilProfileVersionId
    ) {
        public ImportCommitRequest(String codeField, String nameField, String categoryField,
                                   boolean linkExistingByCode, boolean updateExistingGeometry,
                                   String defaultCategory, String changeReason) {
            this(codeField, nameField, categoryField, linkExistingByCode, updateExistingGeometry,
                    defaultCategory, changeReason, null);
        }
    }

    // ------------------------------------------------------------------ Phase 3: hydraulics & Flora spatial

    public static final String WATER_SOURCE_TYPE_RE =
            "river_intake|reservoir|borehole|well|pond|canal_intake|rainwater_tank|municipal|other";
    public static final String WATER_SOURCE_STATUS_RE = "planned|active|seasonal|inactive|retired";
    public static final String HYDRAULIC_NODE_KIND_RE =
            "water_source|reservoir|storage|pump|manifold|junction|outlet|zone_intake|drainage_outfall";
    public static final String HYDRAULIC_LINKED_TABLE_RE =
            "water_sources|pumps|manifolds|irrigation_lines|zones|spatial_assets";
    public static final String HYDRAULIC_EDGE_KIND_RE =
            "intake_pipe|main_line|sub_main|canal|lateral_line|distribution|drainage_channel|gravity_feed";
    public static final String HYDRAULIC_STATUS_RE = "planned|active|inactive|retired";

    public record WaterSourceDto(
            UUID id,
            UUID farmId,
            String code,
            String name,
            String sourceType,
            BigDecimal capacityM3,
            BigDecimal reliableFlowLMin,
            String status,
            UUID spatialAssetId,
            Map<String, Object> metadata,
            OffsetDateTime createdAt
    ) {}

    public record WaterSourceCreateRequest(
            @NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 200) String name,
            @NotBlank @Pattern(regexp = WATER_SOURCE_TYPE_RE) String sourceType,
            @DecimalMin("0") BigDecimal capacityM3,
            @DecimalMin("0") BigDecimal reliableFlowLMin,
            @Pattern(regexp = WATER_SOURCE_STATUS_RE) String status,
            UUID spatialAssetId,
            Map<String, Object> metadata
    ) {}

    /** A live (OPEN or ACKNOWLEDGED) alert shown on the part of the network it is about. */
    public record HydraulicAlertDto(
            UUID id,
            String code,
            String severity,
            String status,
            String message,
            LocalDate lastSeenDate
    ) {}

    public record HydraulicNodeDto(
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
            Map<String, Object> geometry,
            BigDecimal centroidLon,
            BigDecimal centroidLat,
            Map<String, Object> metadata,
            List<HydraulicAlertDto> alerts
    ) {}

    public record HydraulicNodeCreateRequest(
            @NotBlank @Pattern(regexp = HYDRAULIC_NODE_KIND_RE) String nodeKind,
            @NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 200) String name,
            @Pattern(regexp = HYDRAULIC_LINKED_TABLE_RE) String linkedTable,
            UUID linkedId,
            UUID spatialAssetId,
            BigDecimal elevationM,
            @Pattern(regexp = HYDRAULIC_STATUS_RE) String status,
            Map<String, Object> metadata
    ) {}

    public record HydraulicEdgeDto(
            UUID id,
            UUID farmId,
            String code,
            String name,
            String edgeKind,
            UUID fromNodeId,
            UUID toNodeId,
            UUID linkedIrrigationLineId,
            UUID spatialAssetId,
            BigDecimal diameterMm,
            BigDecimal ratedFlowLMin,
            BigDecimal allocationFraction,
            String status,
            Map<String, Object> geometry,
            Map<String, Object> metadata,
            List<HydraulicAlertDto> alerts
    ) {}

    public record HydraulicEdgeCreateRequest(
            @NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 200) String name,
            @NotBlank @Pattern(regexp = HYDRAULIC_EDGE_KIND_RE) String edgeKind,
            @NotNull UUID fromNodeId,
            @NotNull UUID toNodeId,
            UUID linkedIrrigationLineId,
            UUID spatialAssetId,
            @DecimalMin(value = "0", inclusive = false) BigDecimal diameterMm,
            @DecimalMin(value = "0", inclusive = false) BigDecimal ratedFlowLMin,
            @DecimalMin(value = "0", inclusive = false) @DecimalMax("1") BigDecimal allocationFraction,
            @Pattern(regexp = HYDRAULIC_STATUS_RE) String status,
            Map<String, Object> metadata
    ) {}

    public record HydraulicNetworkDto(
            UUID farmId,
            List<WaterSourceDto> waterSources,
            List<HydraulicNodeDto> nodes,
            List<HydraulicEdgeDto> edges,
            List<UUID> connectedZoneIds,
            List<UUID> unconnectedZoneIds
    ) {}

    public record HydraulicTraceDto(
            UUID farmId,
            UUID rootNodeId,
            String direction,
            List<UUID> upstreamNodeIds,
            List<UUID> downstreamNodeIds,
            List<UUID> traversedEdgeIds,
            List<UUID> reachedZoneIds
    ) {}

    public record FloraZoneSpatialDto(
            UUID zoneId,
            String code,
            String name,
            BigDecimal areaM2,
            BigDecimal gisAreaM2,
            boolean hasGeometry,
            UUID featureVersionId,
            BigDecimal centroidLon,
            BigDecimal centroidLat,
            Map<String, Object> geometry,
            UUID snapshotId,
            UUID runId,
            java.time.LocalDate snapshotDate,
            String waterStatus,
            BigDecimal openingMm,
            BigDecimal closingMm,
            BigDecimal plannedIrrigationMm,
            BigDecimal actualIrrigationMm,
            BigDecimal effectiveIrrigationMm,
            BigDecimal planActualDeltaMm,
            BigDecimal effectiveEfficiencyPct,
            boolean hydraulicallyConnected,
            int connectedWaterSourceCount
    ) {}

    public record FloraSpatialSummaryDto(
            UUID farmId,
            java.time.LocalDate asOfDate,
            String metricDateMode,
            int totalZones,
            int mappedZones,
            int connectedZones,
            int zonesWithSnapshot,
            Map<String, Long> statusCounts,
            BigDecimal totalPlannedMm,
            BigDecimal totalActualMm,
            BigDecimal totalEffectiveMm,
            List<UUID> deficitZoneIds,
            List<UUID> coverageGapZoneIds,
            List<FloraZoneSpatialDto> zones
    ) {}

    // ------------------------------------------------------------------ Phase 4: terrain & environmental intelligence

    public static final String TERRAIN_DATASET_KIND_RE = "dem|elevation|slope|aspect|drainage|flow_accumulation";
    public static final String TERRAIN_PROVIDER_RE =
            "copernicus_glo30|srtm_30m|demnas_id|drone_photogrammetry|lidar|geotiff_upload|ascii_grid_upload|survey_points|other";
    public static final String TERRAIN_FORMAT_RE = "geotiff|cog|ascii_grid|csv_grid|xyz_tiles|wms";
    public static final String TERRAIN_STATUS_RE = "draft|active|superseded|archived";

    public record TerrainDatasetDto(
            UUID id,
            UUID farmId,
            String code,
            String name,
            String datasetKind,
            String sourceProvider,
            String format,
            int sourceSrid,
            String verticalDatum,
            BigDecimal resolutionM,
            BigDecimal minElevationM,
            BigDecimal maxElevationM,
            String sourceUri,
            String tileUrlTemplate,
            String status,
            Map<String, Object> metadata,
            OffsetDateTime createdAt
    ) {}

    public record TerrainDatasetCreateRequest(
            @NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 200) String name,
            @NotBlank @Pattern(regexp = TERRAIN_DATASET_KIND_RE) String datasetKind,
            @NotBlank @Pattern(regexp = TERRAIN_PROVIDER_RE) String sourceProvider,
            @NotBlank @Pattern(regexp = TERRAIN_FORMAT_RE) String format,
            Integer sourceSrid,
            @Size(max = 32) String verticalDatum,
            @DecimalMin(value = "0", inclusive = false) BigDecimal resolutionM,
            BigDecimal minElevationM,
            BigDecimal maxElevationM,
            @Size(max = 1000) String sourceUri,
            @Size(max = 1000) String tileUrlTemplate,
            @Pattern(regexp = TERRAIN_STATUS_RE) String status,
            Map<String, Object> metadata
    ) {}

    public record SpatialProcessingRunDto(
            UUID id,
            UUID farmId,
            String pipelineKey,
            String pipelineVersion,
            UUID sourceDatasetId,
            String status,
            int attemptCount,
            int maxAttempts,
            Map<String, Object> configJson,
            Map<String, Object> resultSummary,
            String errorDetail,
            UUID requestedBy,
            OffsetDateTime startedAt,
            OffsetDateTime finishedAt,
            OffsetDateTime createdAt
    ) {}

    public record TerrainRunCreateRequest(
            @NotNull UUID datasetId,
            Map<String, Object> configJson
    ) {}

    public record ZoneTerrainStatDto(
            UUID id,
            UUID farmId,
            UUID runId,
            UUID terrainDatasetId,
            UUID zoneId,
            String code,
            String name,
            UUID spatialFeatureVersionId,
            boolean current,
            BigDecimal centroidLon,
            BigDecimal centroidLat,
            Map<String, Object> geometry,
            BigDecimal elevationMinM,
            BigDecimal elevationMaxM,
            BigDecimal elevationMeanM,
            BigDecimal elevationReliefM,
            BigDecimal slopeMeanDeg,
            BigDecimal slopeMaxDeg,
            BigDecimal slopeMeanPct,
            String slopeClass,
            BigDecimal aspectMeanDeg,
            String aspectCardinal,
            BigDecimal twiMean,
            BigDecimal twiMax,
            BigDecimal flowAccumulationMax,
            String drainageClass,
            String runoffRiskClass,
            int sampleCount,
            String samplingMethod,
            OffsetDateTime createdAt
    ) {}

    public record FarmTerrainSummaryDto(
            UUID farmId,
            UUID activeDatasetId,
            String activeDatasetCode,
            String activeTileUrlTemplate,
            UUID activeRunId,
            int totalZones,
            int analyzedZones,
            BigDecimal elevationMinM,
            BigDecimal elevationMaxM,
            BigDecimal elevationMeanM,
            BigDecimal slopeMeanDeg,
            Map<String, Long> slopeClassCounts,
            Map<String, Long> drainageClassCounts,
            Map<String, Long> runoffRiskCounts,
            List<UUID> highRunoffZoneIds,
            List<UUID> waterloggingProneZoneIds,
            List<ZoneTerrainStatDto> zones
    ) {}

    // ------------------------------------------------------------------ Phase 5: satellite & remote sensing

    public static final String SATELLITE_RE =
            "sentinel_2a|sentinel_2b|sentinel_2c|landsat_8|landsat_9|planet_scope|drone_multispectral|other";
    public static final String PRODUCT_LEVEL_RE = "L1C|L2A|SR|ortho|other";

    public record SatelliteObservationDto(
            UUID id,
            UUID farmId,
            String sceneId,
            String satellite,
            String productLevel,
            java.time.LocalDate observationDate,
            OffsetDateTime acquiredAt,
            BigDecimal cloudCoverPct,
            BigDecimal resolutionM,
            String stacItemUrl,
            String sourceUri,
            String tileUrlTemplate,
            String processingStatus,
            Map<String, Object> metadata,
            OffsetDateTime createdAt
    ) {}

    public record SatelliteObservationCreateRequest(
            @NotBlank @Size(max = 160) String sceneId,
            @NotBlank @Pattern(regexp = SATELLITE_RE) String satellite,
            @Pattern(regexp = PRODUCT_LEVEL_RE) String productLevel,
            @NotNull java.time.LocalDate observationDate,
            OffsetDateTime acquiredAt,
            @DecimalMin("0") @DecimalMax("100") BigDecimal cloudCoverPct,
            @DecimalMin(value = "0", inclusive = false) BigDecimal resolutionM,
            @Size(max = 1000) String stacItemUrl,
            @Size(max = 1000) String sourceUri,
            @Size(max = 1000) String tileUrlTemplate,
            Map<String, Object> bandSamplesJson,
            Map<String, Object> metadata
    ) {}

    public record SatelliteRunCreateRequest(
            @NotNull UUID observationId,
            Map<String, Object> configJson
    ) {}

    public record VegetationIndexResultDto(
            UUID id,
            UUID farmId,
            UUID observationId,
            UUID runId,
            UUID zoneId,
            String code,
            String name,
            UUID spatialFeatureVersionId,
            java.time.LocalDate observationDate,
            boolean latest,
            String observationQuality,
            BigDecimal validPixelRatio,
            BigDecimal cloudMaskedPct,
            BigDecimal ndviMean,
            BigDecimal ndviMin,
            BigDecimal ndviMax,
            BigDecimal ndviStd,
            BigDecimal ndwiMean,
            BigDecimal ndwiMin,
            BigDecimal ndwiMax,
            BigDecimal eviMean,
            BigDecimal eviMin,
            BigDecimal eviMax,
            BigDecimal suggestedFCover,
            String advisoryNote,
            int sampleCount,
            BigDecimal centroidLon,
            BigDecimal centroidLat,
            Map<String, Object> geometry
    ) {}

    public record FarmSatelliteSummaryDto(
            UUID farmId,
            java.time.LocalDate observationDate,
            List<java.time.LocalDate> availableDates,
            UUID observationId,
            String sceneId,
            String satellite,
            BigDecimal cloudCoverPct,
            BigDecimal resolutionM,
            int totalZones,
            int validZones,
            int partialCloudZones,
            int unavailableZones,
            BigDecimal meanNdvi,
            BigDecimal meanNdwi,
            BigDecimal meanEvi,
            List<VegetationIndexResultDto> zones
    ) {}

    public record SatelliteZoneDeltaDto(
            UUID zoneId,
            String code,
            String name,
            String qualityA,
            String qualityB,
            boolean comparable,
            BigDecimal ndviA,
            BigDecimal ndviB,
            BigDecimal ndviDelta,
            BigDecimal ndwiA,
            BigDecimal ndwiB,
            BigDecimal ndwiDelta,
            BigDecimal eviA,
            BigDecimal eviB,
            BigDecimal eviDelta,
            BigDecimal centroidLon,
            BigDecimal centroidLat,
            Map<String, Object> geometry
    ) {}

    public record SatelliteComparisonDto(
            UUID farmId,
            java.time.LocalDate dateA,
            java.time.LocalDate dateB,
            int totalZones,
            int comparableZones,
            List<SatelliteZoneDeltaDto> zones
    ) {}

    // ------------------------------------------------------------------ Phase 6: Farm Digital Twin

    public record DigitalTwinInsightDto(
            String code,
            String severity,
            UUID zoneId,
            String zoneCode,
            String domain,
            Map<String, Object> metrics
    ) {}

    public record DigitalTwinZoneDto(
            UUID zoneId,
            String code,
            String name,
            String blockCode,
            BigDecimal areaM2,
            BigDecimal gisAreaM2,
            UUID featureVersionId,
            Integer geometryVersion,
            BigDecimal centroidLon,
            BigDecimal centroidLat,
            Map<String, Object> geometry,
            String cropCode,
            String cropStage,
            String batchStatus,
            UUID runId,
            java.time.LocalDate snapshotDate,
            String waterStatus,
            BigDecimal openingMm,
            BigDecimal closingMm,
            BigDecimal plannedIrrigationMm,
            BigDecimal actualIrrigationMm,
            BigDecimal effectiveIrrigationMm,
            BigDecimal rainfallMm,
            BigDecimal tempMaxC,
            BigDecimal et0Mm,
            int activeAlertCount,
            boolean hydraulicallyConnected,
            int connectedWaterSourceCount,
            BigDecimal elevationMeanM,
            BigDecimal slopeMeanDeg,
            String slopeClass,
            String drainageClass,
            String runoffRiskClass,
            java.time.LocalDate satelliteDate,
            String satelliteQuality,
            BigDecimal ndviMean,
            BigDecimal ndwiMean,
            BigDecimal eviMean,
            BigDecimal suggestedFCover,
            int attachedDeviceCount,
            String conditionBand
    ) {}

    public record DigitalTwinStateDto(
            UUID farmId,
            String farmCode,
            String farmName,
            Integer utmSrid,
            java.time.LocalDate asOfDate,
            int totalZones,
            int mappedZones,
            int activeBatchZones,
            int connectedZones,
            int zonesWithFlora,
            int zonesWithTerrain,
            int zonesWithValidSatellite,
            int totalActiveAlerts,
            int totalAttachedDevices,
            Map<String, Long> conditionCounts,
            List<DigitalTwinInsightDto> insights,
            List<DigitalTwinZoneDto> zones
    ) {}

    public record DigitalTwinTimelineEventDto(
            java.time.LocalDate eventDate,
            String category,
            String subjectCode,
            String eventCode,
            String detail
    ) {}

    public record DigitalTwinTimelineDto(
            UUID farmId,
            List<java.time.LocalDate> availableDates,
            List<DigitalTwinTimelineEventDto> events
    ) {}

    public record DigitalTwinZoneDeltaDto(
            UUID zoneId,
            String code,
            String name,
            boolean geometryChanged,
            BigDecimal areaDeltaM2,
            String cropStageA,
            String cropStageB,
            String waterStatusA,
            String waterStatusB,
            BigDecimal closingDeltaMm,
            BigDecimal ndviA,
            BigDecimal ndviB,
            BigDecimal ndviDelta,
            int alertDelta
    ) {}

    public record DigitalTwinComparisonDto(
            UUID farmId,
            java.time.LocalDate dateA,
            java.time.LocalDate dateB,
            int totalZones,
            int geometryChangedZones,
            List<DigitalTwinZoneDeltaDto> zones
    ) {}

    /** One farm's row in the multi-farm benchmark. Null KPI = unknown (never 0); null rank = unranked. */
    public record DigitalTwinBenchmarkFarmDto(
            UUID farmId,
            String farmCode,
            String farmName,
            boolean reference,
            Map<String, BigDecimal> kpis,
            Map<String, Integer> ranks
    ) {}

    /** Same-organization farm benchmark at one as-of date; kpiDirection values: higher | lower | info. Capped at 25 farms. */
    public record DigitalTwinBenchmarkDto(
            UUID referenceFarmId,
            java.time.LocalDate asOfDate,
            List<String> kpiOrder,
            Map<String, String> kpiDirection,
            Map<String, BigDecimal> medians,
            List<DigitalTwinBenchmarkFarmDto> farms,
            /** Farms eligible for the comparison (reference included), before the per-request cap. */
            int totalPeerFarms,
            /** True when totalPeerFarms exceeds the farms returned. */
            boolean truncated
    ) {}
}
