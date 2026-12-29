package com.bumi.agropastura.gis.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.gis.dto.GisDtos.*;
import com.bumi.agropastura.gis.entity.SatelliteObservation;
import com.bumi.agropastura.gis.entity.SpatialProcessingRun;
import com.bumi.agropastura.gis.entity.VegetationIndexResult;
import com.bumi.agropastura.gis.mapper.SatelliteObservationMapper;
import com.bumi.agropastura.gis.mapper.SpatialProcessingRunMapper;
import com.bumi.agropastura.gis.mapper.SpatialQueryDao;
import com.bumi.agropastura.gis.mapper.VegetationIndexResultMapper;
import com.bumi.agropastura.gis.satellite.VegetationIndexCalculator;
import com.bumi.agropastura.mapper.ZoneMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Satellite & Remote Sensing Intelligence service (Copernicus Sentinel-2 L2A).
 * Enforces cloud-masked missingness (cloudy != unhealthy) and async run queuing.
 */
@Service
@RequiredArgsConstructor
public class GisSatelliteService {

    public static final String PIPELINE_KEY = "sentinel2_indices_v1";
    public static final String PIPELINE_VERSION = "1.0.0";
    private static final int MAX_CSV_BYTES = 10 * 1024 * 1024;

    private final SatelliteObservationMapper observations;
    private final SpatialProcessingRunMapper runs;
    private final VegetationIndexResultMapper results;
    private final ZoneMapper zones;
    private final SpatialQueryDao spatialDao;

    // ------------------------------------------------------------------ observations

    public List<SatelliteObservationDto> listObservations(UUID farmId) {
        return observations.selectList(new LambdaQueryWrapper<SatelliteObservation>()
                        .eq(SatelliteObservation::getFarmId, farmId)
                        .orderByDesc(SatelliteObservation::getObservationDate)
                        .orderByDesc(SatelliteObservation::getCreatedAt))
                .stream().map(GisSatelliteService::toDto).toList();
    }

    @Transactional
    public SatelliteObservationDto createObservation(UUID farmId, SatelliteObservationCreateRequest req, UUID userId) {
        SatelliteObservation obs = new SatelliteObservation();
        obs.setFarmId(farmId);
        obs.setSceneId(req.sceneId().trim());
        obs.setSatellite(req.satellite());
        obs.setProductLevel(req.productLevel() == null || req.productLevel().isBlank() ? "L2A" : req.productLevel());
        obs.setObservationDate(req.observationDate());
        obs.setAcquiredAt(req.acquiredAt());
        obs.setCloudCoverPct(req.cloudCoverPct());
        obs.setResolutionM(req.resolutionM() == null ? BigDecimal.valueOf(10.0) : req.resolutionM());
        obs.setStacItemUrl(req.stacItemUrl());
        obs.setSourceUri(req.sourceUri());
        obs.setTileUrlTemplate(req.tileUrlTemplate());
        obs.setBandSamplesJson(req.bandSamplesJson());
        obs.setProcessingStatus("registered");
        obs.setMetadata(req.metadata() == null ? Map.of() : req.metadata());
        obs.setCreatedBy(userId);
        observations.insert(obs);
        return toDto(observations.selectById(obs.getId()));
    }

    @Transactional
    public SatelliteObservationDto uploadBandSamples(
            UUID farmId, MultipartFile file, String sceneId, String satellite,
            LocalDate observationDate, BigDecimal cloudCoverPct, UUID userId
    ) {
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("band CSV file is required");
        if (sceneId == null || sceneId.isBlank() || observationDate == null) {
            throw new IllegalArgumentException("sceneId and observationDate are required");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new IllegalArgumentException("failed to read uploaded band CSV");
        }
        if (bytes.length > MAX_CSV_BYTES) {
            throw new IllegalArgumentException("band CSV exceeds maximum size of 10 MiB");
        }
        var parsed = VegetationIndexCalculator.parseBandSamplesCsv(bytes);
        SatelliteObservation obs = new SatelliteObservation();
        obs.setFarmId(farmId);
        obs.setSceneId(sceneId.trim());
        obs.setSatellite((satellite == null || satellite.isBlank()) ? "sentinel_2a" : satellite);
        obs.setProductLevel("L2A");
        obs.setObservationDate(observationDate);
        obs.setCloudCoverPct(cloudCoverPct);
        obs.setResolutionM(BigDecimal.valueOf(10.0));
        obs.setBandSamplesJson(VegetationIndexCalculator.toBandSamplesJson(parsed));
        obs.setProcessingStatus("registered");
        obs.setMetadata(Map.of("zoneKeys", parsed.size(), "fileName", Objects.requireNonNullElse(file.getOriginalFilename(), "bands.csv")));
        obs.setCreatedBy(userId);
        observations.insert(obs);
        return toDto(observations.selectById(obs.getId()));
    }

    // ------------------------------------------------------------------ async processing runs

    public List<SpatialProcessingRunDto> listRuns(UUID farmId) {
        return runs.selectList(new LambdaQueryWrapper<SpatialProcessingRun>()
                        .eq(SpatialProcessingRun::getFarmId, farmId)
                        .eq(SpatialProcessingRun::getPipelineKey, PIPELINE_KEY)
                        .orderByDesc(SpatialProcessingRun::getCreatedAt))
                .stream().map(GisSatelliteService::toRunDto).toList();
    }

    @Transactional
    public SpatialProcessingRunDto queueRun(UUID farmId, String idempotencyKey, SatelliteRunCreateRequest req, UUID userId) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 128) {
            throw new IllegalArgumentException("Idempotency-Key must be 1..128 chars");
        }
        SpatialProcessingRun existing = runs.selectOne(new LambdaQueryWrapper<SpatialProcessingRun>()
                .eq(SpatialProcessingRun::getFarmId, farmId)
                .eq(SpatialProcessingRun::getIdempotencyKey, idempotencyKey));
        if (existing != null) {
            return toRunDto(existing);
        }

        SatelliteObservation obs = requireObservationInFarm(farmId, req.observationId());
        if (obs.getBandSamplesJson() == null || obs.getBandSamplesJson().isEmpty()) {
            throw new IllegalArgumentException("satellite observation has no band_samples_json for local index calculation");
        }

        SpatialProcessingRun run = new SpatialProcessingRun();
        run.setFarmId(farmId);
        run.setPipelineKey(PIPELINE_KEY);
        run.setPipelineVersion(PIPELINE_VERSION);
        run.setSourceDatasetId(obs.getId());
        run.setStatus("queued");
        run.setAttemptCount(0);
        run.setMaxAttempts(3);
        run.setIdempotencyKey(idempotencyKey);
        run.setConfigJson(req.configJson() == null ? Map.of("sceneId", obs.getSceneId()) : req.configJson());
        run.setResultSummary(Map.of());
        run.setRequestedBy(userId);
        runs.insert(run);

        obs.setProcessingStatus("queued");
        observations.updateById(obs);
        return toRunDto(runs.selectById(run.getId()));
    }

    @Transactional
    public SpatialProcessingRunDto retryRun(UUID farmId, UUID runId) {
        SpatialProcessingRun run = requireRunInFarm(farmId, runId);
        if (!"failed".equals(run.getStatus())) {
            throw new IllegalArgumentException("only failed satellite runs can be retried (status: " + run.getStatus() + ")");
        }
        run.setStatus("queued");
        run.setErrorDetail(null);
        if (run.getAttemptCount() != null && run.getMaxAttempts() != null && run.getAttemptCount() >= run.getMaxAttempts()) {
            run.setMaxAttempts(run.getAttemptCount() + 1);
        }
        runs.updateById(run);
        return toRunDto(runs.selectById(run.getId()));
    }

    @Transactional
    public SpatialProcessingRunDto executeRun(UUID farmId, UUID runId) {
        markRunStarted(farmId, runId);
        try {
            executeClaimedRun(farmId, runId);
        } catch (Exception e) {
            markRunFailed(farmId, runId, e.getMessage());
        }
        return toRunDto(runs.selectById(runId));
    }

    /** Marks a claimed run as running and increments attempt_count (called in its own tx by SatelliteWorker). */
    public void markRunStarted(UUID farmId, UUID runId) {
        SpatialProcessingRun run = requireRunInFarm(farmId, runId);
        run.setStatus("running");
        run.setAttemptCount((run.getAttemptCount() == null ? 0 : run.getAttemptCount()) + 1);
        run.setStartedAt(OffsetDateTime.now(ZoneOffset.UTC));
        runs.updateById(run);
    }

    /** Executes the satellite job work; propagates exceptions so the caller's tx rolls back cleanly. */
    public void executeClaimedRun(UUID farmId, UUID runId) {
        SpatialProcessingRun run = requireRunInFarm(farmId, runId);
        SatelliteObservation obs = requireObservationInFarm(farmId, run.getSourceDatasetId());
        Map<String, Object> bands = obs.getBandSamplesJson() == null ? Map.of() : obs.getBandSamplesJson();
        List<Zone> farmZones = zones.selectList(new LambdaQueryWrapper<Zone>()
                .eq(Zone::getFarmId, farmId).orderByAsc(Zone::getCode));
        Map<UUID, UUID> zoneSfvIds = new HashMap<>();
        for (SpatialQueryDao.ZoneTerrainGeometry zg : spatialDao.queryZoneGeometriesForTerrain(farmId)) {
            zoneSfvIds.put(zg.zoneId(), zg.featureVersionId());
        }

        int validCount = 0;
        int cloudyCount = 0;
        for (Zone z : farmZones) {
            var pixels = VegetationIndexCalculator.parseZonePixelsFromJson(bands.get(z.getCode()));
            var m = VegetationIndexCalculator.compute(pixels);

            spatialDao.demoteLatestVegetationIndex(farmId, z.getId(), obs.getObservationDate());

            VegetationIndexResult vir = new VegetationIndexResult();
            vir.setFarmId(farmId);
            vir.setObservationId(obs.getId());
            vir.setRunId(run.getId());
            vir.setZoneId(z.getId());
            vir.setSpatialFeatureVersionId(zoneSfvIds.get(z.getId()));
            vir.setObservationDate(obs.getObservationDate());
            vir.setIsLatest(true);
            vir.setObservationQuality(m.observationQuality());
            vir.setValidPixelRatio(m.validPixelRatio());
            vir.setCloudMaskedPct(m.cloudMaskedPct());
            vir.setNdviMean(m.ndviMean());
            vir.setNdviMin(m.ndviMin());
            vir.setNdviMax(m.ndviMax());
            vir.setNdviStd(m.ndviStd());
            vir.setNdwiMean(m.ndwiMean());
            vir.setNdwiMin(m.ndwiMin());
            vir.setNdwiMax(m.ndwiMax());
            vir.setEviMean(m.eviMean());
            vir.setEviMin(m.eviMin());
            vir.setEviMax(m.eviMax());
            vir.setSuggestedFCover(m.suggestedFCover());
            vir.setAdvisoryNote(m.advisoryNote());
            vir.setSampleCount(m.sampleCount());
            results.insert(vir);

            if ("valid".equals(m.observationQuality()) || "partial_cloud".equals(m.observationQuality())) {
                validCount++;
            } else {
                cloudyCount++;
            }
        }

        obs.setProcessingStatus(validCount == 0 ? "cloudy_skipped" : "processed");
        observations.updateById(obs);

        run.setStatus("completed");
        run.setFinishedAt(OffsetDateTime.now(ZoneOffset.UTC));
        run.setErrorDetail(null);
        run.setResultSummary(Map.of(
                "sceneId", obs.getSceneId(),
                "zonesProcessed", farmZones.size(),
                "validZones", validCount,
                "cloudyZones", cloudyCount,
                "pipelineVersion", PIPELINE_VERSION
        ));
        runs.updateById(run);
    }

    /** Records a run failure in a fresh transaction after the job work rolls back. */
    public void markRunFailed(UUID farmId, UUID runId, String errorDetail) {
        SpatialProcessingRun run = requireRunInFarm(farmId, runId);
        if (run.getSourceDatasetId() != null) {
            SatelliteObservation obs = observations.selectById(run.getSourceDatasetId());
            if (obs != null && farmId.equals(obs.getFarmId())) {
                obs.setProcessingStatus("failed");
                observations.updateById(obs);
            }
        }
        run.setStatus("failed");
        run.setFinishedAt(OffsetDateTime.now(ZoneOffset.UTC));
        run.setErrorDetail(errorDetail == null ? "satellite run failed" : errorDetail);
        runs.updateById(run);
    }

    // ------------------------------------------------------------------ queries & comparison

    public FarmSatelliteSummaryDto farmIndices(UUID farmId, LocalDate requestedDate) {
        List<LocalDate> available = spatialDao.listAvailableSatelliteDates(farmId);
        LocalDate targetDate = requestedDate != null ? requestedDate : (available.isEmpty() ? null : available.get(0));
        List<Zone> farmZones = zones.selectList(new LambdaQueryWrapper<Zone>()
                .eq(Zone::getFarmId, farmId).orderByAsc(Zone::getCode));
        Map<UUID, SpatialQueryDao.SubjectGeometry> geoms = farmZones.isEmpty()
                ? Map.of() : spatialDao.queryCurrentGeometriesForSubjects(
                        farmId, "zone", farmZones.stream().map(Zone::getId).toList());

        Map<UUID, VegetationIndexResult> byZone = new HashMap<>();
        SatelliteObservation obs = null;
        if (targetDate != null) {
            List<VegetationIndexResult> rows = results.selectList(new LambdaQueryWrapper<VegetationIndexResult>()
                    .eq(VegetationIndexResult::getFarmId, farmId)
                    .eq(VegetationIndexResult::getObservationDate, targetDate)
                    .eq(VegetationIndexResult::getIsLatest, true));
            for (VegetationIndexResult r : rows) byZone.put(r.getZoneId(), r);
            if (!rows.isEmpty()) obs = observations.selectById(rows.get(0).getObservationId());
        }

        int validCount = 0, partialCount = 0, unavailCount = 0;
        BigDecimal ndviSum = BigDecimal.ZERO, ndwiSum = BigDecimal.ZERO, eviSum = BigDecimal.ZERO;
        int ndviN = 0, ndwiN = 0, eviN = 0;
        List<VegetationIndexResultDto> outZones = new ArrayList<>(farmZones.size());

        for (Zone z : farmZones) {
            VegetationIndexResult r = byZone.get(z.getId());
            SpatialQueryDao.SubjectGeometry sg = geoms.get(z.getId());
            if (r == null) {
                unavailCount++;
                outZones.add(new VegetationIndexResultDto(
                        null, farmId, null, null, z.getId(), z.getCode(), z.getName(),
                        null, targetDate, false, "missing", null, null,
                        null, null, null, null, null, null, null, null, null, null,
                        null, "No observation available for selected date.", 0,
                        sg != null ? sg.centroidLon() : null, sg != null ? sg.centroidLat() : null,
                        sg != null ? sg.geometry() : null
                ));
                continue;
            }
            if ("valid".equals(r.getObservationQuality())) validCount++;
            else if ("partial_cloud".equals(r.getObservationQuality())) partialCount++;
            else unavailCount++;

            if (r.getNdviMean() != null) { ndviSum = ndviSum.add(r.getNdviMean()); ndviN++; }
            if (r.getNdwiMean() != null) { ndwiSum = ndwiSum.add(r.getNdwiMean()); ndwiN++; }
            if (r.getEviMean() != null) { eviSum = eviSum.add(r.getEviMean()); eviN++; }

            outZones.add(toResultDto(r, z, sg));
        }

        return new FarmSatelliteSummaryDto(
                farmId, targetDate, available,
                obs != null ? obs.getId() : null,
                obs != null ? obs.getSceneId() : null,
                obs != null ? obs.getSatellite() : null,
                obs != null ? obs.getCloudCoverPct() : null,
                obs != null ? obs.getResolutionM() : null,
                farmZones.size(), validCount, partialCount, unavailCount,
                ndviN == 0 ? null : ndviSum.divide(BigDecimal.valueOf(ndviN), 4, RoundingMode.HALF_UP),
                ndwiN == 0 ? null : ndwiSum.divide(BigDecimal.valueOf(ndwiN), 4, RoundingMode.HALF_UP),
                eviN == 0 ? null : eviSum.divide(BigDecimal.valueOf(eviN), 4, RoundingMode.HALF_UP),
                outZones
        );
    }

    public SatelliteComparisonDto compareDates(UUID farmId, LocalDate dateA, LocalDate dateB) {
        if (dateA == null || dateB == null) {
            throw new IllegalArgumentException("dateA and dateB are required");
        }
        FarmSatelliteSummaryDto sumA = farmIndices(farmId, dateA);
        FarmSatelliteSummaryDto sumB = farmIndices(farmId, dateB);
        Map<UUID, VegetationIndexResultDto> mapA = new HashMap<>();
        for (var z : sumA.zones()) mapA.put(z.zoneId(), z);
        Map<UUID, VegetationIndexResultDto> mapB = new HashMap<>();
        for (var z : sumB.zones()) mapB.put(z.zoneId(), z);

        int comparableCount = 0;
        List<SatelliteZoneDeltaDto> deltas = new ArrayList<>();
        for (var za : sumA.zones()) {
            var zb = mapB.get(za.zoneId());
            BigDecimal ndviA = za.ndviMean();
            BigDecimal ndviB = zb != null ? zb.ndviMean() : null;
            boolean comp = ndviA != null && ndviB != null;
            if (comp) comparableCount++;

            deltas.add(new SatelliteZoneDeltaDto(
                    za.zoneId(), za.code(), za.name(),
                    za.observationQuality(),
                    zb != null ? zb.observationQuality() : "missing",
                    comp,
                    ndviA, ndviB, diff(ndviB, ndviA),
                    za.ndwiMean(), zb != null ? zb.ndwiMean() : null, diff(zb != null ? zb.ndwiMean() : null, za.ndwiMean()),
                    za.eviMean(), zb != null ? zb.eviMean() : null, diff(zb != null ? zb.eviMean() : null, za.eviMean()),
                    za.centroidLon(), za.centroidLat(), za.geometry()
            ));
        }
        return new SatelliteComparisonDto(farmId, dateA, dateB, deltas.size(), comparableCount, deltas);
    }

    public List<VegetationIndexResultDto> zoneHistory(UUID farmId, UUID zoneId) {
        Zone z = zones.selectById(zoneId);
        if (z == null || !farmId.equals(z.getFarmId())) {
            throw new AccessDeniedException("access denied");
        }
        Map<UUID, SpatialQueryDao.SubjectGeometry> sg =
                spatialDao.queryCurrentGeometriesForSubjects(farmId, "zone", List.of(zoneId));
        return results.selectList(new LambdaQueryWrapper<VegetationIndexResult>()
                        .eq(VegetationIndexResult::getFarmId, farmId)
                        .eq(VegetationIndexResult::getZoneId, zoneId)
                        .eq(VegetationIndexResult::getIsLatest, true)
                        .orderByDesc(VegetationIndexResult::getObservationDate))
                .stream().map(r -> toResultDto(r, z, sg.get(zoneId))).toList();
    }

    // ------------------------------------------------------------------ guards & mapping

    private SatelliteObservation requireObservationInFarm(UUID farmId, UUID obsId) {
        SatelliteObservation o = observations.selectById(obsId);
        if (o == null || !farmId.equals(o.getFarmId())) {
            throw new AccessDeniedException("access denied");
        }
        return o;
    }

    private SpatialProcessingRun requireRunInFarm(UUID farmId, UUID runId) {
        SpatialProcessingRun r = runs.selectById(runId);
        if (r == null || !farmId.equals(r.getFarmId())) {
            throw new AccessDeniedException("access denied");
        }
        return r;
    }

    private static BigDecimal diff(BigDecimal b, BigDecimal a) {
        return (b != null && a != null) ? b.subtract(a).setScale(4, RoundingMode.HALF_UP) : null;
    }

    private static SatelliteObservationDto toDto(SatelliteObservation o) {
        return new SatelliteObservationDto(
                o.getId(), o.getFarmId(), o.getSceneId(), o.getSatellite(), o.getProductLevel(),
                o.getObservationDate(), o.getAcquiredAt(), o.getCloudCoverPct(), o.getResolutionM(),
                o.getStacItemUrl(), o.getSourceUri(), o.getTileUrlTemplate(), o.getProcessingStatus(),
                o.getMetadata() == null ? Map.of() : o.getMetadata(), o.getCreatedAt()
        );
    }

    private static SpatialProcessingRunDto toRunDto(SpatialProcessingRun r) {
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

    private static VegetationIndexResultDto toResultDto(
            VegetationIndexResult r, Zone z, SpatialQueryDao.SubjectGeometry sg
    ) {
        return new VegetationIndexResultDto(
                r.getId(), r.getFarmId(), r.getObservationId(), r.getRunId(), r.getZoneId(),
                z != null ? z.getCode() : null, z != null ? z.getName() : null,
                r.getSpatialFeatureVersionId(), r.getObservationDate(), Boolean.TRUE.equals(r.getIsLatest()),
                r.getObservationQuality(), r.getValidPixelRatio(), r.getCloudMaskedPct(),
                r.getNdviMean(), r.getNdviMin(), r.getNdviMax(), r.getNdviStd(),
                r.getNdwiMean(), r.getNdwiMin(), r.getNdwiMax(),
                r.getEviMean(), r.getEviMin(), r.getEviMax(),
                r.getSuggestedFCover(), r.getAdvisoryNote(),
                r.getSampleCount() == null ? 0 : r.getSampleCount(),
                sg != null ? sg.centroidLon() : null, sg != null ? sg.centroidLat() : null,
                sg != null ? sg.geometry() : null
        );
    }
}
