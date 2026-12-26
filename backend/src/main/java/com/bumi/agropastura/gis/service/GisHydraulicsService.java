package com.bumi.agropastura.gis.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.IrrigationLine;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.gis.HydraulicGraph;
import com.bumi.agropastura.gis.dto.GisDtos.*;
import com.bumi.agropastura.gis.entity.HydraulicEdge;
import com.bumi.agropastura.gis.entity.HydraulicNode;
import com.bumi.agropastura.gis.entity.SpatialAsset;
import com.bumi.agropastura.gis.entity.WaterSource;
import com.bumi.agropastura.gis.mapper.HydraulicEdgeMapper;
import com.bumi.agropastura.gis.mapper.HydraulicNodeMapper;
import com.bumi.agropastura.gis.mapper.SpatialAssetMapper;
import com.bumi.agropastura.gis.mapper.SpatialQueryDao;
import com.bumi.agropastura.gis.mapper.WaterSourceMapper;
import com.bumi.agropastura.mapper.IrrigationLineMapper;
import com.bumi.agropastura.mapper.ZoneMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * Explicit hydraulic topology service and Flora spatial water-balance aggregator.
 * Hydraulic connectivity is strictly edge-based (never geometric proximity).
 * Flora calculations are NEVER duplicated: snapshots are read straight from water_balance_snapshots.
 */
@Service
@RequiredArgsConstructor
public class GisHydraulicsService {

    private final WaterSourceMapper waterSources;
    private final HydraulicNodeMapper hydraulicNodes;
    private final HydraulicEdgeMapper hydraulicEdges;
    private final SpatialAssetMapper spatialAssets;
    private final IrrigationLineMapper irrigationLines;
    private final ZoneMapper zones;
    private final SpatialQueryDao spatialDao;
    private final HydraulicAlertProjector alertProjector;

    // ------------------------------------------------------------------ water sources

    public List<WaterSourceDto> listWaterSources(UUID farmId) {
        return waterSources.selectList(new LambdaQueryWrapper<WaterSource>()
                        .eq(WaterSource::getFarmId, farmId)
                        .orderByAsc(WaterSource::getCode))
                .stream().map(GisHydraulicsService::toDto).toList();
    }

    @Transactional
    public WaterSourceDto createWaterSource(UUID farmId, WaterSourceCreateRequest req, UUID userId) {
        if (req.spatialAssetId() != null) {
            requireAssetInFarm(farmId, req.spatialAssetId());
        }
        WaterSource ws = new WaterSource();
        ws.setFarmId(farmId);
        ws.setCode(req.code().trim());
        ws.setName(req.name().trim());
        ws.setSourceType(req.sourceType());
        ws.setCapacityM3(req.capacityM3());
        ws.setReliableFlowLMin(req.reliableFlowLMin());
        ws.setStatus(req.status() == null ? "active" : req.status());
        ws.setSpatialAssetId(req.spatialAssetId());
        ws.setMetadata(req.metadata() == null ? Map.of() : req.metadata());
        ws.setCreatedBy(userId);
        waterSources.insert(ws);
        return toDto(waterSources.selectById(ws.getId()));
    }

    // ------------------------------------------------------------------ network & CRUD

    public HydraulicNetworkDto network(UUID farmId) {
        List<WaterSourceDto> wsList = listWaterSources(farmId);
        List<HydraulicNode> nodeRows = hydraulicNodes.selectList(new LambdaQueryWrapper<HydraulicNode>()
                .eq(HydraulicNode::getFarmId, farmId)
                .orderByAsc(HydraulicNode::getNodeKind, HydraulicNode::getCode));
        List<HydraulicEdge> edgeRows = hydraulicEdges.selectList(new LambdaQueryWrapper<HydraulicEdge>()
                .eq(HydraulicEdge::getFarmId, farmId)
                .orderByAsc(HydraulicEdge::getCode));
        List<Zone> farmZones = zones.selectList(new LambdaQueryWrapper<Zone>()
                .eq(Zone::getFarmId, farmId)
                .orderByAsc(Zone::getCode));

        // Gather geometries from spatial_assets and linked zones
        Set<UUID> assetIds = new HashSet<>();
        Set<UUID> zoneIds = new HashSet<>();
        for (HydraulicNode n : nodeRows) {
            if (n.getSpatialAssetId() != null) assetIds.add(n.getSpatialAssetId());
            if ("zones".equals(n.getLinkedTable()) && n.getLinkedId() != null) zoneIds.add(n.getLinkedId());
        }
        for (HydraulicEdge e : edgeRows) {
            if (e.getSpatialAssetId() != null) assetIds.add(e.getSpatialAssetId());
        }

        Map<UUID, SpatialQueryDao.SubjectGeometry> assetGeoms = assetIds.isEmpty()
                ? Map.of() : spatialDao.queryCurrentGeometriesForSubjects(farmId, "spatial_asset", assetIds);
        Map<UUID, SpatialQueryDao.SubjectGeometry> zoneGeoms = zoneIds.isEmpty()
                ? Map.of() : spatialDao.queryCurrentGeometriesForSubjects(farmId, "zone", zoneIds);

        HydraulicAlertProjector.Projection live = alertProjector.project(farmId, nodeRows, edgeRows);

        Map<UUID, HydraulicNodeDto> nodeDtoMap = new LinkedHashMap<>();
        List<HydraulicNodeDto> nodeDtos = new ArrayList<>(nodeRows.size());
        for (HydraulicNode n : nodeRows) {
            SpatialQueryDao.SubjectGeometry sg = null;
            if (n.getSpatialAssetId() != null) {
                sg = assetGeoms.get(n.getSpatialAssetId());
            } else if ("zones".equals(n.getLinkedTable()) && n.getLinkedId() != null) {
                sg = zoneGeoms.get(n.getLinkedId());
            }
            HydraulicNodeDto dto = new HydraulicNodeDto(
                    n.getId(),
                    n.getFarmId(),
                    n.getNodeKind(),
                    n.getCode(),
                    n.getName(),
                    n.getLinkedTable(),
                    n.getLinkedId(),
                    n.getSpatialAssetId(),
                    n.getElevationM(),
                    n.getStatus(),
                    sg != null ? sg.geometry() : null,
                    sg != null ? sg.centroidLon() : null,
                    sg != null ? sg.centroidLat() : null,
                    n.getMetadata() == null ? Map.of() : n.getMetadata(),
                    live.nodes().getOrDefault(n.getId(), List.of())
            );
            nodeDtos.add(dto);
            nodeDtoMap.put(dto.id(), dto);
        }

        List<HydraulicEdgeDto> edgeDtos = new ArrayList<>(edgeRows.size());
        for (HydraulicEdge e : edgeRows) {
            Map<String, Object> geom = null;
            if (e.getSpatialAssetId() != null && assetGeoms.containsKey(e.getSpatialAssetId())) {
                geom = assetGeoms.get(e.getSpatialAssetId()).geometry();
            } else {
                // Visual fallback line strictly between connected node centroids (never infers new connectivity)
                HydraulicNodeDto from = nodeDtoMap.get(e.getFromNodeId());
                HydraulicNodeDto to = nodeDtoMap.get(e.getToNodeId());
                if (from != null && to != null
                        && from.centroidLon() != null && from.centroidLat() != null
                        && to.centroidLon() != null && to.centroidLat() != null) {
                    geom = Map.of(
                            "type", "LineString",
                            "coordinates", List.of(
                                    List.of(from.centroidLon(), from.centroidLat()),
                                    List.of(to.centroidLon(), to.centroidLat())
                            )
                    );
                }
            }
            edgeDtos.add(new HydraulicEdgeDto(
                    e.getId(),
                    e.getFarmId(),
                    e.getCode(),
                    e.getName(),
                    e.getEdgeKind(),
                    e.getFromNodeId(),
                    e.getToNodeId(),
                    e.getLinkedIrrigationLineId(),
                    e.getSpatialAssetId(),
                    e.getDiameterMm(),
                    e.getRatedFlowLMin(),
                    e.getAllocationFraction(),
                    e.getStatus(),
                    geom,
                    e.getMetadata() == null ? Map.of() : e.getMetadata(),
                    live.edges().getOrDefault(e.getId(), List.of())
            ));
        }

        List<UUID> connected = new ArrayList<>();
        List<UUID> unconnected = new ArrayList<>();
        for (Zone z : farmZones) {
            if (HydraulicGraph.connectedWaterSourceCountForZone(nodeRows, edgeRows, z.getId()) > 0) {
                connected.add(z.getId());
            } else {
                unconnected.add(z.getId());
            }
        }
        return new HydraulicNetworkDto(farmId, wsList, nodeDtos, edgeDtos, connected, unconnected);
    }

    @Transactional
    public HydraulicNodeDto createNode(UUID farmId, HydraulicNodeCreateRequest req, UUID userId) {
        if ((req.linkedTable() == null) != (req.linkedId() == null)) {
            throw new IllegalArgumentException("linkedTable and linkedId must be provided together");
        }
        if (req.spatialAssetId() != null) {
            requireAssetInFarm(farmId, req.spatialAssetId());
        }
        if (req.linkedTable() != null && req.linkedId() != null) {
            verifyLinkedInFarm(farmId, req.linkedTable(), req.linkedId());
        }
        HydraulicNode n = new HydraulicNode();
        n.setFarmId(farmId);
        n.setNodeKind(req.nodeKind());
        n.setCode(req.code().trim());
        n.setName(req.name().trim());
        n.setLinkedTable(req.linkedTable());
        n.setLinkedId(req.linkedId());
        n.setSpatialAssetId(req.spatialAssetId());
        n.setElevationM(req.elevationM());
        n.setStatus(req.status() == null ? "active" : req.status());
        n.setMetadata(req.metadata() == null ? Map.of() : req.metadata());
        n.setCreatedBy(userId);
        hydraulicNodes.insert(n);
        return network(farmId).nodes().stream()
                .filter(d -> d.id().equals(n.getId()))
                .findFirst()
                .orElseThrow();
    }

    @Transactional
    public HydraulicEdgeDto createEdge(UUID farmId, HydraulicEdgeCreateRequest req, UUID userId) {
        if (req.fromNodeId().equals(req.toNodeId())) {
            throw new IllegalArgumentException("fromNodeId and toNodeId must differ");
        }
        requireNodeInFarm(farmId, req.fromNodeId());
        requireNodeInFarm(farmId, req.toNodeId());
        if (req.linkedIrrigationLineId() != null) {
            IrrigationLine line = irrigationLines.selectById(req.linkedIrrigationLineId());
            if (line == null || !farmId.equals(line.getFarmId())) {
                throw new AccessDeniedException("access denied");
            }
        }
        if (req.spatialAssetId() != null) {
            requireAssetInFarm(farmId, req.spatialAssetId());
        }

        HydraulicEdge e = new HydraulicEdge();
        e.setFarmId(farmId);
        e.setCode(req.code().trim());
        e.setName(req.name().trim());
        e.setEdgeKind(req.edgeKind());
        e.setFromNodeId(req.fromNodeId());
        e.setToNodeId(req.toNodeId());
        e.setLinkedIrrigationLineId(req.linkedIrrigationLineId());
        e.setSpatialAssetId(req.spatialAssetId());
        e.setDiameterMm(req.diameterMm());
        e.setRatedFlowLMin(req.ratedFlowLMin());
        e.setAllocationFraction(req.allocationFraction());
        e.setStatus(req.status() == null ? "active" : req.status());
        e.setMetadata(req.metadata() == null ? Map.of() : req.metadata());
        e.setCreatedBy(userId);
        hydraulicEdges.insert(e);
        return network(farmId).edges().stream()
                .filter(d -> d.id().equals(e.getId()))
                .findFirst()
                .orElseThrow();
    }

    public HydraulicTraceDto trace(UUID farmId, UUID nodeId, String direction) {
        requireNodeInFarm(farmId, nodeId);
        List<HydraulicNode> nodeRows = hydraulicNodes.selectList(new LambdaQueryWrapper<HydraulicNode>()
                .eq(HydraulicNode::getFarmId, farmId));
        List<HydraulicEdge> edgeRows = hydraulicEdges.selectList(new LambdaQueryWrapper<HydraulicEdge>()
                .eq(HydraulicEdge::getFarmId, farmId));
        HydraulicGraph.TraceResult r = HydraulicGraph.trace(nodeRows, edgeRows, nodeId, direction);
        return new HydraulicTraceDto(
                farmId,
                nodeId,
                r.direction(),
                r.upstreamNodeIds(),
                r.downstreamNodeIds(),
                r.traversedEdgeIds(),
                r.reachedZoneIds()
        );
    }

    // ------------------------------------------------------------------ Flora spatial water balance

    public FloraSpatialSummaryDto floraWaterBalance(UUID farmId, LocalDate asOfDate) {
        List<SpatialQueryDao.FloraZoneRow> rawRows = spatialDao.queryFloraZoneSpatialRows(farmId, asOfDate);
        List<HydraulicNode> nodeRows = hydraulicNodes.selectList(new LambdaQueryWrapper<HydraulicNode>()
                .eq(HydraulicNode::getFarmId, farmId));
        List<HydraulicEdge> edgeRows = hydraulicEdges.selectList(new LambdaQueryWrapper<HydraulicEdge>()
                .eq(HydraulicEdge::getFarmId, farmId));

        int mappedCount = 0;
        int connectedCount = 0;
        int withSnapshot = 0;
        Map<String, Long> statusCounts = new LinkedHashMap<>();
        BigDecimal totalPlanned = BigDecimal.ZERO;
        BigDecimal totalActual = BigDecimal.ZERO;
        BigDecimal totalEffective = BigDecimal.ZERO;
        List<UUID> deficitZones = new ArrayList<>();
        List<UUID> coverageGaps = new ArrayList<>();
        List<FloraZoneSpatialDto> outZones = new ArrayList<>(rawRows.size());

        for (SpatialQueryDao.FloraZoneRow row : rawRows) {
            boolean hasGeom = row.featureVersionId() != null && row.geometry() != null;
            if (hasGeom) mappedCount++;

            int sourceCount = HydraulicGraph.connectedWaterSourceCountForZone(nodeRows, edgeRows, row.zoneId());
            boolean connected = sourceCount > 0;
            if (connected) connectedCount++; else coverageGaps.add(row.zoneId());

            if (row.snapshotId() != null) {
                withSnapshot++;
                String st = row.waterStatus() == null ? "UNKNOWN" : row.waterStatus();
                statusCounts.merge(st, 1L, Long::sum);
                if ("STRESS".equals(st) || "CRITICAL".equals(st)) {
                    deficitZones.add(row.zoneId());
                }
            }

            BigDecimal planned = row.plannedIrrigationMm();
            BigDecimal actual = row.actualIrrigationMm();
            BigDecimal effective = row.effectiveIrrigationMm();
            if (planned != null) totalPlanned = totalPlanned.add(planned);
            if (actual != null) totalActual = totalActual.add(actual);
            if (effective != null) totalEffective = totalEffective.add(effective);

            BigDecimal delta = (actual != null && planned != null)
                    ? actual.subtract(planned).setScale(2, RoundingMode.HALF_UP) : null;
            BigDecimal efficiencyPct = (effective != null && actual != null && actual.compareTo(BigDecimal.ZERO) > 0)
                    ? effective.multiply(BigDecimal.valueOf(100)).divide(actual, 2, RoundingMode.HALF_UP) : null;

            outZones.add(new FloraZoneSpatialDto(
                    row.zoneId(),
                    row.code(),
                    row.name(),
                    row.areaM2(),
                    row.gisAreaM2(),
                    hasGeom,
                    row.featureVersionId(),
                    row.centroidLon(),
                    row.centroidLat(),
                    row.geometry(),
                    row.snapshotId(),
                    row.runId(),
                    row.snapshotDate(),
                    row.waterStatus(),
                    row.openingMm(),
                    row.closingMm(),
                    planned,
                    actual,
                    effective,
                    delta,
                    efficiencyPct,
                    connected,
                    sourceCount
            ));
        }

        return new FloraSpatialSummaryDto(
                farmId,
                asOfDate,
                asOfDate == null ? "latest_accepted" : "as_of_date",
                rawRows.size(),
                mappedCount,
                connectedCount,
                withSnapshot,
                statusCounts,
                totalPlanned.setScale(2, RoundingMode.HALF_UP),
                totalActual.setScale(2, RoundingMode.HALF_UP),
                totalEffective.setScale(2, RoundingMode.HALF_UP),
                deficitZones,
                coverageGaps,
                outZones
        );
    }

    // ------------------------------------------------------------------ guards & mapping

    private void requireAssetInFarm(UUID farmId, UUID assetId) {
        SpatialAsset a = spatialAssets.selectById(assetId);
        if (a == null || !farmId.equals(a.getFarmId())) {
            throw new AccessDeniedException("access denied");
        }
    }

    private void requireNodeInFarm(UUID farmId, UUID nodeId) {
        HydraulicNode n = hydraulicNodes.selectById(nodeId);
        if (n == null || !farmId.equals(n.getFarmId())) {
            throw new AccessDeniedException("access denied");
        }
    }

    private void verifyLinkedInFarm(UUID farmId, String linkedTable, UUID linkedId) {
        boolean ok = switch (linkedTable) {
            case "water_sources" -> {
                WaterSource ws = waterSources.selectById(linkedId);
                yield ws != null && farmId.equals(ws.getFarmId());
            }
            case "zones" -> {
                Zone z = zones.selectById(linkedId);
                yield z != null && farmId.equals(z.getFarmId());
            }
            case "spatial_assets" -> {
                SpatialAsset a = spatialAssets.selectById(linkedId);
                yield a != null && farmId.equals(a.getFarmId());
            }
            case "irrigation_lines" -> {
                IrrigationLine l = irrigationLines.selectById(linkedId);
                yield l != null && farmId.equals(l.getFarmId());
            }
            case "pumps", "manifolds" -> spatialDao.existsInFarmTable(farmId, linkedTable, linkedId);
            default -> false;
        };
        if (!ok) throw new AccessDeniedException("access denied");
    }

    private static WaterSourceDto toDto(WaterSource ws) {
        return new WaterSourceDto(
                ws.getId(),
                ws.getFarmId(),
                ws.getCode(),
                ws.getName(),
                ws.getSourceType(),
                ws.getCapacityM3(),
                ws.getReliableFlowLMin(),
                ws.getStatus(),
                ws.getSpatialAssetId(),
                ws.getMetadata() == null ? Map.of() : ws.getMetadata(),
                ws.getCreatedAt()
        );
    }
}
