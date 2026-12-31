package com.bumi.agropastura.gis.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.gis.dto.GisDtos.*;
import com.bumi.agropastura.gis.entity.SpatialProcessingRun;
import com.bumi.agropastura.gis.entity.TerrainDataset;
import com.bumi.agropastura.gis.entity.ZoneTerrainStat;
import com.bumi.agropastura.gis.mapper.SpatialProcessingRunMapper;
import com.bumi.agropastura.gis.mapper.SpatialQueryDao;
import com.bumi.agropastura.gis.mapper.TerrainDatasetMapper;
import com.bumi.agropastura.gis.mapper.ZoneTerrainStatMapper;
import com.bumi.agropastura.gis.terrain.DemGrid;
import com.bumi.agropastura.gis.terrain.TerrainAnalyzer;
import com.bumi.agropastura.mapper.ZoneMapper;
import lombok.RequiredArgsConstructor;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.io.WKTReader;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Terrain & Environmental Intelligence service.
 * Keeps source DEM datasets, async versioned processing runs, and derived zonal terrain stats separate.
 * HTTP run requests only enqueue rows; DEM analysis executes in executeRun() via TerrainWorker.
 */
@Service
@RequiredArgsConstructor
public class GisTerrainService {

    public static final String PIPELINE_KEY = "terrain_zonal_v1";
    public static final String PIPELINE_VERSION = "1.0.0";
    private static final int MAX_DEM_BYTES = 25 * 1024 * 1024;

    private final TerrainDatasetMapper datasets;
    private final SpatialProcessingRunMapper runs;
    private final ZoneTerrainStatMapper stats;
    private final ZoneMapper zones;
    private final SpatialQueryDao spatialDao;

    // ------------------------------------------------------------------ datasets

    public List<TerrainDatasetDto> listDatasets(UUID farmId) {
        return datasets.selectList(new LambdaQueryWrapper<TerrainDataset>()
                        .eq(TerrainDataset::getFarmId, farmId)
                        .orderByDesc(TerrainDataset::getCreatedAt))
                .stream().map(GisTerrainService::toDto).toList();
    }

    @Transactional
    public TerrainDatasetDto createDataset(UUID farmId, TerrainDatasetCreateRequest req, UUID userId) {
        TerrainDataset ds = new TerrainDataset();
        ds.setFarmId(farmId);
        ds.setCode(req.code().trim());
        ds.setName(req.name().trim());
        ds.setDatasetKind(req.datasetKind());
        ds.setSourceProvider(req.sourceProvider());
        ds.setFormat(req.format());
        ds.setSourceSrid(req.sourceSrid() == null ? 4326 : req.sourceSrid());
        ds.setVerticalDatum(req.verticalDatum() == null || req.verticalDatum().isBlank() ? "EGM2008" : req.verticalDatum().trim());
        ds.setResolutionM(req.resolutionM());
        ds.setMinElevationM(req.minElevationM());
        ds.setMaxElevationM(req.maxElevationM());
        ds.setSourceUri(req.sourceUri());
        ds.setTileUrlTemplate(req.tileUrlTemplate());
        ds.setStatus(req.status() == null ? "active" : req.status());
        ds.setMetadata(req.metadata() == null ? Map.of() : req.metadata());
        ds.setCreatedBy(userId);
        datasets.insert(ds);
        return toDto(datasets.selectById(ds.getId()));
    }

    @Transactional
    public TerrainDatasetDto uploadDemDataset(
            UUID farmId, MultipartFile file, String code, String name,
            String sourceProvider, Integer sourceSrid, UUID userId
    ) {
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("DEM file is required");
        if (code == null || code.isBlank() || name == null || name.isBlank()) {
            throw new IllegalArgumentException("code and name are required");
        }
        String fileName = Objects.requireNonNullElse(file.getOriginalFilename(), "dem.asc").toLowerCase(Locale.ROOT);
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new IllegalArgumentException("failed to read uploaded DEM file");
        }
        if (bytes.length > MAX_DEM_BYTES) {
            throw new IllegalArgumentException("DEM file exceeds maximum size of 25 MiB");
        }
        int srid = sourceSrid == null ? 4326 : sourceSrid;
        DemGrid grid;
        String format;
        if (fileName.endsWith(".asc") || fileName.endsWith(".txt")) {
            grid = DemGrid.parseAsciiGrid(bytes, srid);
            format = "ascii_grid";
        } else if (fileName.endsWith(".csv")) {
            grid = DemGrid.parseCsvGrid(bytes, srid);
            format = "csv_grid";
        } else {
            throw new IllegalArgumentException("supported inline DEM uploads: .asc (Esri ASCII Grid), .csv (lon,lat,elevation_m)");
        }

        double minElev = grid.minElevation();
        double maxElev = grid.maxElevation();
        double resM = (grid.cellWidthMeters() + grid.cellHeightMeters()) * 0.5;
        String provider = (sourceProvider == null || sourceProvider.isBlank()) ? "ascii_grid_upload" : sourceProvider;

        TerrainDataset ds = new TerrainDataset();
        ds.setFarmId(farmId);
        ds.setCode(code.trim());
        ds.setName(name.trim());
        ds.setDatasetKind("dem");
        ds.setSourceProvider(provider);
        ds.setFormat(format);
        ds.setSourceSrid(srid);
        ds.setVerticalDatum("EGM2008");
        ds.setResolutionM(BigDecimal.valueOf(resM).setScale(3, RoundingMode.HALF_UP));
        ds.setMinElevationM(Double.isFinite(minElev) ? BigDecimal.valueOf(minElev).setScale(3, RoundingMode.HALF_UP) : null);
        ds.setMaxElevationM(Double.isFinite(maxElev) ? BigDecimal.valueOf(maxElev).setScale(3, RoundingMode.HALF_UP) : null);
        ds.setChecksumSha256(sha256Hex(bytes));
        ds.setGridPayload(grid.toGridPayload());
        ds.setStatus("active");
        ds.setMetadata(Map.of("fileName", fileName, "ncols", grid.ncols(), "nrows", grid.nrows()));
        ds.setCreatedBy(userId);
        datasets.insert(ds);

        if (srid == 4326) {
            spatialDao.updateTerrainDatasetBbox(ds.getId(), grid.minX(), grid.minY(), grid.maxX(), grid.maxY());
        }
        return toDto(datasets.selectById(ds.getId()));
    }

    // ------------------------------------------------------------------ async processing runs

    public List<SpatialProcessingRunDto> listRuns(UUID farmId) {
        return runs.selectList(new LambdaQueryWrapper<SpatialProcessingRun>()
                        .eq(SpatialProcessingRun::getFarmId, farmId)
                        .eq(SpatialProcessingRun::getPipelineKey, PIPELINE_KEY)
                        .orderByDesc(SpatialProcessingRun::getCreatedAt))
                .stream().map(GisTerrainService::toDto).toList();
    }

    @Transactional
    public SpatialProcessingRunDto queueRun(UUID farmId, String idempotencyKey, TerrainRunCreateRequest req, UUID userId) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 128) {
            throw new IllegalArgumentException("Idempotency-Key must be 1..128 chars");
        }
        SpatialProcessingRun existing = runs.selectOne(new LambdaQueryWrapper<SpatialProcessingRun>()
                .eq(SpatialProcessingRun::getFarmId, farmId)
                .eq(SpatialProcessingRun::getIdempotencyKey, idempotencyKey));
        if (existing != null) {
            return toDto(existing);
        }

        TerrainDataset ds = requireDatasetInFarm(farmId, req.datasetId());
        if (ds.getGridPayload() == null || ds.getGridPayload().isEmpty()) {
            throw new IllegalArgumentException("terrain dataset has no grid_payload for local zonal processing");
        }

        SpatialProcessingRun run = new SpatialProcessingRun();
        run.setFarmId(farmId);
        run.setPipelineKey(PIPELINE_KEY);
        run.setPipelineVersion(PIPELINE_VERSION);
        run.setSourceDatasetId(ds.getId());
        run.setStatus("queued");
        run.setAttemptCount(0);
        run.setMaxAttempts(3);
        run.setIdempotencyKey(idempotencyKey);
        run.setConfigJson(req.configJson() == null ? Map.of("datasetCode", ds.getCode()) : req.configJson());
        run.setResultSummary(Map.of());
        run.setRequestedBy(userId);
        runs.insert(run);
        return toDto(runs.selectById(run.getId()));
    }

    @Transactional
    public SpatialProcessingRunDto retryRun(UUID farmId, UUID runId) {
        SpatialProcessingRun run = requireRunInFarm(farmId, runId);
        boolean staleRunning = "running".equals(run.getStatus())
                && run.getStartedAt() != null
                && run.getStartedAt().isBefore(java.time.OffsetDateTime.now().minusMinutes(15));
        if (!"failed".equals(run.getStatus()) && !staleRunning) {
            throw new IllegalArgumentException("only failed or stale running processing runs can be retried (status: " + run.getStatus() + ")");
        }
        run.setStatus("queued");
        run.setErrorDetail(null);
        if (run.getAttemptCount() != null && run.getMaxAttempts() != null && run.getAttemptCount() >= run.getMaxAttempts()) {
            run.setMaxAttempts(run.getAttemptCount() + 1);
        }
        runs.updateById(run);
        return toDto(runs.selectById(run.getId()));
    }

    /** Executes a queued terrain processing run synchronously (called by direct callers/tests). */
    @Transactional
    public SpatialProcessingRunDto executeRun(UUID farmId, UUID runId) {
        markRunStarted(farmId, runId);
        try {
            executeClaimedRun(farmId, runId);
        } catch (Exception e) {
            markRunFailed(farmId, runId, e.getMessage());
        }
        return toDto(runs.selectById(runId));
    }

    /** Marks a claimed run as running and increments attempt_count (called in its own tx by TerrainWorker). */
    public void markRunStarted(UUID farmId, UUID runId) {
        SpatialProcessingRun run = requireRunInFarm(farmId, runId);
        run.setStatus("running");
        run.setAttemptCount((run.getAttemptCount() == null ? 0 : run.getAttemptCount()) + 1);
        run.setStartedAt(OffsetDateTime.now(ZoneOffset.UTC));
        runs.updateById(run);
    }

    /** Executes the terrain job work; propagates exceptions so the caller's tx rolls back cleanly. */
    public void executeClaimedRun(UUID farmId, UUID runId) throws Exception {
        SpatialProcessingRun run = requireRunInFarm(farmId, runId);
        TerrainDataset ds = requireDatasetInFarm(farmId, run.getSourceDatasetId());
        DemGrid grid = DemGrid.fromGridPayload(ds.getGridPayload());
        TerrainAnalyzer.DerivedGrids dg = TerrainAnalyzer.derive(grid);
        List<SpatialQueryDao.ZoneTerrainGeometry> zoneGeoms = spatialDao.queryZoneGeometriesForTerrain(farmId);

        WKTReader wktReader = new WKTReader();
        int analyzed = 0;
        int outsideCoverage = 0;

        for (SpatialQueryDao.ZoneTerrainGeometry zg : zoneGeoms) {
            Geometry geom = wktReader.read(zg.wkt());
            TerrainAnalyzer.ZoneTerrainMetrics m = TerrainAnalyzer.analyzeZone(dg, geom);
            if (m == null) {
                outsideCoverage++;
                continue;
            }
            spatialDao.demoteCurrentZoneTerrainStat(farmId, zg.zoneId());

            ZoneTerrainStat st = new ZoneTerrainStat();
            st.setFarmId(farmId);
            st.setRunId(run.getId());
            st.setTerrainDatasetId(ds.getId());
            st.setZoneId(zg.zoneId());
            st.setSpatialFeatureVersionId(zg.featureVersionId());
            st.setIsCurrent(true);
            st.setElevationMinM(m.elevationMinM());
            st.setElevationMaxM(m.elevationMaxM());
            st.setElevationMeanM(m.elevationMeanM());
            st.setElevationReliefM(m.elevationReliefM());
            st.setSlopeMeanDeg(m.slopeMeanDeg());
            st.setSlopeMaxDeg(m.slopeMaxDeg());
            st.setSlopeMeanPct(m.slopeMeanPct());
            st.setSlopeClass(m.slopeClass());
            st.setAspectMeanDeg(m.aspectMeanDeg());
            st.setAspectCardinal(m.aspectCardinal());
            st.setTwiMean(m.twiMean());
            st.setTwiMax(m.twiMax());
            st.setFlowAccumulationMax(m.flowAccumulationMax());
            st.setDrainageClass(m.drainageClass());
            st.setRunoffRiskClass(m.runoffRiskClass());
            st.setSampleCount(m.sampleCount());
            st.setSamplingMethod(m.samplingMethod());
            stats.insert(st);
            analyzed++;
        }

        run.setStatus("completed");
        run.setFinishedAt(OffsetDateTime.now(ZoneOffset.UTC));
        run.setErrorDetail(null);
        run.setResultSummary(Map.of(
                "datasetCode", ds.getCode(),
                "zonesAnalyzed", analyzed,
                "zonesOutsideCoverage", outsideCoverage,
                "pipelineVersion", PIPELINE_VERSION
        ));
        runs.updateById(run);
    }

    /** Records a run failure in a fresh transaction after the job work rolls back. */
    public void markRunFailed(UUID farmId, UUID runId, String errorDetail) {
        SpatialProcessingRun run = requireRunInFarm(farmId, runId);
        run.setStatus("failed");
        run.setFinishedAt(OffsetDateTime.now(ZoneOffset.UTC));
        run.setErrorDetail(errorDetail == null ? "terrain run failed" : errorDetail);
        runs.updateById(run);
    }

    // ------------------------------------------------------------------ queries

    public FarmTerrainSummaryDto farmTerrainSummary(UUID farmId, UUID runId) {
        List<Zone> farmZones = zones.selectList(new LambdaQueryWrapper<Zone>()
                .eq(Zone::getFarmId, farmId).orderByAsc(Zone::getCode));
        Map<UUID, Zone> zoneMap = new LinkedHashMap<>();
        for (Zone z : farmZones) zoneMap.put(z.getId(), z);

        List<ZoneTerrainStat> rows;
        UUID activeRunId = runId;
        if (runId != null) {
            requireRunInFarm(farmId, runId);
            rows = stats.selectList(new LambdaQueryWrapper<ZoneTerrainStat>()
                    .eq(ZoneTerrainStat::getFarmId, farmId)
                    .eq(ZoneTerrainStat::getRunId, runId));
        } else {
            rows = stats.selectList(new LambdaQueryWrapper<ZoneTerrainStat>()
                    .eq(ZoneTerrainStat::getFarmId, farmId)
                    .eq(ZoneTerrainStat::getIsCurrent, true));
            if (!rows.isEmpty()) activeRunId = rows.get(0).getRunId();
        }

        UUID activeDatasetId = rows.isEmpty() ? null : rows.get(0).getTerrainDatasetId();
        TerrainDataset activeDs = activeDatasetId == null ? null : datasets.selectById(activeDatasetId);

        Map<UUID, SpatialQueryDao.SubjectGeometry> zoneGeoms = zoneMap.isEmpty()
                ? Map.of() : spatialDao.queryCurrentGeometriesForSubjects(farmId, "zone", zoneMap.keySet());

        Map<String, Long> slopeCounts = new LinkedHashMap<>();
        Map<String, Long> drainCounts = new LinkedHashMap<>();
        Map<String, Long> runoffCounts = new LinkedHashMap<>();
        List<UUID> highRunoff = new ArrayList<>();
        List<UUID> waterlogProne = new ArrayList<>();
        BigDecimal elevMin = null, elevMax = null;
        BigDecimal elevSum = BigDecimal.ZERO, slopeSum = BigDecimal.ZERO;
        List<ZoneTerrainStatDto> out = new ArrayList<>(rows.size());

        for (ZoneTerrainStat r : rows) {
            Zone z = zoneMap.get(r.getZoneId());
            SpatialQueryDao.SubjectGeometry sg = zoneGeoms.get(r.getZoneId());
            if (r.getElevationMinM() != null) elevMin = elevMin == null ? r.getElevationMinM() : elevMin.min(r.getElevationMinM());
            if (r.getElevationMaxM() != null) elevMax = elevMax == null ? r.getElevationMaxM() : elevMax.max(r.getElevationMaxM());
            if (r.getElevationMeanM() != null) elevSum = elevSum.add(r.getElevationMeanM());
            if (r.getSlopeMeanDeg() != null) slopeSum = slopeSum.add(r.getSlopeMeanDeg());
            if (r.getSlopeClass() != null) slopeCounts.merge(r.getSlopeClass(), 1L, Long::sum);
            if (r.getDrainageClass() != null) drainCounts.merge(r.getDrainageClass(), 1L, Long::sum);
            if (r.getRunoffRiskClass() != null) runoffCounts.merge(r.getRunoffRiskClass(), 1L, Long::sum);
            if ("high".equals(r.getRunoffRiskClass()) || "very_high".equals(r.getRunoffRiskClass())) highRunoff.add(r.getZoneId());
            if ("waterlogging_prone".equals(r.getDrainageClass())) waterlogProne.add(r.getZoneId());

            out.add(toStatDto(r, z, sg));
        }
        out.sort(Comparator.comparing(d -> d.code() == null ? "" : d.code()));

        BigDecimal n = BigDecimal.valueOf(Math.max(1, rows.size()));
        return new FarmTerrainSummaryDto(
                farmId,
                activeDatasetId,
                activeDs != null ? activeDs.getCode() : null,
                activeDs != null ? activeDs.getTileUrlTemplate() : null,
                activeRunId,
                farmZones.size(),
                rows.size(),
                elevMin,
                elevMax,
                rows.isEmpty() ? null : elevSum.divide(n, 3, RoundingMode.HALF_UP),
                rows.isEmpty() ? null : slopeSum.divide(n, 3, RoundingMode.HALF_UP),
                slopeCounts,
                drainCounts,
                runoffCounts,
                highRunoff,
                waterlogProne,
                out
        );
    }

    public List<ZoneTerrainStatDto> zoneTerrainHistory(UUID farmId, UUID zoneId) {
        Zone z = zones.selectById(zoneId);
        if (z == null || !farmId.equals(z.getFarmId())) {
            throw new AccessDeniedException("access denied");
        }
        Map<UUID, SpatialQueryDao.SubjectGeometry> sg =
                spatialDao.queryCurrentGeometriesForSubjects(farmId, "zone", List.of(zoneId));
        return stats.selectList(new LambdaQueryWrapper<ZoneTerrainStat>()
                        .eq(ZoneTerrainStat::getFarmId, farmId)
                        .eq(ZoneTerrainStat::getZoneId, zoneId)
                        .orderByDesc(ZoneTerrainStat::getCreatedAt))
                .stream().map(r -> toStatDto(r, z, sg.get(zoneId))).toList();
    }

    // ------------------------------------------------------------------ guards & mapping

    private TerrainDataset requireDatasetInFarm(UUID farmId, UUID datasetId) {
        TerrainDataset ds = datasets.selectById(datasetId);
        if (ds == null || !farmId.equals(ds.getFarmId())) {
            throw new AccessDeniedException("access denied");
        }
        return ds;
    }

    private SpatialProcessingRun requireRunInFarm(UUID farmId, UUID runId) {
        SpatialProcessingRun run = runs.selectById(runId);
        if (run == null || !farmId.equals(run.getFarmId())) {
            throw new AccessDeniedException("access denied");
        }
        return run;
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(bytes);
            StringBuilder sb = new StringBuilder(dig.length * 2);
            for (byte b : dig) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static TerrainDatasetDto toDto(TerrainDataset ds) {
        return new TerrainDatasetDto(
                ds.getId(), ds.getFarmId(), ds.getCode(), ds.getName(), ds.getDatasetKind(),
                ds.getSourceProvider(), ds.getFormat(), ds.getSourceSrid() == null ? 4326 : ds.getSourceSrid(),
                ds.getVerticalDatum(), ds.getResolutionM(), ds.getMinElevationM(), ds.getMaxElevationM(),
                ds.getSourceUri(), ds.getTileUrlTemplate(), ds.getStatus(),
                ds.getMetadata() == null ? Map.of() : ds.getMetadata(), ds.getCreatedAt()
        );
    }

    private static SpatialProcessingRunDto toDto(SpatialProcessingRun r) {
        return new SpatialProcessingRunDto(
                r.getId(), r.getFarmId(), r.getPipelineKey(), r.getPipelineVersion(),
                r.getSourceDatasetId(), r.getStatus(),
                r.getAttemptCount() == null ? 0 : r.getAttemptCount(),
                r.getMaxAttempts() == null ? 3 : r.getMaxAttempts(),
                r.getConfigJson() == null ? Map.of() : r.getConfigJson(),
                r.getResultSummary() == null ? Map.of() : r.getResultSummary(),
                r.getErrorDetail(), r.getRequestedBy(), r.getStartedAt(), r.getFinishedAt(), r.getCreatedAt()
        );
    }

    private static ZoneTerrainStatDto toStatDto(ZoneTerrainStat r, Zone z, SpatialQueryDao.SubjectGeometry sg) {
        return new ZoneTerrainStatDto(
                r.getId(), r.getFarmId(), r.getRunId(), r.getTerrainDatasetId(), r.getZoneId(),
                z != null ? z.getCode() : null, z != null ? z.getName() : null,
                r.getSpatialFeatureVersionId(), Boolean.TRUE.equals(r.getIsCurrent()),
                sg != null ? sg.centroidLon() : null, sg != null ? sg.centroidLat() : null,
                sg != null ? sg.geometry() : null,
                r.getElevationMinM(), r.getElevationMaxM(), r.getElevationMeanM(), r.getElevationReliefM(),
                r.getSlopeMeanDeg(), r.getSlopeMaxDeg(), r.getSlopeMeanPct(), r.getSlopeClass(),
                r.getAspectMeanDeg(), r.getAspectCardinal(),
                r.getTwiMean(), r.getTwiMax(), r.getFlowAccumulationMax(),
                r.getDrainageClass(), r.getRunoffRiskClass(),
                r.getSampleCount() == null ? 0 : r.getSampleCount(), r.getSamplingMethod(), r.getCreatedAt()
        );
    }
}
