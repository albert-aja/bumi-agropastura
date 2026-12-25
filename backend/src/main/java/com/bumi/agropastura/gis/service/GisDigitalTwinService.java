package com.bumi.agropastura.gis.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.gis.HydraulicGraph;
import com.bumi.agropastura.gis.dto.GisDtos.*;
import com.bumi.agropastura.gis.entity.HydraulicEdge;
import com.bumi.agropastura.gis.entity.HydraulicNode;
import com.bumi.agropastura.gis.mapper.HydraulicEdgeMapper;
import com.bumi.agropastura.gis.mapper.HydraulicNodeMapper;
import com.bumi.agropastura.gis.mapper.SpatialQueryDao;
import com.bumi.agropastura.gis.twin.DigitalTwinAnalyzer;
import com.bumi.agropastura.gis.twin.DigitalTwinBenchmark;
import com.bumi.agropastura.mapper.FarmMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Unified Farm Digital Twin read-model service.
 * Temporally joins geography, crops, Flora snapshots, hydraulic topology, DEM terrain,
 * Sentinel-2 vegetation indices, weather/field readings, alerts, and IoT devices.
 * Never duplicates Flora calculation math.
 */
@Service
@RequiredArgsConstructor
public class GisDigitalTwinService {

    private final FarmMapper farms;
    private final HydraulicNodeMapper hydraulicNodes;
    private final HydraulicEdgeMapper hydraulicEdges;
    private final SpatialQueryDao spatialDao;

    public DigitalTwinStateDto state(UUID farmId, LocalDate requestedDate) {
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new IllegalArgumentException("farm not found: " + farmId);

        LocalDate asOfDate = requestedDate;
        if (asOfDate == null) {
            List<LocalDate> dates = spatialDao.queryDigitalTwinTimeline(farmId).stream()
                    .map(DigitalTwinTimelineEventDto::eventDate)
                    .filter(Objects::nonNull)
                    .toList();
            asOfDate = dates.isEmpty() ? LocalDate.now(ZoneOffset.UTC) : dates.get(0);
        }

        List<SpatialQueryDao.DigitalTwinZoneRow> rows = spatialDao.queryDigitalTwinZoneSnapshots(farmId, asOfDate);
        List<HydraulicNode> nodeRows = hydraulicNodes.selectList(new LambdaQueryWrapper<HydraulicNode>()
                .eq(HydraulicNode::getFarmId, farmId));
        List<HydraulicEdge> edgeRows = hydraulicEdges.selectList(new LambdaQueryWrapper<HydraulicEdge>()
                .eq(HydraulicEdge::getFarmId, farmId));

        int mapped = 0, activeBatch = 0, connected = 0, withFlora = 0, withTerrain = 0, withValidSat = 0;
        int totalAlerts = 0, totalDevices = 0;
        Map<String, Long> conditionCounts = new LinkedHashMap<>();
        List<DigitalTwinZoneDto> zoneDtos = new ArrayList<>(rows.size());

        for (SpatialQueryDao.DigitalTwinZoneRow r : rows) {
            if (r.featureVersionId() != null) mapped++;
            if ("active".equals(r.batchStatus())) activeBatch++;
            int srcCount = HydraulicGraph.connectedWaterSourceCountForZone(nodeRows, edgeRows, r.zoneId());
            boolean isConnected = srcCount > 0;
            if (isConnected) connected++;
            if (r.snapshotDate() != null) withFlora++;
            if (r.elevationMeanM() != null) withTerrain++;
            if (DigitalTwinAnalyzer.isValidSatellite(r.satelliteQuality())) withValidSat++;
            totalAlerts += r.activeAlertCount();
            totalDevices += r.attachedDeviceCount();

            String band = DigitalTwinAnalyzer.classifyConditionBand(
                    r.waterStatus(),
                    r.activeAlertCount(),
                    r.ndviMean(),
                    isConnected,
                    r.drainageClass(),
                    r.runoffRiskClass()
            );
            conditionCounts.merge(band, 1L, Long::sum);

            zoneDtos.add(new DigitalTwinZoneDto(
                    r.zoneId(), r.code(), r.name(), r.blockCode(), r.areaM2(), r.gisAreaM2(),
                    r.featureVersionId(), r.geometryVersion(), r.centroidLon(), r.centroidLat(), r.geometry(),
                    r.cropCode(), r.cropStage(), r.batchStatus(),
                    r.runId(), r.snapshotDate(), r.waterStatus(), r.openingMm(), r.closingMm(),
                    r.plannedIrrigationMm(), r.actualIrrigationMm(), r.effectiveIrrigationMm(),
                    r.rainfallMm(), r.tempMaxC(), r.et0Mm(),
                    r.activeAlertCount(), isConnected, srcCount,
                    r.elevationMeanM(), r.slopeMeanDeg(), r.slopeClass(), r.drainageClass(), r.runoffRiskClass(),
                    r.satelliteDate(), r.satelliteQuality(), r.ndviMean(), r.ndwiMean(), r.eviMean(), r.suggestedFCover(),
                    r.attachedDeviceCount(), band
            ));
        }

        List<DigitalTwinInsightDto> insights = DigitalTwinAnalyzer.deriveInsights(zoneDtos);

        return new DigitalTwinStateDto(
                farmId, farm.getCode(), farm.getName(), farm.getUtmSrid(), asOfDate,
                rows.size(), mapped, activeBatch, connected, withFlora, withTerrain, withValidSat,
                totalAlerts, totalDevices, conditionCounts, insights, zoneDtos
        );
    }

    /**
     * Multi-farm benchmark at one as-of date. The reference farm's date resolves exactly like {@link #state}
     * (null asOf -> its latest twin event date, else today UTC); every peer is evaluated at that same date.
     * Callers pass only farms the user may see in the reference farm's organization; the reference is always included.
     * Fails closed (AccessDenied) if any peer belongs to another organization. At most
     * {@link DigitalTwinBenchmark#MAX_FARMS} farms are computed (reference first, then by farm code).
     */
    public DigitalTwinBenchmarkDto benchmark(UUID referenceFarmId, LocalDate requestedDate, Collection<Farm> peerFarms) {
        Farm ref = farms.selectById(referenceFarmId);
        if (ref == null) throw new IllegalArgumentException("farm not found: " + referenceFarmId);
        Map<UUID, String> codes = new LinkedHashMap<>();
        for (Farm f : peerFarms) {
            if (f == null || !Objects.equals(ref.getOrganizationId(), f.getOrganizationId())) {
                throw new AccessDeniedException("benchmark peer outside the reference farm's organization");
            }
            codes.put(f.getId(), f.getCode());
        }
        codes.put(referenceFarmId, ref.getCode());

        List<UUID> selected = DigitalTwinBenchmark.selectFarms(referenceFarmId, codes, DigitalTwinBenchmark.MAX_FARMS);
        DigitalTwinStateDto reference = state(referenceFarmId, requestedDate);
        LocalDate asOfDate = reference.asOfDate();
        List<DigitalTwinStateDto> states = new ArrayList<>();
        states.add(reference);
        selected.stream().skip(1).forEach(id -> states.add(state(id, asOfDate)));
        return DigitalTwinBenchmark.build(referenceFarmId, asOfDate, states, codes.size());
    }

    public DigitalTwinTimelineDto timeline(UUID farmId) {
        List<DigitalTwinTimelineEventDto> events = spatialDao.queryDigitalTwinTimeline(farmId);
        List<LocalDate> dates = events.stream()
                .map(DigitalTwinTimelineEventDto::eventDate)
                .filter(Objects::nonNull)
                .distinct()
                .sorted(Comparator.reverseOrder())
                .toList();
        return new DigitalTwinTimelineDto(farmId, dates, events);
    }

    public DigitalTwinComparisonDto compare(UUID farmId, LocalDate dateA, LocalDate dateB) {
        if (dateA == null || dateB == null) {
            throw new IllegalArgumentException("dateA and dateB are required");
        }
        DigitalTwinStateDto a = state(farmId, dateA);
        DigitalTwinStateDto b = state(farmId, dateB);
        Map<UUID, DigitalTwinZoneDto> mapB = new HashMap<>();
        for (DigitalTwinZoneDto zb : b.zones()) mapB.put(zb.zoneId(), zb);

        int geomChangedCount = 0;
        List<DigitalTwinZoneDeltaDto> deltas = new ArrayList<>(a.zones().size());
        for (DigitalTwinZoneDto za : a.zones()) {
            DigitalTwinZoneDto zb = mapB.get(za.zoneId());
            if (zb == null) continue;
            boolean geomChanged = !Objects.equals(za.featureVersionId(), zb.featureVersionId());
            if (geomChanged) geomChangedCount++;
            deltas.add(new DigitalTwinZoneDeltaDto(
                    za.zoneId(),
                    za.code(),
                    za.name(),
                    geomChanged,
                    diff(zb.gisAreaM2(), za.gisAreaM2(), 2),
                    za.cropStage(),
                    zb.cropStage(),
                    za.waterStatus(),
                    zb.waterStatus(),
                    diff(zb.closingMm(), za.closingMm(), 2),
                    za.ndviMean(),
                    zb.ndviMean(),
                    diff(zb.ndviMean(), za.ndviMean(), 4),
                    zb.activeAlertCount() - za.activeAlertCount()
            ));
        }
        return new DigitalTwinComparisonDto(farmId, dateA, dateB, deltas.size(), geomChangedCount, deltas);
    }

    private static BigDecimal diff(BigDecimal b, BigDecimal a, int scale) {
        return (b != null && a != null) ? b.subtract(a).setScale(scale, RoundingMode.HALF_UP) : null;
    }
}
