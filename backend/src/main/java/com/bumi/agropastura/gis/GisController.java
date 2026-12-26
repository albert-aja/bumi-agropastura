package com.bumi.agropastura.gis;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.gis.dto.GisDtos.*;
import com.bumi.agropastura.gis.service.GisDigitalTwinService;
import com.bumi.agropastura.gis.service.GisHydraulicsService;
import com.bumi.agropastura.gis.service.GisImportExportService;
import com.bumi.agropastura.gis.service.GisMvtService;
import com.bumi.agropastura.gis.service.GisSatelliteService;
import com.bumi.agropastura.gis.service.GisService;
import com.bumi.agropastura.gis.service.GisTerrainService;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import com.bumi.agropastura.service.IdempotencyService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Farm-scoped Geospatial Intelligence REST API: /api/v1/farms/{farmId}/gis/...
 * Every handler requires the map scope and enforces FarmAccessGuard; MVT tiles return Cache-Control: private.
 * Advisory only: zero pump/valve/actuator control routes.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class GisController {

    private static final MediaType MVT_MEDIA_TYPE = MediaType.parseMediaType("application/vnd.mapbox-vector-tile");

    private final FarmAccessGuard guard;
    private final GisService gis;
    private final GisMvtService mvt;
    private final GisImportExportService importExport;
    private final GisHydraulicsService hydraulics;
    private final GisTerrainService terrain;
    private final GisSatelliteService satellite;
    private final GisDigitalTwinService digitalTwin;

    @ModelAttribute
    public void requireMapScope(Authentication auth, @PathVariable UUID farmId) {
        guard.requireScope(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR, "map");
    }

    @GetMapping("/farms/{farmId}/gis/summary")
    public GisSummaryDto summary(Authentication auth, @PathVariable UUID farmId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return gis.summary(farmId);
    }

    // ---------------------------------------------------------------- hierarchy

    @GetMapping("/farms/{farmId}/gis/hierarchy")
    public List<HierarchyNodeDto> hierarchy(Authentication auth, @PathVariable UUID farmId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return gis.listHierarchy(farmId);
    }

    @PostMapping("/farms/{farmId}/gis/hierarchy")
    @ResponseStatus(HttpStatus.CREATED)
    public HierarchyNodeDto createHierarchyNode(Authentication auth, @PathVariable UUID farmId,
                                                @Valid @RequestBody HierarchyNodeCreateRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.MANAGER);
        return gis.createHierarchyNode(farmId, req, user);
    }

    // ---------------------------------------------------------------- assets

    @GetMapping("/farms/{farmId}/gis/assets")
    public List<SpatialAssetDto> assets(Authentication auth, @PathVariable UUID farmId,
                                        @RequestParam(required = false) String category,
                                        @RequestParam(required = false) String status) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return gis.listAssets(farmId, category, status);
    }

    @PostMapping("/farms/{farmId}/gis/assets")
    @ResponseStatus(HttpStatus.CREATED)
    public SpatialAssetDto createAsset(Authentication auth, @PathVariable UUID farmId,
                                       @Valid @RequestBody SpatialAssetCreateRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.MANAGER);
        return gis.createAsset(farmId, req, user);
    }

    // ---------------------------------------------------------------- features & versions

    @GetMapping("/farms/{farmId}/gis/features")
    public Map<String, Object> features(Authentication auth, @PathVariable UUID farmId,
                                        @RequestParam(required = false) String subjectType,
                                        @RequestParam(required = false) String bbox,
                                        @RequestParam(required = false) OffsetDateTime asOf,
                                        @RequestParam(required = false) Double simplifyTolerance) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return gis.queryFeatures(farmId, subjectType, bbox, asOf, simplifyTolerance);
    }

    @GetMapping("/farms/{farmId}/gis/features/{subjectType}/{subjectId}/history")
    public List<FeatureVersionDto> history(Authentication auth, @PathVariable UUID farmId,
                                           @PathVariable String subjectType,
                                           @PathVariable UUID subjectId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return gis.featureHistory(farmId, subjectType, subjectId);
    }

    @PostMapping("/farms/{farmId}/gis/features/{subjectType}/{subjectId}/versions")
    @ResponseStatus(HttpStatus.CREATED)
    public FeatureVersionDto addFeatureVersion(Authentication auth, @PathVariable UUID farmId,
                                               @PathVariable String subjectType,
                                               @PathVariable UUID subjectId,
                                               @Valid @RequestBody FeatureVersionCreateRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.MANAGER);
        return gis.saveFeatureVersion(farmId, subjectType, subjectId, req, user, null);
    }

    @PostMapping("/farms/{farmId}/gis/zones/{zoneId}/sync-area")
    public ZoneAreaSyncResultDto syncZoneArea(Authentication auth, @PathVariable UUID farmId,
                                              @PathVariable UUID zoneId) {
        guard.requireZoneInFarm(FarmAccessGuard.userId(auth), farmId, zoneId, Role.MANAGER);
        return gis.syncZoneArea(farmId, zoneId);
    }

    // ---------------------------------------------------------------- layers

    @GetMapping("/farms/{farmId}/gis/layers")
    public List<SpatialLayerDto> layers(Authentication auth, @PathVariable UUID farmId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return gis.listLayers(farmId);
    }

    @PostMapping("/farms/{farmId}/gis/layers")
    public SpatialLayerDto upsertLayer(Authentication auth, @PathVariable UUID farmId,
                                       @Valid @RequestBody SpatialLayerUpsertRequest req) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.MANAGER);
        return gis.upsertLayer(farmId, req);
    }

    // ---------------------------------------------------------------- vector tiles

    @GetMapping("/farms/{farmId}/gis/tiles/{layerCode}/{z}/{x}/{y}.mvt")
    public ResponseEntity<byte[]> tile(Authentication auth, @PathVariable UUID farmId,
                                       @PathVariable String layerCode,
                                       @PathVariable int z, @PathVariable int x, @PathVariable int y,
                                       @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        byte[] bytes = mvt.tile(farmId, layerCode, z, x, y);
        if (bytes == null || bytes.length == 0) {
            return ResponseEntity.noContent()
                    .header(HttpHeaders.CACHE_CONTROL, "private, max-age=60")
                    .build();
        }
        String etag = "W/\"" + IdempotencyService.sha256Hex(bytes).substring(0, 16) + "\"";
        if (etag.equals(ifNoneMatch)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .eTag(etag)
                    .header(HttpHeaders.CACHE_CONTROL, "private, max-age=60")
                    .build();
        }
        return ResponseEntity.ok()
                .contentType(MVT_MEDIA_TYPE)
                .eTag(etag)
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=60")
                .body(bytes);
    }

    // ---------------------------------------------------------------- measure & search

    @PostMapping("/farms/{farmId}/gis/measure")
    public MeasureResultDto measure(Authentication auth, @PathVariable UUID farmId,
                                    @Valid @RequestBody MeasureRequest req) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return gis.measure(farmId, req);
    }

    @GetMapping("/farms/{farmId}/gis/search")
    public List<SpatialSearchResultDto> search(Authentication auth, @PathVariable UUID farmId,
                                               @RequestParam(required = false) String q,
                                               @RequestParam(required = false) Double lat,
                                               @RequestParam(required = false) Double lon,
                                               @RequestParam(defaultValue = "25") int limit) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return gis.search(farmId, q, lat, lon, limit);
    }

    // ---------------------------------------------------------------- import / export

    @GetMapping("/farms/{farmId}/gis/imports")
    public List<ImportSummaryDto> listImports(Authentication auth, @PathVariable UUID farmId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.SUPERVISOR);
        return importExport.listImports(farmId);
    }

    @PostMapping(value = "/farms/{farmId}/gis/imports", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ImportSummaryDto uploadImport(Authentication auth, @PathVariable UUID farmId,
                                         @RequestPart("file") MultipartFile file,
                                         @RequestParam String targetType,
                                         @RequestParam(required = false) Integer sourceSrid) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.MANAGER);
        return importExport.uploadAndValidate(farmId, file, targetType, sourceSrid, user);
    }

    @PostMapping("/farms/{farmId}/gis/imports/{importId}/commit")
    public ImportSummaryDto commitImport(Authentication auth, @PathVariable UUID farmId,
                                         @PathVariable UUID importId,
                                         @RequestHeader("Idempotency-Key") String idempotencyKey,
                                         @Valid @RequestBody ImportCommitRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.MANAGER);
        return importExport.commitImport(farmId, importId, idempotencyKey, req, user);
    }

    @PostMapping("/farms/{farmId}/gis/imports/{importId}/revert")
    public ImportSummaryDto revertImport(Authentication auth, @PathVariable UUID farmId,
                                         @PathVariable UUID importId) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.MANAGER);
        return importExport.revertImport(farmId, importId, user);
    }

    @GetMapping("/farms/{farmId}/gis/export")
    public ResponseEntity<byte[]> exportFeatures(Authentication auth, @PathVariable UUID farmId,
                                                 @RequestParam(defaultValue = "geojson") String format,
                                                 @RequestParam(required = false) String subjectType,
                                                 @RequestParam(required = false) OffsetDateTime asOf) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.SUPERVISOR);
        GisImportExportService.ExportPayload payload = importExport.exportFeatures(farmId, format, subjectType, asOf);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(payload.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + payload.fileName() + "\"")
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(payload.content());
    }

    // ---------------------------------------------------------------- Phase 3: hydraulics & Flora spatial

    @GetMapping("/farms/{farmId}/gis/water-sources")
    public List<WaterSourceDto> waterSources(Authentication auth, @PathVariable UUID farmId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return hydraulics.listWaterSources(farmId);
    }

    @PostMapping("/farms/{farmId}/gis/water-sources")
    @ResponseStatus(HttpStatus.CREATED)
    public WaterSourceDto createWaterSource(Authentication auth, @PathVariable UUID farmId,
                                            @Valid @RequestBody WaterSourceCreateRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.MANAGER);
        return hydraulics.createWaterSource(farmId, req, user);
    }

    @GetMapping("/farms/{farmId}/gis/hydraulics/network")
    public HydraulicNetworkDto hydraulicNetwork(Authentication auth, @PathVariable UUID farmId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return hydraulics.network(farmId);
    }

    @PostMapping("/farms/{farmId}/gis/hydraulics/nodes")
    @ResponseStatus(HttpStatus.CREATED)
    public HydraulicNodeDto createHydraulicNode(Authentication auth, @PathVariable UUID farmId,
                                                @Valid @RequestBody HydraulicNodeCreateRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.MANAGER);
        return hydraulics.createNode(farmId, req, user);
    }

    @PostMapping("/farms/{farmId}/gis/hydraulics/edges")
    @ResponseStatus(HttpStatus.CREATED)
    public HydraulicEdgeDto createHydraulicEdge(Authentication auth, @PathVariable UUID farmId,
                                                @Valid @RequestBody HydraulicEdgeCreateRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.MANAGER);
        return hydraulics.createEdge(farmId, req, user);
    }

    @GetMapping("/farms/{farmId}/gis/hydraulics/trace/{nodeId}")
    public HydraulicTraceDto traceHydraulicNetwork(Authentication auth, @PathVariable UUID farmId,
                                                   @PathVariable UUID nodeId,
                                                   @RequestParam(defaultValue = "both") String direction) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return hydraulics.trace(farmId, nodeId, direction);
    }

    @GetMapping("/farms/{farmId}/gis/flora-water-balance")
    public FloraSpatialSummaryDto floraWaterBalance(Authentication auth, @PathVariable UUID farmId,
                                                    @RequestParam(required = false) LocalDate date) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return hydraulics.floraWaterBalance(farmId, date);
    }

    // ---------------------------------------------------------------- Phase 4: terrain intelligence

    @GetMapping("/farms/{farmId}/gis/terrain/datasets")
    public List<TerrainDatasetDto> terrainDatasets(Authentication auth, @PathVariable UUID farmId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return terrain.listDatasets(farmId);
    }

    @PostMapping("/farms/{farmId}/gis/terrain/datasets")
    @ResponseStatus(HttpStatus.CREATED)
    public TerrainDatasetDto createTerrainDataset(Authentication auth, @PathVariable UUID farmId,
                                                  @Valid @RequestBody TerrainDatasetCreateRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.MANAGER);
        return terrain.createDataset(farmId, req, user);
    }

    @PostMapping(value = "/farms/{farmId}/gis/terrain/datasets/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public TerrainDatasetDto uploadTerrainDem(Authentication auth, @PathVariable UUID farmId,
                                              @RequestPart("file") MultipartFile file,
                                              @RequestParam String code,
                                              @RequestParam String name,
                                              @RequestParam(required = false) String sourceProvider,
                                              @RequestParam(required = false) Integer sourceSrid) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.MANAGER);
        return terrain.uploadDemDataset(farmId, file, code, name, sourceProvider, sourceSrid, user);
    }

    @GetMapping("/farms/{farmId}/gis/terrain/runs")
    public List<SpatialProcessingRunDto> terrainRuns(Authentication auth, @PathVariable UUID farmId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return terrain.listRuns(farmId);
    }

    @PostMapping("/farms/{farmId}/gis/terrain/runs")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public SpatialProcessingRunDto queueTerrainRun(Authentication auth, @PathVariable UUID farmId,
                                                   @RequestHeader("Idempotency-Key") String idempotencyKey,
                                                   @Valid @RequestBody TerrainRunCreateRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.MANAGER);
        return terrain.queueRun(farmId, idempotencyKey, req, user);
    }

    @PostMapping("/farms/{farmId}/gis/terrain/runs/{runId}/retry")
    public SpatialProcessingRunDto retryTerrainRun(Authentication auth, @PathVariable UUID farmId,
                                                   @PathVariable UUID runId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.MANAGER);
        return terrain.retryRun(farmId, runId);
    }

    @GetMapping("/farms/{farmId}/gis/terrain/zones")
    public FarmTerrainSummaryDto terrainZones(Authentication auth, @PathVariable UUID farmId,
                                              @RequestParam(required = false) UUID runId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return terrain.farmTerrainSummary(farmId, runId);
    }

    @GetMapping("/farms/{farmId}/gis/terrain/zones/{zoneId}/history")
    public List<ZoneTerrainStatDto> zoneTerrainHistory(Authentication auth, @PathVariable UUID farmId,
                                                       @PathVariable UUID zoneId) {
        guard.requireZoneInFarm(FarmAccessGuard.userId(auth), farmId, zoneId, Role.FIELD_OPERATOR);
        return terrain.zoneTerrainHistory(farmId, zoneId);
    }

    // ---------------------------------------------------------------- Phase 5: satellite & vegetation indices

    @GetMapping("/farms/{farmId}/gis/satellite/observations")
    public List<SatelliteObservationDto> satelliteObservations(Authentication auth, @PathVariable UUID farmId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return satellite.listObservations(farmId);
    }

    @PostMapping("/farms/{farmId}/gis/satellite/observations")
    @ResponseStatus(HttpStatus.CREATED)
    public SatelliteObservationDto createSatelliteObservation(Authentication auth, @PathVariable UUID farmId,
                                                              @Valid @RequestBody SatelliteObservationCreateRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.MANAGER);
        return satellite.createObservation(farmId, req, user);
    }

    @PostMapping(value = "/farms/{farmId}/gis/satellite/observations/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public SatelliteObservationDto uploadSatelliteBands(Authentication auth, @PathVariable UUID farmId,
                                                        @RequestPart("file") MultipartFile file,
                                                        @RequestParam String sceneId,
                                                        @RequestParam(required = false) String satelliteName,
                                                        @RequestParam LocalDate observationDate,
                                                        @RequestParam(required = false) BigDecimal cloudCoverPct) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.MANAGER);
        return satellite.uploadBandSamples(farmId, file, sceneId, satelliteName, observationDate, cloudCoverPct, user);
    }

    @GetMapping("/farms/{farmId}/gis/satellite/runs")
    public List<SpatialProcessingRunDto> satelliteRuns(Authentication auth, @PathVariable UUID farmId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return satellite.listRuns(farmId);
    }

    @PostMapping("/farms/{farmId}/gis/satellite/runs")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public SpatialProcessingRunDto queueSatelliteRun(Authentication auth, @PathVariable UUID farmId,
                                                     @RequestHeader("Idempotency-Key") String idempotencyKey,
                                                     @Valid @RequestBody SatelliteRunCreateRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.MANAGER);
        return satellite.queueRun(farmId, idempotencyKey, req, user);
    }

    @PostMapping("/farms/{farmId}/gis/satellite/runs/{runId}/retry")
    public SpatialProcessingRunDto retrySatelliteRun(Authentication auth, @PathVariable UUID farmId,
                                                     @PathVariable UUID runId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.MANAGER);
        return satellite.retryRun(farmId, runId);
    }

    @GetMapping("/farms/{farmId}/gis/satellite/indices")
    public FarmSatelliteSummaryDto satelliteIndices(Authentication auth, @PathVariable UUID farmId,
                                                    @RequestParam(required = false) LocalDate date) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return satellite.farmIndices(farmId, date);
    }

    @GetMapping("/farms/{farmId}/gis/satellite/compare")
    public SatelliteComparisonDto satelliteCompare(Authentication auth, @PathVariable UUID farmId,
                                                   @RequestParam LocalDate dateA,
                                                   @RequestParam LocalDate dateB) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return satellite.compareDates(farmId, dateA, dateB);
    }

    @GetMapping("/farms/{farmId}/gis/satellite/zones/{zoneId}/history")
    public List<VegetationIndexResultDto> zoneSatelliteHistory(Authentication auth, @PathVariable UUID farmId,
                                                               @PathVariable UUID zoneId) {
        guard.requireZoneInFarm(FarmAccessGuard.userId(auth), farmId, zoneId, Role.FIELD_OPERATOR);
        return satellite.zoneHistory(farmId, zoneId);
    }

    // ---------------------------------------------------------------- Phase 6: Farm Digital Twin

    @GetMapping("/farms/{farmId}/gis/digital-twin/state")
    public DigitalTwinStateDto digitalTwinState(Authentication auth, @PathVariable UUID farmId,
                                                @RequestParam(required = false) LocalDate asOf) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return digitalTwin.state(farmId, asOf);
    }

    @GetMapping("/farms/{farmId}/gis/digital-twin/timeline")
    public DigitalTwinTimelineDto digitalTwinTimeline(Authentication auth, @PathVariable UUID farmId) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return digitalTwin.timeline(farmId);
    }

    @GetMapping("/farms/{farmId}/gis/digital-twin/compare")
    public DigitalTwinComparisonDto digitalTwinCompare(Authentication auth, @PathVariable UUID farmId,
                                                       @RequestParam LocalDate dateA,
                                                       @RequestParam LocalDate dateB) {
        guard.require(FarmAccessGuard.userId(auth), farmId, Role.FIELD_OPERATOR);
        return digitalTwin.compare(farmId, dateA, dateB);
    }

    /** Same-organization benchmark: peers are only farms the caller can access in {farmId}'s organization. */
    @GetMapping("/farms/{farmId}/gis/digital-twin/benchmark")
    public DigitalTwinBenchmarkDto digitalTwinBenchmark(Authentication auth, @PathVariable UUID farmId,
                                                        @RequestParam(required = false) LocalDate asOf) {
        UUID user = FarmAccessGuard.userId(auth);
        guard.require(user, farmId, Role.FIELD_OPERATOR);
        List<Farm> peers = guard.accessibleFarmsInSameOrganization(user, farmId);
        return digitalTwin.benchmark(farmId, asOf, peers);
    }
}
