package com.bumi.agropastura.gis.dto;

import jakarta.validation.constraints.*;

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
            @Size(max = 500) String changeReason
    ) {}
}
