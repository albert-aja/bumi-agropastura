package com.bumi.agropastura.water;

import com.bumi.agropastura.dto.PlaceDtos.PumpDto;
import com.bumi.agropastura.gis.dto.GisDtos.FeatureVersionCreateRequest;
import com.bumi.agropastura.gis.dto.GisDtos.FeatureVersionDto;
import com.bumi.agropastura.gis.dto.GisDtos.WaterSourceDto;
import com.bumi.agropastura.gis.mapper.SpatialQueryDao;
import com.bumi.agropastura.gis.service.GisService;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.setup.SetupDtos.ManifoldDto;
import com.bumi.agropastura.setup.SetupDtos.WaterNetworkDto;
import com.bumi.agropastura.water.WaterNetworkDtos.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Single source of truth for the unified water-network model, atomically synchronizing
 * operational tables (pumps, manifolds, irrigation_lines, *_links) with GIS hydraulic
 * topology tables (water_sources, hydraulic_nodes, hydraulic_edges, spatial_assets).
 *
 * <p>Advisory only: zero pump/valve/actuator control operations.
 * <p>Immutable history: geometry updates always append a new spatial_feature_versions row.
 * <p>Zero-vs-missing: unknown coordinates, flow rates, diameters, pressures, and lengths remain null.
 */
@Service
@RequiredArgsConstructor
public class WaterNetworkUnifiedService {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final GisService gis;
    private final SpatialQueryDao spatialDao;
    private final ObjectMapper json;

    // ------------------------------------------------------------------ unified graph read

    public WaterNetworkDto network(UUID farmId) {
        List<PumpDto> pumps = jdbc.query(
                "select id, code, name from pumps where farm_id = ? order by code, id",
                (rs, i) -> new PumpDto(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name")),
                farmId);

        List<ManifoldDto> manifolds = jdbc.query(
                "select id, code, name from manifolds where farm_id = ? order by code, id",
                (rs, i) -> new ManifoldDto(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name")),
                farmId);

        List<WaterSourceDto> waterSources = listWaterSources(farmId);

        List<RawNode> rawNodes = jdbc.query("""
                select n.id, n.farm_id, n.node_kind, n.code, n.name, n.linked_table, n.linked_id,
                       n.spatial_asset_id, n.elevation_m, n.status, n.metadata::text as metadata_json,
                       case
                           when n.linked_table = 'pumps' then p.status
                           when n.linked_table = 'manifolds' then m.status
                           when n.linked_table = 'water_sources' then ws.status
                           when n.linked_table = 'irrigation_lines' then il.status
                           else null
                       end as op_status,
                       p.rated_flow_l_min,
                       ppv.rated_power_w,
                       ppv.power_supply_id
                  from hydraulic_nodes n
                  left join pumps p on n.linked_table = 'pumps' and p.id = n.linked_id and p.farm_id = n.farm_id
                  left join manifolds m on n.linked_table = 'manifolds' and m.id = n.linked_id and m.farm_id = n.farm_id
                  left join water_sources ws on n.linked_table = 'water_sources' and ws.id = n.linked_id and ws.farm_id = n.farm_id
                  left join irrigation_lines il on n.linked_table = 'irrigation_lines' and il.id = n.linked_id and il.farm_id = n.farm_id
                  left join lateral (
                      select rated_power_w, power_supply_id
                        from pump_power_versions v
                       where v.farm_id = n.farm_id and v.pump_id = p.id
                       order by v.effective_from desc, v.seq desc
                       limit 1
                  ) ppv on p.id is not null
                 where n.farm_id = ?
                 order by n.node_kind, n.code, n.id
                """, (rs, i) -> new RawNode(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getString("node_kind"),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("linked_table"),
                rs.getObject("linked_id", UUID.class),
                rs.getObject("spatial_asset_id", UUID.class),
                rs.getBigDecimal("elevation_m"),
                rs.getString("status"),
                rs.getString("op_status"),
                rs.getBigDecimal("rated_flow_l_min"),
                rs.getBigDecimal("rated_power_w"),
                rs.getObject("power_supply_id", UUID.class),
                parseMap(rs.getString("metadata_json"))
        ), farmId);

        List<RawEdge> rawEdges = jdbc.query("""
                select e.id, e.farm_id, e.code, e.name, e.edge_kind, e.from_node_id, e.to_node_id,
                       e.linked_irrigation_line_id, il.code as line_code, il.name as line_name,
                       il.flow_rate_l_min as line_flow_l_min, il.status as op_status,
                       ilav.nominal_pressure_kpa,
                       e.spatial_asset_id, e.diameter_mm, e.rated_flow_l_min, e.allocation_fraction,
                       e.status, e.metadata::text as metadata_json
                  from hydraulic_edges e
                  left join irrigation_lines il on il.id = e.linked_irrigation_line_id and il.farm_id = e.farm_id
                  left join lateral (
                      select nominal_pressure_kpa
                        from irrigation_line_attribute_versions v
                       where v.farm_id = e.farm_id and v.irrigation_line_id = il.id
                       order by v.effective_from desc, v.created_at desc, v.id desc
                       limit 1
                  ) ilav on il.id is not null
                 where e.farm_id = ?
                 order by e.code, e.id
                """, (rs, i) -> new RawEdge(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("edge_kind"),
                rs.getObject("from_node_id", UUID.class),
                rs.getObject("to_node_id", UUID.class),
                rs.getObject("linked_irrigation_line_id", UUID.class),
                rs.getString("line_code"),
                rs.getString("line_name"),
                rs.getBigDecimal("line_flow_l_min"),
                rs.getBigDecimal("nominal_pressure_kpa"),
                rs.getObject("spatial_asset_id", UUID.class),
                rs.getBigDecimal("diameter_mm"),
                rs.getBigDecimal("rated_flow_l_min"),
                rs.getBigDecimal("allocation_fraction"),
                rs.getString("status"),
                rs.getString("op_status"),
                parseMap(rs.getString("metadata_json"))
        ), farmId);

        Set<UUID> assetIds = new HashSet<>();
        for (RawNode n : rawNodes) {
            if (n.spatialAssetId != null) assetIds.add(n.spatialAssetId);
        }
        for (RawEdge e : rawEdges) {
            if (e.spatialAssetId != null) assetIds.add(e.spatialAssetId);
        }

        Map<UUID, SpatialQueryDao.SubjectGeometry> assetGeoms = assetIds.isEmpty()
                ? Map.of() : spatialDao.queryCurrentGeometriesForSubjects(farmId, "spatial_asset", assetIds);
        Map<UUID, BigDecimal> assetLengths = loadAssetLengths(farmId, assetIds);

        List<WaterNetworkNodeDto> nodes = rawNodes.stream().map(n -> {
            SpatialQueryDao.SubjectGeometry sg = n.spatialAssetId == null ? null : assetGeoms.get(n.spatialAssetId);
            return new WaterNetworkNodeDto(
                    n.id, n.farmId, n.nodeKind, n.code, n.name, n.linkedTable, n.linkedId, n.spatialAssetId,
                    n.elevationM, n.status, n.opStatus, n.ratedFlowLMin, n.ratedPowerW, n.powerSupplyId,
                    sg == null ? null : sg.geometry(),
                    sg == null ? null : sg.centroidLon(),
                    sg == null ? null : sg.centroidLat(),
                    n.metadata
            );
        }).toList();

        List<WaterNetworkEdgeDto> edges = rawEdges.stream().map(e -> {
            SpatialQueryDao.SubjectGeometry sg = e.spatialAssetId == null ? null : assetGeoms.get(e.spatialAssetId);
            BigDecimal lengthM = e.spatialAssetId == null ? null : assetLengths.get(e.spatialAssetId);
            return new WaterNetworkEdgeDto(
                    e.id, e.farmId, e.code, e.name, e.edgeKind, e.fromNodeId, e.toNodeId,
                    e.linkedLineId, e.lineCode, e.lineName, e.lineFlowLMin, e.nominalPressureKpa,
                    e.spatialAssetId, e.diameterMm, e.ratedFlowLMin, e.allocationFraction,
                    e.status, e.opStatus,
                    sg == null ? null : sg.geometry(),
                    lengthM,
                    e.metadata
            );
        }).toList();

        List<WaterNetworkZoneLinkDto> zoneLinks = jdbc.query("""
                select zl.id, zl.farm_id, zl.zone_id, z.code as zone_code, z.name as zone_name,
                       zl.irrigation_line_id, il.code as line_code, il.name as line_name,
                       zl.allocation_fraction
                  from zone_irrigation_lines zl
                  join zones z on z.id = zl.zone_id and z.farm_id = zl.farm_id
                  join irrigation_lines il on il.id = zl.irrigation_line_id and il.farm_id = zl.farm_id
                 where zl.farm_id = ?
                 order by il.code, z.code, zl.id
                """, (rs, i) -> new WaterNetworkZoneLinkDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getObject("zone_id", UUID.class),
                rs.getString("zone_code"),
                rs.getString("zone_name"),
                rs.getObject("irrigation_line_id", UUID.class),
                rs.getString("line_code"),
                rs.getString("line_name"),
                rs.getBigDecimal("allocation_fraction")
        ), farmId);

        return new WaterNetworkDto(pumps, manifolds, waterSources, nodes, edges, zoneLinks);
    }

    // ------------------------------------------------------------------ water sources

    @Transactional
    public WaterSourceDto createWaterSource(UUID farmId, WaterSourceWriteRequest req, UUID userId) {
        String code = req.code().trim();
        String name = req.name().trim();
        String status = req.status() == null ? "active" : req.status();
        UUID assetId = null;
        if (req.geometry() != null) {
            assetId = createSpatialAsset(farmId, "water_source", "WS-" + code, name, null, null, status, userId);
            saveGeometry(farmId, assetId, req.geometry(), req.sourceSrid(), req.changeReason(), userId);
        }

        UUID sourceId = jdbc.queryForObject("""
                insert into water_sources (
                    farm_id, code, name, source_type, capacity_m3, reliable_flow_l_min,
                    status, spatial_asset_id, metadata, created_by
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?)
                returning id
                """, UUID.class,
                farmId, code, name, req.sourceType(), req.capacityM3(), req.reliableFlowLMin(),
                status, assetId, writeJson(req.metadata()), userId);

        String nodeStatus = "seasonal".equals(status) ? "active" : status;
        jdbc.update("""
                insert into hydraulic_nodes (
                    farm_id, node_kind, code, name, linked_table, linked_id,
                    spatial_asset_id, status, metadata, created_by
                ) values (?, 'water_source', ?, ?, 'water_sources', ?, ?, ?, ?::jsonb, ?)
                """,
                farmId, uniqueNodeCode(farmId, code, "WS"), name, sourceId, assetId, nodeStatus,
                writeJson(req.metadata()), userId);

        return getWaterSource(farmId, sourceId);
    }

    @Transactional
    public WaterSourceDto updateWaterSource(UUID farmId, UUID sourceId, WaterSourceWriteRequest req, UUID userId) {
        Map<String, Object> existing = requireRow("water_sources", farmId, sourceId, "id, code, spatial_asset_id");
        String code = req.code().trim();
        String name = req.name().trim();
        String status = req.status() == null ? "active" : req.status();
        UUID assetId = (UUID) existing.get("spatial_asset_id");

        if (req.geometry() != null) {
            if (assetId == null) {
                assetId = createSpatialAsset(farmId, "water_source", "WS-" + code, name, null, null, status, userId);
            }
            saveGeometry(farmId, assetId, req.geometry(), req.sourceSrid(), req.changeReason(), userId);
        }

        jdbc.update("""
                update water_sources
                   set code = ?, name = ?, source_type = ?, capacity_m3 = ?, reliable_flow_l_min = ?,
                       status = ?, spatial_asset_id = ?, metadata = ?::jsonb
                 where id = ? and farm_id = ?
                """,
                code, name, req.sourceType(), req.capacityM3(), req.reliableFlowLMin(),
                status, assetId, writeJson(req.metadata()), sourceId, farmId);

        String nodeStatus = "seasonal".equals(status) ? "active" : status;
        jdbc.update("""
                update hydraulic_nodes
                   set name = ?, status = ?, spatial_asset_id = ?, metadata = ?::jsonb
                 where farm_id = ? and linked_table = 'water_sources' and linked_id = ?
                """,
                name, nodeStatus, assetId, writeJson(req.metadata()), farmId, sourceId);

        return getWaterSource(farmId, sourceId);
    }

    @Transactional
    public WaterDeleteResultDto deleteOrRetireWaterSource(UUID farmId, UUID sourceId, boolean retire) {
        requireInFarm("water_sources", farmId, sourceId);
        if (retire) {
            jdbc.update("update water_sources set status = 'retired' where id = ? and farm_id = ?", sourceId, farmId);
            jdbc.update("""
                    update hydraulic_nodes set status = 'retired'
                     where farm_id = ? and linked_table = 'water_sources' and linked_id = ?
                    """, farmId, sourceId);
            return new WaterDeleteResultDto(sourceId, "retired", "retired");
        }
        Integer nodeEdges = jdbc.queryForObject("""
                select count(*) from hydraulic_edges e
                  join hydraulic_nodes n on n.farm_id = e.farm_id and n.linked_table = 'water_sources' and n.linked_id = ?
                 where e.farm_id = ? and (e.from_node_id = n.id or e.to_node_id = n.id)
                """, Integer.class, sourceId, farmId);
        if (nodeEdges != null && nodeEdges > 0) {
            throw new ConflictException("IN_USE_RETIRE_INSTEAD",
                    "water source is connected to hydraulic edges; retire it instead of deleting");
        }
        jdbc.update("""
                delete from hydraulic_nodes
                 where farm_id = ? and linked_table = 'water_sources' and linked_id = ?
                """, farmId, sourceId);
        jdbc.update("delete from water_sources where id = ? and farm_id = ?", sourceId, farmId);
        return new WaterDeleteResultDto(sourceId, "deleted", "deleted");
    }

    // ------------------------------------------------------------------ nodes

    @Transactional
    public WaterNetworkNodeDto createNode(UUID farmId, WaterNodeWriteRequest req, UUID userId) {
        String code = req.code().trim();
        String name = req.name().trim();
        String status = req.status() == null ? "active" : req.status();
        String linkedTable = req.linkedTable();
        UUID linkedId = req.linkedId();

        if ((linkedTable == null) != (linkedId == null)) {
            throw new IllegalArgumentException("linkedTable and linkedId must be provided together");
        }
        if (linkedTable != null) {
            requireLinkedInFarm(farmId, linkedTable, linkedId);
        } else if ("pump".equals(req.nodeKind())) {
            linkedTable = "pumps";
            linkedId = jdbc.queryForObject(
                    "insert into pumps (farm_id, code, name, rated_flow_l_min, status) values (?, ?, ?, ?, ?) returning id",
                    UUID.class, farmId, uniqueTableCode("pumps", farmId, code, "P"), name, req.ratedFlowLMin(), status);
        } else if ("manifold".equals(req.nodeKind())) {
            linkedTable = "manifolds";
            linkedId = jdbc.queryForObject(
                    "insert into manifolds (farm_id, code, name, status) values (?, ?, ?, ?) returning id",
                    UUID.class, farmId, uniqueTableCode("manifolds", farmId, code, "M"), name, status);
        }

        UUID assetId = null;
        if (req.geometry() != null) {
            String assetCat = assetCategoryForNode(req.nodeKind());
            assetId = createSpatialAsset(farmId, assetCat, "HN-" + code, name,
                    isAssetLinkable(linkedTable) ? linkedTable : null,
                    isAssetLinkable(linkedTable) ? linkedId : null,
                    status, userId);
            saveGeometry(farmId, assetId, req.geometry(), req.sourceSrid(), req.changeReason(), userId);
        }

        UUID nodeId = jdbc.queryForObject("""
                insert into hydraulic_nodes (
                    farm_id, node_kind, code, name, linked_table, linked_id,
                    spatial_asset_id, elevation_m, status, metadata, created_by
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?)
                returning id
                """, UUID.class,
                farmId, req.nodeKind(), code, name, linkedTable, linkedId,
                assetId, req.elevationM(), status, writeJson(req.metadata()), userId);

        return findNode(farmId, nodeId);
    }

    @Transactional
    public WaterNetworkNodeDto updateNode(UUID farmId, UUID nodeId, WaterNodeWriteRequest req, UUID userId) {
        Map<String, Object> existing = requireRow("hydraulic_nodes", farmId, nodeId,
                "id, code, node_kind, linked_table, linked_id, spatial_asset_id");
        String code = req.code().trim();
        String name = req.name().trim();
        String status = req.status() == null ? "active" : req.status();
        String linkedTable = (String) existing.get("linked_table");
        UUID linkedId = (UUID) existing.get("linked_id");
        UUID assetId = (UUID) existing.get("spatial_asset_id");

        if (req.geometry() != null) {
            if (assetId == null) {
                assetId = createSpatialAsset(farmId, assetCategoryForNode(req.nodeKind()), "HN-" + code, name,
                        isAssetLinkable(linkedTable) ? linkedTable : null,
                        isAssetLinkable(linkedTable) ? linkedId : null,
                        status, userId);
            }
            saveGeometry(farmId, assetId, req.geometry(), req.sourceSrid(), req.changeReason(), userId);
        }

        jdbc.update("""
                update hydraulic_nodes
                   set node_kind = ?, code = ?, name = ?, spatial_asset_id = ?,
                       elevation_m = ?, status = ?, metadata = ?::jsonb
                 where id = ? and farm_id = ?
                """,
                req.nodeKind(), code, name, assetId, req.elevationM(), status,
                writeJson(req.metadata()), nodeId, farmId);

        if ("pumps".equals(linkedTable) && linkedId != null) {
            if (req.ratedFlowLMin() != null) {
                jdbc.update("update pumps set name = ?, rated_flow_l_min = ?, status = ? where id = ? and farm_id = ?",
                        name, req.ratedFlowLMin(), status, linkedId, farmId);
            } else {
                jdbc.update("update pumps set name = ?, status = ? where id = ? and farm_id = ?",
                        name, status, linkedId, farmId);
            }
        } else if ("manifolds".equals(linkedTable) && linkedId != null) {
            jdbc.update("update manifolds set name = ?, status = ? where id = ? and farm_id = ?",
                    name, status, linkedId, farmId);
        } else if ("water_sources".equals(linkedTable) && linkedId != null) {
            jdbc.update("update water_sources set name = ?, status = ? where id = ? and farm_id = ?",
                    name, status, linkedId, farmId);
        }

        return findNode(farmId, nodeId);
    }

    @Transactional
    public WaterDeleteResultDto deleteOrRetireNode(UUID farmId, UUID nodeId, boolean retire) {
        Map<String, Object> existing = requireRow("hydraulic_nodes", farmId, nodeId,
                "id, linked_table, linked_id");
        String linkedTable = (String) existing.get("linked_table");
        UUID linkedId = (UUID) existing.get("linked_id");

        if (retire) {
            jdbc.update("update hydraulic_nodes set status = 'retired' where id = ? and farm_id = ?", nodeId, farmId);
            if ("pumps".equals(linkedTable) && linkedId != null) {
                jdbc.update("update pumps set status = 'retired' where id = ? and farm_id = ?", linkedId, farmId);
            } else if ("manifolds".equals(linkedTable) && linkedId != null) {
                jdbc.update("update manifolds set status = 'retired' where id = ? and farm_id = ?", linkedId, farmId);
            } else if ("water_sources".equals(linkedTable) && linkedId != null) {
                jdbc.update("update water_sources set status = 'retired' where id = ? and farm_id = ?", linkedId, farmId);
            }
            return new WaterDeleteResultDto(nodeId, "retired", "retired");
        }

        Integer edgeCount = jdbc.queryForObject(
                "select count(*) from hydraulic_edges where farm_id = ? and (from_node_id = ? or to_node_id = ?)",
                Integer.class, farmId, nodeId, nodeId);
        if (edgeCount != null && edgeCount > 0) {
            throw new ConflictException("IN_USE_RETIRE_INSTEAD",
                    "hydraulic node has connected edges; retire it instead of deleting");
        }
        if ("pumps".equals(linkedTable) && linkedId != null && isPumpInUse(farmId, linkedId)) {
            throw new ConflictException("IN_USE_RETIRE_INSTEAD",
                    "pump is referenced by historical records or links; retire it instead of deleting");
        }
        if ("manifolds".equals(linkedTable) && linkedId != null && isManifoldInUse(farmId, linkedId)) {
            throw new ConflictException("IN_USE_RETIRE_INSTEAD",
                    "manifold is referenced by operational links; retire it instead of deleting");
        }

        jdbc.update("delete from hydraulic_nodes where id = ? and farm_id = ?", nodeId, farmId);
        if ("pumps".equals(linkedTable) && linkedId != null) {
            jdbc.update("delete from pumps where id = ? and farm_id = ?", linkedId, farmId);
        } else if ("manifolds".equals(linkedTable) && linkedId != null) {
            jdbc.update("delete from manifolds where id = ? and farm_id = ?", linkedId, farmId);
        }
        return new WaterDeleteResultDto(nodeId, "deleted", "deleted");
    }

    // ------------------------------------------------------------------ edges

    @Transactional
    public WaterNetworkEdgeDto createEdge(UUID farmId, WaterEdgeWriteRequest req, UUID userId) {
        if (req.fromNodeId().equals(req.toNodeId())) {
            throw new IllegalArgumentException("fromNodeId and toNodeId must differ");
        }
        Map<String, Object> fromNode = requireRow("hydraulic_nodes", farmId, req.fromNodeId(),
                "id, node_kind, linked_table, linked_id");
        Map<String, Object> toNode = requireRow("hydraulic_nodes", farmId, req.toNodeId(),
                "id, node_kind, linked_table, linked_id");

        String code = req.code().trim();
        String name = req.name().trim();
        String status = req.status() == null ? "active" : req.status();
        UUID lineId = req.linkedIrrigationLineId();

        if (lineId != null) {
            requireInFarm("irrigation_lines", farmId, lineId);
        } else if (Boolean.TRUE.equals(req.createIrrigationLine())) {
            if (req.ratedFlowLMin() == null) {
                throw new IllegalArgumentException("ratedFlowLMin is required when createIrrigationLine is true");
            }
            lineId = jdbc.queryForObject("""
                    insert into irrigation_lines (farm_id, code, name, flow_rate_l_min, status)
                    values (?, ?, ?, ?, ?) returning id
                    """, UUID.class,
                    farmId, uniqueTableCode("irrigation_lines", farmId, code, "L"), name, req.ratedFlowLMin(), status);
        }

        // Synchronize operational link tables atomically based on endpoint kinds
        syncOperationalLinks(farmId, fromNode, toNode, lineId, req.allocationFraction());

        UUID assetId = null;
        if (req.geometry() != null) {
            assetId = createSpatialAsset(farmId, "irrigation_line", "HE-" + code, name,
                    lineId == null ? null : "irrigation_lines", lineId, status, userId);
            saveGeometry(farmId, assetId, req.geometry(), req.sourceSrid(), req.changeReason(), userId);
        }

        UUID edgeId = jdbc.queryForObject("""
                insert into hydraulic_edges (
                    farm_id, code, name, edge_kind, from_node_id, to_node_id,
                    linked_irrigation_line_id, spatial_asset_id, diameter_mm, rated_flow_l_min,
                    allocation_fraction, status, metadata, created_by
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?)
                returning id
                """, UUID.class,
                farmId, code, name, req.edgeKind(), req.fromNodeId(), req.toNodeId(),
                lineId, assetId, req.diameterMm(), req.ratedFlowLMin(),
                req.allocationFraction(), status, writeJson(req.metadata()), userId);

        return findEdge(farmId, edgeId);
    }

    @Transactional
    public WaterNetworkEdgeDto updateEdge(UUID farmId, UUID edgeId, WaterEdgeWriteRequest req, UUID userId) {
        if (req.fromNodeId().equals(req.toNodeId())) {
            throw new IllegalArgumentException("fromNodeId and toNodeId must differ");
        }
        Map<String, Object> existing = requireRow("hydraulic_edges", farmId, edgeId,
                "id, code, linked_irrigation_line_id, spatial_asset_id");
        Map<String, Object> fromNode = requireRow("hydraulic_nodes", farmId, req.fromNodeId(),
                "id, node_kind, linked_table, linked_id");
        Map<String, Object> toNode = requireRow("hydraulic_nodes", farmId, req.toNodeId(),
                "id, node_kind, linked_table, linked_id");

        String code = req.code().trim();
        String name = req.name().trim();
        String status = req.status() == null ? "active" : req.status();
        UUID lineId = req.linkedIrrigationLineId() != null
                ? req.linkedIrrigationLineId()
                : (UUID) existing.get("linked_irrigation_line_id");
        if (lineId != null) {
            requireInFarm("irrigation_lines", farmId, lineId);
        }

        UUID assetId = (UUID) existing.get("spatial_asset_id");
        if (req.geometry() != null) {
            if (assetId == null) {
                assetId = createSpatialAsset(farmId, "irrigation_line", "HE-" + code, name,
                        lineId == null ? null : "irrigation_lines", lineId, status, userId);
            }
            saveGeometry(farmId, assetId, req.geometry(), req.sourceSrid(), req.changeReason(), userId);
        }

        jdbc.update("""
                update hydraulic_edges
                   set code = ?, name = ?, edge_kind = ?, from_node_id = ?, to_node_id = ?,
                       linked_irrigation_line_id = ?, spatial_asset_id = ?, diameter_mm = ?,
                       rated_flow_l_min = ?, allocation_fraction = ?, status = ?, metadata = ?::jsonb
                 where id = ? and farm_id = ?
                """,
                code, name, req.edgeKind(), req.fromNodeId(), req.toNodeId(),
                lineId, assetId, req.diameterMm(), req.ratedFlowLMin(), req.allocationFraction(),
                status, writeJson(req.metadata()), edgeId, farmId);

        if (lineId != null) {
            if (req.ratedFlowLMin() != null) {
                jdbc.update("update irrigation_lines set name = ?, flow_rate_l_min = ?, status = ? where id = ? and farm_id = ?",
                        name, req.ratedFlowLMin(), status, lineId, farmId);
            } else {
                jdbc.update("update irrigation_lines set name = ?, status = ? where id = ? and farm_id = ?",
                        name, status, lineId, farmId);
            }
            syncOperationalLinks(farmId, fromNode, toNode, lineId, req.allocationFraction());
        } else {
            syncOperationalLinks(farmId, fromNode, toNode, null, req.allocationFraction());
        }

        return findEdge(farmId, edgeId);
    }

    @Transactional
    public WaterDeleteResultDto deleteOrRetireEdge(UUID farmId, UUID edgeId, boolean retire) {
        Map<String, Object> existing = requireRow("hydraulic_edges", farmId, edgeId,
                "id, linked_irrigation_line_id");
        UUID lineId = (UUID) existing.get("linked_irrigation_line_id");

        if (retire) {
            jdbc.update("update hydraulic_edges set status = 'retired' where id = ? and farm_id = ?", edgeId, farmId);
            if (lineId != null) {
                jdbc.update("update irrigation_lines set status = 'retired' where id = ? and farm_id = ?", lineId, farmId);
            }
            return new WaterDeleteResultDto(edgeId, "retired", "retired");
        }

        if (lineId != null && isLineInUse(farmId, lineId)) {
            throw new ConflictException("IN_USE_RETIRE_INSTEAD",
                    "irrigation line is referenced by historical plans, events, or calculation runs; retire it instead of deleting");
        }
        jdbc.update("delete from hydraulic_edges where id = ? and farm_id = ?", edgeId, farmId);
        return new WaterDeleteResultDto(edgeId, "deleted", "deleted");
    }

    // ------------------------------------------------------------------ zone links

    @Transactional
    public WaterNetworkZoneLinkDto upsertZoneLink(UUID farmId, WaterZoneLinkWriteRequest req) {
        requireInFarm("zones", farmId, req.zoneId());
        requireInFarm("irrigation_lines", farmId, req.irrigationLineId());

        BigDecimal otherShares = jdbc.queryForObject("""
                select coalesce(sum(allocation_fraction), 0)
                  from zone_irrigation_lines
                 where farm_id = ? and irrigation_line_id = ? and zone_id <> ?
                """, BigDecimal.class, farmId, req.irrigationLineId(), req.zoneId());
        if (otherShares != null && otherShares.add(req.allocationFraction()).compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("total allocationFraction for an irrigation line cannot exceed 1");
        }

        UUID linkId = jdbc.queryForObject("""
                insert into zone_irrigation_lines (farm_id, zone_id, irrigation_line_id, allocation_fraction)
                values (?, ?, ?, ?)
                on conflict (zone_id, irrigation_line_id)
                do update set allocation_fraction = excluded.allocation_fraction
                returning id
                """, UUID.class, farmId, req.zoneId(), req.irrigationLineId(), req.allocationFraction());

        return jdbc.queryForObject("""
                select zl.id, zl.farm_id, zl.zone_id, z.code as zone_code, z.name as zone_name,
                       zl.irrigation_line_id, il.code as line_code, il.name as line_name,
                       zl.allocation_fraction
                  from zone_irrigation_lines zl
                  join zones z on z.id = zl.zone_id and z.farm_id = zl.farm_id
                  join irrigation_lines il on il.id = zl.irrigation_line_id and il.farm_id = zl.farm_id
                 where zl.id = ? and zl.farm_id = ?
                """, (rs, i) -> new WaterNetworkZoneLinkDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getObject("zone_id", UUID.class),
                rs.getString("zone_code"),
                rs.getString("zone_name"),
                rs.getObject("irrigation_line_id", UUID.class),
                rs.getString("line_code"),
                rs.getString("line_name"),
                rs.getBigDecimal("allocation_fraction")
        ), linkId, farmId);
    }

    @Transactional
    public WaterDeleteResultDto deleteZoneLink(UUID farmId, UUID linkId) {
        int n = jdbc.update("delete from zone_irrigation_lines where id = ? and farm_id = ?", linkId, farmId);
        if (n == 0) {
            throw new AccessDeniedException("access denied");
        }
        return new WaterDeleteResultDto(linkId, "deleted", "deleted");
    }

    // ------------------------------------------------------------------ Setup wizard bridge

    /**
     * Projects operational rows created via SetupController into hydraulic_nodes and hydraulic_edges
     * without inventing map coordinates (spatial_asset_id remains null until placed in PR 2 editor).
     */
    @Transactional
    public void syncFromSetup(UUID farmId, UUID pumpId, UUID manifoldId, UUID lineId,
                              BigDecimal lineFlowLMin, List<SetupZoneShare> zoneShares) {
        UUID pumpNodeId = ensureLinkedNode(farmId, "pump", "pumps", pumpId, "P");
        UUID manifoldNodeId = ensureLinkedNode(farmId, "manifold", "manifolds", manifoldId, "M");

        // pump -> manifold main_line edge
        Integer hasPm = jdbc.queryForObject("""
                select count(*) from hydraulic_edges
                 where farm_id = ? and from_node_id = ? and to_node_id = ?
                """, Integer.class, farmId, pumpNodeId, manifoldNodeId);
        if (hasPm == null || hasPm == 0) {
            String edgeCode = uniqueEdgeCode(farmId, "PM-" + pumpId.toString().substring(0, 6));
            jdbc.update("""
                    insert into hydraulic_edges (farm_id, code, name, edge_kind, from_node_id, to_node_id, status)
                    values (?, ?, 'Pump -> Manifold', 'main_line', ?, ?, 'active')
                    """, farmId, edgeCode, pumpNodeId, manifoldNodeId);
        }

        // manifold -> zone lateral_line edges linked to irrigation_line_id
        for (SetupZoneShare zs : zoneShares) {
            UUID zoneNodeId = ensureLinkedNode(farmId, "zone_intake", "zones", zs.zoneId(), "Z");
            Integer hasMz = jdbc.queryForObject("""
                    select count(*) from hydraulic_edges
                     where farm_id = ? and from_node_id = ? and to_node_id = ? and linked_irrigation_line_id = ?
                    """, Integer.class, farmId, manifoldNodeId, zoneNodeId, lineId);
            if (hasMz == null || hasMz == 0) {
                String edgeCode = uniqueEdgeCode(farmId, "MLZ-" + lineId.toString().substring(0, 6) + "-" + zs.zoneId().toString().substring(0, 4));
                jdbc.update("""
                        insert into hydraulic_edges (
                            farm_id, code, name, edge_kind, from_node_id, to_node_id,
                            linked_irrigation_line_id, rated_flow_l_min, allocation_fraction, status
                        ) values (?, ?, 'Manifold -> Zone', 'lateral_line', ?, ?, ?, ?, ?, 'active')
                        """, farmId, edgeCode, manifoldNodeId, zoneNodeId, lineId, lineFlowLMin, zs.share());
            }
        }
    }

    public record SetupZoneShare(UUID zoneId, BigDecimal share) {}

    // ------------------------------------------------------------------ deterministic topology validation

    public WaterNetworkValidationDto validate(UUID farmId) {
        WaterNetworkDto graph = network(farmId);
        List<WaterNetworkValidationIssueDto> issues = new ArrayList<>();

        List<WaterNetworkNodeDto> activeNodes = graph.nodes().stream()
                .filter(n -> !"retired".equals(n.status()) && !"inactive".equals(n.status()))
                .toList();
        List<WaterNetworkEdgeDto> activeEdges = graph.edges().stream()
                .filter(e -> !"retired".equals(e.status()) && !"inactive".equals(e.status()))
                .toList();

        Map<UUID, WaterNetworkNodeDto> nodeById = new HashMap<>();
        for (WaterNetworkNodeDto n : activeNodes) nodeById.put(n.id(), n);

        // Build adjacency + in-degree for active edges whose endpoints are active
        Map<UUID, List<UUID>> outgoing = new HashMap<>();
        Map<UUID, Integer> inDegree = new HashMap<>();
        for (WaterNetworkNodeDto n : activeNodes) inDegree.put(n.id(), 0);
        for (WaterNetworkEdgeDto e : activeEdges) {
            if (!nodeById.containsKey(e.fromNodeId()) || !nodeById.containsKey(e.toNodeId())) continue;
            outgoing.computeIfAbsent(e.fromNodeId(), k -> new ArrayList<>()).add(e.toNodeId());
            inDegree.merge(e.toNodeId(), 1, Integer::sum);
        }

        // 1. Cycle detection (Kahn's algorithm)
        Deque<UUID> q = new ArrayDeque<>();
        for (Map.Entry<UUID, Integer> en : inDegree.entrySet()) {
            if (en.getValue() == 0) q.add(en.getKey());
        }
        int visited = 0;
        while (!q.isEmpty()) {
            UUID cur = q.poll();
            visited++;
            for (UUID nxt : outgoing.getOrDefault(cur, List.of())) {
                int rem = inDegree.merge(nxt, -1, Integer::sum);
                if (rem == 0) q.add(nxt);
            }
        }
        int cycleCount = 0;
        if (visited < activeNodes.size()) {
            cycleCount = activeNodes.size() - visited;
            for (Map.Entry<UUID, Integer> en : inDegree.entrySet()) {
                if (en.getValue() > 0) {
                    WaterNetworkNodeDto n = nodeById.get(en.getKey());
                    issues.add(new WaterNetworkValidationIssueDto(
                            "CYCLE_DETECTED", "warning", "node", n.id(),
                            "Node " + n.code() + " participates in a directed cycle"));
                }
            }
        }

        // 2. Reachability from active water_source (and separately from water_source/pump)
        Set<UUID> reachableFromSource = bfsFromKinds(activeNodes, outgoing, Set.of("water_source", "reservoir"));
        Set<UUID> reachableFromPumpOrSource = bfsFromKinds(activeNodes, outgoing, Set.of("water_source", "reservoir", "pump"));

        int orphanNodeCount = 0;
        for (WaterNetworkNodeDto n : activeNodes) {
            if ("water_source".equals(n.nodeKind()) || "reservoir".equals(n.nodeKind())) continue;
            if (!reachableFromSource.contains(n.id())) {
                orphanNodeCount++;
                issues.add(new WaterNetworkValidationIssueDto(
                        "ORPHAN_NODE", "warning", "node", n.id(),
                        "Node " + n.code() + " has no active upstream water source path"));
            }
        }

        // 3. Orphan active irrigation lines (no active edge with upstream source/pump path)
        Set<UUID> connectedLineIds = new HashSet<>();
        for (WaterNetworkEdgeDto e : activeEdges) {
            if (e.linkedIrrigationLineId() != null && reachableFromPumpOrSource.contains(e.fromNodeId())) {
                connectedLineIds.add(e.linkedIrrigationLineId());
            }
        }
        List<Map<String, Object>> activeLines = jdbc.queryForList(
                "select id, code from irrigation_lines where farm_id = ? and status = 'active' order by code",
                farmId);
        int orphanLineCount = 0;
        for (Map<String, Object> row : activeLines) {
            UUID lineId = (UUID) row.get("id");
            if (!connectedLineIds.contains(lineId)) {
                orphanLineCount++;
                issues.add(new WaterNetworkValidationIssueDto(
                        "ORPHAN_LINE", "warning", "irrigation_line", lineId,
                        "Irrigation line " + row.get("code") + " has no active upstream pump or water source path"));
            }
        }

        // 4. Disconnected zones (linked in zone_irrigation_lines but no active upstream path)
        Set<UUID> seenZones = new HashSet<>();
        int disconnectedZoneCount = 0;
        for (WaterNetworkZoneLinkDto zl : graph.zoneLinks()) {
            if (!seenZones.add(zl.zoneId())) continue;
            boolean hasPath = activeNodes.stream()
                    .filter(n -> "zones".equals(n.linkedTable()) && zl.zoneId().equals(n.linkedId()))
                    .anyMatch(n -> reachableFromPumpOrSource.contains(n.id()));
            if (!hasPath) {
                disconnectedZoneCount++;
                issues.add(new WaterNetworkValidationIssueDto(
                        "DISCONNECTED_ZONE", "warning", "zone", zl.zoneId(),
                        "Zone " + zl.zoneCode() + " is linked to irrigation lines without an active upstream path"));
            }
        }

        // 5. Unplaced assets (missing current map geometry)
        int unplacedAssetCount = 0;
        for (WaterNetworkNodeDto n : activeNodes) {
            if (n.geometry() == null) {
                unplacedAssetCount++;
                issues.add(new WaterNetworkValidationIssueDto(
                        "UNPLACED_ASSET", "info", "node", n.id(),
                        "Node " + n.code() + " has no map geometry yet"));
            }
        }
        for (WaterNetworkEdgeDto e : activeEdges) {
            if (e.geometry() == null) {
                unplacedAssetCount++;
                issues.add(new WaterNetworkValidationIssueDto(
                        "UNPLACED_ASSET", "info", "edge", e.id(),
                        "Edge " + e.code() + " has no map geometry yet"));
            }
        }

        // 6. Operational vs. GIS link drift (should be 0 after convergence)
        int driftCount = 0;
        for (String pair : List.of("water_sources:water source", "pumps:pump", "manifolds:manifold")) {
            String[] parts = pair.split(":");
            List<Map<String, Object>> missing = jdbc.queryForList("""
                    select t.id, t.code from %s t
                     where t.farm_id = ?
                       and not exists (
                           select 1 from hydraulic_nodes n
                            where n.farm_id = t.farm_id and n.linked_table = ? and n.linked_id = t.id
                       )
                    """.formatted(parts[0]), farmId, parts[0]);
            for (Map<String, Object> row : missing) {
                driftCount++;
                issues.add(new WaterNetworkValidationIssueDto(
                        "LINK_DRIFT", "warning", parts[0], (UUID) row.get("id"),
                        "Operational " + parts[1] + " " + row.get("code") + " has no linked hydraulic node"));
            }
        }

        return new WaterNetworkValidationDto(
                farmId,
                graph.waterSources().size(),
                graph.nodes().size(),
                graph.edges().size(),
                graph.zoneLinks().size(),
                cycleCount,
                orphanNodeCount,
                orphanLineCount,
                disconnectedZoneCount,
                unplacedAssetCount,
                driftCount,
                issues
        );
    }

    // ------------------------------------------------------------------ internals

    private List<WaterSourceDto> listWaterSources(UUID farmId) {
        return jdbc.query("""
                select id, farm_id, code, name, source_type, capacity_m3, reliable_flow_l_min,
                       status, spatial_asset_id, metadata::text as metadata_json, created_at
                  from water_sources
                 where farm_id = ?
                 order by code, id
                """, this::mapWaterSource, farmId);
    }

    private WaterSourceDto getWaterSource(UUID farmId, UUID id) {
        List<WaterSourceDto> list = jdbc.query("""
                select id, farm_id, code, name, source_type, capacity_m3, reliable_flow_l_min,
                       status, spatial_asset_id, metadata::text as metadata_json, created_at
                  from water_sources
                 where farm_id = ? and id = ?
                """, this::mapWaterSource, farmId, id);
        if (list.isEmpty()) throw new AccessDeniedException("access denied");
        return list.get(0);
    }

    private WaterSourceDto mapWaterSource(ResultSet rs, int i) throws SQLException {
        return new WaterSourceDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("source_type"),
                rs.getBigDecimal("capacity_m3"),
                rs.getBigDecimal("reliable_flow_l_min"),
                rs.getString("status"),
                rs.getObject("spatial_asset_id", UUID.class),
                parseMap(rs.getString("metadata_json")),
                rs.getObject("created_at", OffsetDateTime.class)
        );
    }

    private WaterNetworkNodeDto findNode(UUID farmId, UUID nodeId) {
        return network(farmId).nodes().stream()
                .filter(n -> n.id().equals(nodeId))
                .findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    private WaterNetworkEdgeDto findEdge(UUID farmId, UUID edgeId) {
        return network(farmId).edges().stream()
                .filter(e -> e.id().equals(edgeId))
                .findFirst()
                .orElseThrow(() -> new AccessDeniedException("access denied"));
    }

    private void syncOperationalLinks(UUID farmId, Map<String, Object> fromNode, Map<String, Object> toNode,
                                      UUID lineId, BigDecimal allocationFraction) {
        String fromTable = (String) fromNode.get("linked_table");
        UUID fromId = (UUID) fromNode.get("linked_id");
        String toTable = (String) toNode.get("linked_table");
        UUID toId = (UUID) toNode.get("linked_id");

        if ("pumps".equals(fromTable) && fromId != null && "manifolds".equals(toTable) && toId != null) {
            jdbc.update("""
                    insert into pump_manifold_links (farm_id, pump_id, manifold_id)
                    values (?, ?, ?) on conflict (pump_id, manifold_id) do nothing
                    """, farmId, fromId, toId);
        }
        if ("manifolds".equals(fromTable) && fromId != null && lineId != null) {
            jdbc.update("""
                    insert into manifold_line_links (farm_id, manifold_id, irrigation_line_id)
                    values (?, ?, ?) on conflict (manifold_id, irrigation_line_id) do nothing
                    """, farmId, fromId, lineId);
        }
        if ("zones".equals(toTable) && toId != null && lineId != null) {
            BigDecimal share = allocationFraction == null ? BigDecimal.ONE : allocationFraction;
            upsertZoneLink(farmId, new WaterZoneLinkWriteRequest(toId, lineId, share));
        }
    }

    private UUID ensureLinkedNode(UUID farmId, String nodeKind, String linkedTable, UUID linkedId, String prefix) {
        List<UUID> existing = jdbc.queryForList("""
                select id from hydraulic_nodes
                 where farm_id = ? and linked_table = ? and linked_id = ?
                """, UUID.class, farmId, linkedTable, linkedId);
        if (!existing.isEmpty()) return existing.get(0);

        Map<String, Object> op = jdbc.queryForMap(
                "select code, name from " + linkedTable + " where id = ? and farm_id = ?", linkedId, farmId);
        String code = uniqueNodeCode(farmId, (String) op.get("code"), prefix);
        return jdbc.queryForObject("""
                insert into hydraulic_nodes (farm_id, node_kind, code, name, linked_table, linked_id, status)
                values (?, ?, ?, ?, ?, ?, 'active') returning id
                """, UUID.class, farmId, nodeKind, code, op.get("name"), linkedTable, linkedId);
    }

    private UUID createSpatialAsset(UUID farmId, String category, String codePrefix, String name,
                                    String linkedTable, UUID linkedId, String status, UUID userId) {
        String assetCode = uniqueTableCode("spatial_assets", farmId, codePrefix, "A");
        String assetStatus = "seasonal".equals(status) ? "active" : status;
        return jdbc.queryForObject("""
                insert into spatial_assets (farm_id, asset_category, code, name, linked_table, linked_id, status, created_by)
                values (?, ?, ?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, farmId, category, assetCode, name, linkedTable, linkedId, assetStatus, userId);
    }

    private void saveGeometry(UUID farmId, UUID assetId, Map<String, Object> geometry,
                              Integer sourceSrid, String changeReason, UUID userId) {
        FeatureVersionDto fv = gis.saveFeatureVersion(
                farmId, "spatial_asset", assetId,
                new FeatureVersionCreateRequest(geometry, sourceSrid, "manual_draw", changeReason),
                userId, null);
        if (fv == null) {
            throw new IllegalStateException("failed to persist spatial feature version");
        }
    }

    private Map<UUID, BigDecimal> loadAssetLengths(UUID farmId, Set<UUID> assetIds) {
        if (assetIds.isEmpty()) return Map.of();
        String placeholders = String.join(",", Collections.nCopies(assetIds.size(), "?"));
        Object[] args = new Object[assetIds.size() + 1];
        args[0] = farmId;
        int idx = 1;
        for (UUID id : assetIds) args[idx++] = id;

        Map<UUID, BigDecimal> out = new HashMap<>();
        jdbc.query("""
                select subject_id, length_m
                  from spatial_feature_versions
                 where farm_id = ? and subject_type = 'spatial_asset' and is_current = true
                   and length_m is not null
                   and subject_id in (%s)
                """.formatted(placeholders), rs -> {
            out.put(rs.getObject("subject_id", UUID.class), rs.getBigDecimal("length_m"));
        }, args);
        return out;
    }

    private static Set<UUID> bfsFromKinds(List<WaterNetworkNodeDto> nodes, Map<UUID, List<UUID>> outgoing, Set<String> kinds) {
        Set<UUID> seen = new HashSet<>();
        Deque<UUID> q = new ArrayDeque<>();
        for (WaterNetworkNodeDto n : nodes) {
            if (kinds.contains(n.nodeKind()) && seen.add(n.id())) {
                q.add(n.id());
            }
        }
        while (!q.isEmpty()) {
            UUID cur = q.poll();
            for (UUID nxt : outgoing.getOrDefault(cur, List.of())) {
                if (seen.add(nxt)) q.add(nxt);
            }
        }
        return seen;
    }

    private boolean isPumpInUse(UUID farmId, UUID pumpId) {
        Integer n = jdbc.queryForObject("""
                select (select count(*) from pump_manifold_links where farm_id = ? and pump_id = ?)
                     + (select count(*) from pump_power_versions where farm_id = ? and pump_id = ?)
                """, Integer.class, farmId, pumpId, farmId, pumpId);
        return n != null && n > 0;
    }

    private boolean isManifoldInUse(UUID farmId, UUID manifoldId) {
        Integer n = jdbc.queryForObject("""
                select (select count(*) from pump_manifold_links where farm_id = ? and manifold_id = ?)
                     + (select count(*) from manifold_line_links where farm_id = ? and manifold_id = ?)
                """, Integer.class, farmId, manifoldId, farmId, manifoldId);
        return n != null && n > 0;
    }

    private boolean isLineInUse(UUID farmId, UUID lineId) {
        Integer n = jdbc.queryForObject("""
                select (select count(*) from irrigation_plans where farm_id = ? and irrigation_line_id = ?)
                     + (select count(*) from irrigation_events where farm_id = ? and irrigation_line_id = ?)
                     + (select count(*) from calculation_runs where farm_id = ? and subject_type = 'irrigation_line' and subject_id = ?)
                """, Integer.class, farmId, lineId, farmId, lineId, farmId, lineId);
        return n != null && n > 0;
    }

    private void requireInFarm(String table, UUID farmId, UUID id) {
        Integer ok = jdbc.queryForObject(
                "select count(*) from " + table + " where id = ? and farm_id = ?",
                Integer.class, id, farmId);
        if (ok == null || ok == 0) throw new AccessDeniedException("access denied");
    }

    private Map<String, Object> requireRow(String table, UUID farmId, UUID id, String cols) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select " + cols + " from " + table + " where id = ? and farm_id = ?", id, farmId);
        if (rows.isEmpty()) throw new AccessDeniedException("access denied");
        return rows.get(0);
    }

    private void requireLinkedInFarm(UUID farmId, String linkedTable, UUID linkedId) {
        switch (linkedTable) {
            case "water_sources", "pumps", "manifolds", "irrigation_lines", "zones", "spatial_assets" ->
                    requireInFarm(linkedTable, farmId, linkedId);
            default -> throw new IllegalArgumentException("unsupported linkedTable: " + linkedTable);
        }
    }

    private String uniqueNodeCode(UUID farmId, String base, String prefix) {
        return uniqueTableCode("hydraulic_nodes", farmId, base, prefix);
    }

    private String uniqueEdgeCode(UUID farmId, String base) {
        return uniqueTableCode("hydraulic_edges", farmId, base, "E");
    }

    private String uniqueTableCode(String table, UUID farmId, String base, String prefix) {
        String candidate = base.trim();
        Integer exists = jdbc.queryForObject(
                "select count(*) from " + table + " where farm_id = ? and code = ?",
                Integer.class, farmId, candidate);
        if (exists == null || exists == 0) return candidate;
        for (int i = 1; i <= 99; i++) {
            String alt = prefix + "-" + candidate + "-" + i;
            Integer altExists = jdbc.queryForObject(
                    "select count(*) from " + table + " where farm_id = ? and code = ?",
                    Integer.class, farmId, alt);
            if (altExists == null || altExists == 0) return alt;
        }
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private static String assetCategoryForNode(String nodeKind) {
        return switch (nodeKind) {
            case "water_source" -> "water_source";
            case "reservoir" -> "reservoir";
            case "storage" -> "water_storage";
            case "pump" -> "pump_station";
            case "manifold" -> "manifold_node";
            case "zone_intake" -> "irrigation_zone";
            case "outlet" -> "irrigation_outlet";
            case "drainage_outfall" -> "drainage_channel";
            default -> "custom";
        };
    }

    private static boolean isAssetLinkable(String linkedTable) {
        return "pumps".equals(linkedTable) || "manifolds".equals(linkedTable)
                || "irrigation_lines".equals(linkedTable) || "zones".equals(linkedTable);
    }

    private Map<String, Object> parseMap(String raw) {
        if (raw == null || raw.isBlank()) return Map.of();
        try {
            return json.readValue(raw, MAP_TYPE);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String writeJson(Map<String, Object> map) {
        try {
            return json.writeValueAsString(map == null ? Map.of() : map);
        } catch (Exception e) {
            return "{}";
        }
    }

    private record RawNode(
            UUID id, UUID farmId, String nodeKind, String code, String name,
            String linkedTable, UUID linkedId, UUID spatialAssetId,
            BigDecimal elevationM, String status, String opStatus,
            BigDecimal ratedFlowLMin, BigDecimal ratedPowerW, UUID powerSupplyId,
            Map<String, Object> metadata
    ) {}

    private record RawEdge(
            UUID id, UUID farmId, String code, String name, String edgeKind,
            UUID fromNodeId, UUID toNodeId, UUID linkedLineId,
            String lineCode, String lineName, BigDecimal lineFlowLMin, BigDecimal nominalPressureKpa,
            UUID spatialAssetId, BigDecimal diameterMm, BigDecimal ratedFlowLMin,
            BigDecimal allocationFraction, String status, String opStatus,
            Map<String, Object> metadata
    ) {}
}
