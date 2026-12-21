package com.bumi.agropastura.gis.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.Block;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.gis.GeoMath;
import com.bumi.agropastura.gis.dto.GisDtos.*;
import com.bumi.agropastura.gis.entity.SpatialAsset;
import com.bumi.agropastura.gis.entity.SpatialHierarchyNode;
import com.bumi.agropastura.gis.entity.SpatialLayer;
import com.bumi.agropastura.gis.mapper.SpatialAssetMapper;
import com.bumi.agropastura.gis.mapper.SpatialHierarchyNodeMapper;
import com.bumi.agropastura.gis.mapper.SpatialLayerMapper;
import com.bumi.agropastura.gis.mapper.SpatialQueryDao;
import com.bumi.agropastura.mapper.BlockMapper;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.mapper.LockMapper;
import com.bumi.agropastura.mapper.ZoneMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Core geospatial service: summary, configurable hierarchy, spatial assets, versioned geometries,
 * layer definitions, measurements, search, and explicit zone area reconciliation.
 * Authorization is enforced by GisController via FarmAccessGuard before calling these methods.
 */
@Service
@RequiredArgsConstructor
public class GisService {

    public static final Set<String> VALID_SUBJECT_TYPES = Set.of("farm", "block", "zone", "hierarchy_node", "spatial_asset");

    private final FarmMapper farms;
    private final BlockMapper blocks;
    private final ZoneMapper zones;
    private final SpatialHierarchyNodeMapper hierarchyNodes;
    private final SpatialAssetMapper assets;
    private final SpatialLayerMapper layers;
    private final SpatialQueryDao spatialDao;
    private final LockMapper locks;
    private final ObjectMapper json;

    // ------------------------------------------------------------------ summary

    public GisSummaryDto summary(UUID farmId) {
        Farm farm = requireFarm(farmId);
        List<Double> bbox = spatialDao.farmBbox(farmId);
        Map<String, Long> counts = spatialDao.featureCounts(farmId);
        long layerCount = layers.selectCount(new LambdaQueryWrapper<SpatialLayer>().eq(SpatialLayer::getFarmId, farmId));
        return new GisSummaryDto(
                farmId,
                farm.getUtmSrid(),
                !Boolean.FALSE.equals(farm.getEnforceNonOverlappingZones()),
                bbox,
                counts,
                (int) layerCount
        );
    }

    // ------------------------------------------------------------------ hierarchy

    public List<HierarchyNodeDto> listHierarchy(UUID farmId) {
        return hierarchyNodes.selectList(new LambdaQueryWrapper<SpatialHierarchyNode>()
                        .eq(SpatialHierarchyNode::getFarmId, farmId)
                        .orderByAsc(SpatialHierarchyNode::getNodeType, SpatialHierarchyNode::getCode))
                .stream().map(GisService::toDto).toList();
    }

    @Transactional
    public HierarchyNodeDto createHierarchyNode(UUID farmId, HierarchyNodeCreateRequest req, UUID userId) {
        if ((req.linkedTable() == null) != (req.linkedId() == null)) {
            throw new IllegalArgumentException("linkedTable and linkedId must be provided together");
        }
        if (req.parentId() != null) {
            SpatialHierarchyNode parent = hierarchyNodes.selectById(req.parentId());
            if (parent == null || !farmId.equals(parent.getFarmId())) {
                throw new AccessDeniedException("access denied");
            }
        }
        if (req.linkedTable() != null) {
            verifyLinkedEntityInFarm(farmId, req.linkedTable(), req.linkedId());
        }
        SpatialHierarchyNode node = new SpatialHierarchyNode();
        node.setFarmId(farmId);
        node.setParentId(req.parentId());
        node.setNodeType(req.nodeType());
        node.setCode(req.code().trim());
        node.setName(req.name().trim());
        node.setLinkedTable(req.linkedTable());
        node.setLinkedId(req.linkedId());
        node.setMetadata(req.metadata() == null ? Map.of() : req.metadata());
        node.setIsActive(true);
        node.setCreatedBy(userId);
        hierarchyNodes.insert(node);
        return toDto(hierarchyNodes.selectById(node.getId()));
    }

    // ------------------------------------------------------------------ assets

    public List<SpatialAssetDto> listAssets(UUID farmId, String category, String status) {
        LambdaQueryWrapper<SpatialAsset> q = new LambdaQueryWrapper<SpatialAsset>()
                .eq(SpatialAsset::getFarmId, farmId);
        if (category != null && !category.isBlank()) q.eq(SpatialAsset::getAssetCategory, category);
        if (status != null && !status.isBlank()) q.eq(SpatialAsset::getStatus, status);
        q.orderByAsc(SpatialAsset::getAssetCategory, SpatialAsset::getCode);
        return assets.selectList(q).stream().map(GisService::toDto).toList();
    }

    @Transactional
    public SpatialAssetDto createAsset(UUID farmId, SpatialAssetCreateRequest req, UUID userId) {
        if ((req.linkedTable() == null) != (req.linkedId() == null)) {
            throw new IllegalArgumentException("linkedTable and linkedId must be provided together");
        }
        if (req.hierarchyNodeId() != null) {
            SpatialHierarchyNode node = hierarchyNodes.selectById(req.hierarchyNodeId());
            if (node == null || !farmId.equals(node.getFarmId())) {
                throw new AccessDeniedException("access denied");
            }
        }
        if (req.linkedTable() != null) {
            verifyLinkedEntityInFarm(farmId, req.linkedTable(), req.linkedId());
        }
        SpatialAsset asset = new SpatialAsset();
        asset.setFarmId(farmId);
        asset.setHierarchyNodeId(req.hierarchyNodeId());
        asset.setAssetCategory(req.assetCategory());
        asset.setCode(req.code().trim());
        asset.setName(req.name().trim());
        asset.setLinkedTable(req.linkedTable());
        asset.setLinkedId(req.linkedId());
        asset.setAttributes(req.attributes() == null ? Map.of() : req.attributes());
        asset.setStatus(req.status() == null ? "active" : req.status());
        asset.setCreatedBy(userId);
        assets.insert(asset);

        if (req.geometry() != null) {
            saveFeatureVersion(
                    farmId,
                    "spatial_asset",
                    asset.getId(),
                    new FeatureVersionCreateRequest(req.geometry(), req.sourceSrid(), req.sourceType(), "initial asset geometry"),
                    userId,
                    null
            );
        }
        return toDto(assets.selectById(asset.getId()));
    }

    // ------------------------------------------------------------------ versioned features

    public Map<String, Object> queryFeatures(UUID farmId, String subjectType, String bboxStr, OffsetDateTime asOf, Double simplifyTolerance) {
        if (subjectType != null && !subjectType.isBlank() && !VALID_SUBJECT_TYPES.contains(subjectType)) {
            throw new IllegalArgumentException("invalid subjectType: " + subjectType);
        }
        double[] bbox = parseBbox(bboxStr);
        if (simplifyTolerance != null && (simplifyTolerance < 0 || !Double.isFinite(simplifyTolerance))) {
            throw new IllegalArgumentException("simplifyTolerance must be a non-negative finite number");
        }
        return spatialDao.queryFeaturesGeoJson(farmId, subjectType, bbox, asOf, simplifyTolerance);
    }

    public List<FeatureVersionDto> featureHistory(UUID farmId, String subjectType, UUID subjectId) {
        validateSubjectType(subjectType);
        verifySubjectInFarm(farmId, subjectType, subjectId);
        return spatialDao.getFeatureHistory(farmId, subjectType, subjectId);
    }

    @Transactional
    public FeatureVersionDto saveFeatureVersion(
            UUID farmId,
            String subjectType,
            UUID subjectId,
            FeatureVersionCreateRequest req,
            UUID userId,
            UUID importId
    ) {
        validateSubjectType(subjectType);
        verifySubjectInFarm(farmId, subjectType, subjectId);
        Farm farm = requireFarm(farmId);

        int sourceSrid = req.sourceSrid() == null ? GeoMath.WGS84_SRID : req.sourceSrid();
        String sourceType = req.sourceType() == null ? "manual_draw" : req.sourceType();
        String geoJson = writeJson(req.geometry());

        GeoMath.ValidationResult vr = GeoMath.validateGeoJson(geoJson, sourceSrid, GeoMath.DEFAULT_MAX_VERTICES);
        if (!vr.valid()) {
            throw new IllegalArgumentException(vr.errorCode() + ": " + vr.errorMessage());
        }
        String pgReason = spatialDao.checkPostGisValidity(geoJson, sourceSrid);
        if (pgReason != null) {
            throw new IllegalArgumentException("INVALID_TOPOLOGY: " + pgReason);
        }

        // Enforce farm-level non-overlapping zone polygons when enabled (touching borders allowed).
        if ("zone".equals(subjectType) && !Boolean.FALSE.equals(farm.getEnforceNonOverlappingZones())
                && isPolygonal(vr.geomType())) {
            locks.lock("gis:zone-overlap:" + farmId);
            if (spatialDao.hasOverlappingZone(farmId, subjectId, geoJson, sourceSrid)) {
                throw new IllegalArgumentException("ZONE_OVERLAP: zone polygon overlaps an existing zone boundary in this farm");
            }
        }

        locks.lock("gis:" + subjectType + ":" + subjectId);
        int nextVer = spatialDao.nextVersion(farmId, subjectType, subjectId);
        OffsetDateTime validFrom = spatialDao.demoteCurrentVersion(farmId, subjectType, subjectId);
        FeatureVersionDto created = spatialDao.insertFeatureVersion(
                farmId, subjectType, subjectId, nextVer, validFrom,
                geoJson, sourceSrid, farm.getUtmSrid(), sourceType, importId, req.changeReason(), userId
        );

        // Auto-populate farm's UTM SRID once from its boundary centroid if not explicitly configured.
        if ("farm".equals(subjectType) && farm.getUtmSrid() == null && created.calcSrid() != null) {
            Farm patch = new Farm();
            patch.setId(farmId);
            patch.setUtmSrid(created.calcSrid());
            farms.updateById(patch);
        }

        // Never silently overwrite zones.area_m2; return discrepancy % so manager decides explicitly.
        BigDecimal discrepancyPct = null;
        if ("zone".equals(subjectType) && created.areaM2() != null) {
            Zone zone = zones.selectById(subjectId);
            if (zone != null && zone.getAreaM2() != null && zone.getAreaM2().compareTo(BigDecimal.ZERO) > 0) {
                discrepancyPct = created.areaM2()
                        .subtract(zone.getAreaM2())
                        .abs()
                        .multiply(new BigDecimal("100"))
                        .divide(zone.getAreaM2(), 2, RoundingMode.HALF_UP);
            }
        }
        return withDiscrepancy(created, discrepancyPct);
    }

    /** Explicit manager action to synchronize zones.area_m2 with the current polygon's metric UTM area. */
    @Transactional
    public ZoneAreaSyncResultDto syncZoneArea(UUID farmId, UUID zoneId) {
        Zone zone = zones.selectById(zoneId);
        if (zone == null || !farmId.equals(zone.getFarmId())) {
            throw new AccessDeniedException("access denied");
        }
        FeatureVersionDto current = spatialDao.findCurrentVersion(farmId, "zone", zoneId)
                .orElseThrow(() -> new IllegalArgumentException("zone has no spatial boundary yet"));
        if (current.areaM2() == null) {
            throw new IllegalArgumentException("current zone geometry is not polygonal and has no area");
        }
        BigDecimal previous = zone.getAreaM2();
        Zone patch = new Zone();
        patch.setId(zoneId);
        patch.setAreaM2(current.areaM2());
        zones.updateById(patch);
        return new ZoneAreaSyncResultDto(zoneId, previous, current.areaM2(), current.id());
    }

    // ------------------------------------------------------------------ layers

    public List<SpatialLayerDto> listLayers(UUID farmId) {
        return layers.selectList(new LambdaQueryWrapper<SpatialLayer>()
                        .eq(SpatialLayer::getFarmId, farmId)
                        .orderByAsc(SpatialLayer::getZOrder, SpatialLayer::getCode))
                .stream().map(GisService::toDto).toList();
    }

    @Transactional
    public SpatialLayerDto upsertLayer(UUID farmId, SpatialLayerUpsertRequest req) {
        int minZoom = req.minZoom() == null ? 0 : req.minZoom();
        int maxZoom = req.maxZoom() == null ? 22 : req.maxZoom();
        if (maxZoom < minZoom) {
            throw new IllegalArgumentException("maxZoom must be >= minZoom");
        }
        SpatialLayer existing = layers.selectOne(new LambdaQueryWrapper<SpatialLayer>()
                .eq(SpatialLayer::getFarmId, farmId)
                .eq(SpatialLayer::getCode, req.code()));
        if (existing == null) {
            SpatialLayer l = new SpatialLayer();
            l.setFarmId(farmId);
            l.setCode(req.code());
            l.setNameKey(req.nameKey());
            l.setLayerGroup(req.layerGroup());
            l.setSourceKind(req.sourceKind());
            l.setStyleJson(req.styleJson() == null ? Map.of() : req.styleJson());
            l.setZOrder(req.zOrder() == null ? 0 : req.zOrder());
            l.setDefaultVisible(req.defaultVisible() == null || req.defaultVisible());
            l.setMinZoom(minZoom);
            l.setMaxZoom(maxZoom);
            layers.insert(l);
            return toDto(layers.selectById(l.getId()));
        }
        existing.setNameKey(req.nameKey());
        existing.setLayerGroup(req.layerGroup());
        existing.setSourceKind(req.sourceKind());
        existing.setStyleJson(req.styleJson() == null ? Map.of() : req.styleJson());
        existing.setZOrder(req.zOrder() == null ? existing.getZOrder() : req.zOrder());
        existing.setDefaultVisible(req.defaultVisible() == null ? existing.getDefaultVisible() : req.defaultVisible());
        existing.setMinZoom(minZoom);
        existing.setMaxZoom(maxZoom);
        layers.updateById(existing);
        return toDto(layers.selectById(existing.getId()));
    }

    // ------------------------------------------------------------------ measure & search

    public MeasureResultDto measure(UUID farmId, MeasureRequest req) {
        Farm farm = requireFarm(farmId);
        int sourceSrid = req.sourceSrid() == null ? GeoMath.WGS84_SRID : req.sourceSrid();
        String geoJson = writeJson(req.geometry());
        GeoMath.ValidationResult vr = GeoMath.validateGeoJson(geoJson, sourceSrid, GeoMath.DEFAULT_MAX_VERTICES);
        if (!vr.valid()) {
            throw new IllegalArgumentException(vr.errorCode() + ": " + vr.errorMessage());
        }
        String pgReason = spatialDao.checkPostGisValidity(geoJson, sourceSrid);
        if (pgReason != null) {
            throw new IllegalArgumentException("INVALID_TOPOLOGY: " + pgReason);
        }
        return spatialDao.measureGeometry(farm.getUtmSrid(), geoJson, sourceSrid);
    }

    public List<SpatialSearchResultDto> search(UUID farmId, String q, Double lat, Double lon, int limit) {
        if ((lat == null) != (lon == null)) {
            throw new IllegalArgumentException("lat and lon must be provided together");
        }
        if (lat != null && (lat < -90 || lat > 90 || lon < -180 || lon > 180)) {
            throw new IllegalArgumentException("coordinates out of WGS84 bounds");
        }
        return spatialDao.searchFeatures(farmId, q, lat, lon, limit);
    }

    // ------------------------------------------------------------------ ownership & validation helpers

    void verifySubjectInFarm(UUID farmId, String subjectType, UUID subjectId) {
        boolean exists = switch (subjectType) {
            case "farm" -> farmId.equals(subjectId) && farms.selectById(farmId) != null;
            case "block" -> {
                Block b = blocks.selectById(subjectId);
                yield b != null && farmId.equals(b.getFarmId());
            }
            case "zone" -> {
                Zone z = zones.selectById(subjectId);
                yield z != null && farmId.equals(z.getFarmId());
            }
            case "hierarchy_node" -> {
                SpatialHierarchyNode n = hierarchyNodes.selectById(subjectId);
                yield n != null && farmId.equals(n.getFarmId());
            }
            case "spatial_asset" -> {
                SpatialAsset a = assets.selectById(subjectId);
                yield a != null && farmId.equals(a.getFarmId());
            }
            default -> false;
        };
        if (!exists) throw new AccessDeniedException("access denied");
    }

    private void verifyLinkedEntityInFarm(UUID farmId, String table, UUID id) {
        boolean ok = switch (table) {
            case "farms" -> farmId.equals(id);
            case "blocks" -> {
                Block b = blocks.selectById(id);
                yield b != null && farmId.equals(b.getFarmId());
            }
            case "zones" -> {
                Zone z = zones.selectById(id);
                yield z != null && farmId.equals(z.getFarmId());
            }
            default -> true; // pumps/manifolds/irrigation_lines/devices validated by farm ownership queries if needed
        };
        if (!ok) throw new AccessDeniedException("access denied");
    }

    private Farm requireFarm(UUID farmId) {
        Farm farm = farms.selectById(farmId);
        if (farm == null) throw new AccessDeniedException("access denied");
        return farm;
    }

    static void validateSubjectType(String subjectType) {
        if (!VALID_SUBJECT_TYPES.contains(subjectType)) {
            throw new IllegalArgumentException("invalid subjectType: " + subjectType);
        }
    }

    private static boolean isPolygonal(String geomType) {
        return "Polygon".equals(geomType) || "MultiPolygon".equals(geomType);
    }

    private static double[] parseBbox(String bboxStr) {
        if (bboxStr == null || bboxStr.isBlank()) return null;
        String[] parts = bboxStr.split(",");
        if (parts.length != 4) {
            throw new IllegalArgumentException("bbox must be 'minLon,minLat,maxLon,maxLat'");
        }
        try {
            double minX = Double.parseDouble(parts[0].trim());
            double minY = Double.parseDouble(parts[1].trim());
            double maxX = Double.parseDouble(parts[2].trim());
            double maxY = Double.parseDouble(parts[3].trim());
            if (minX < -180 || maxX > 180 || minY < -90 || maxY > 90 || minX >= maxX || minY >= maxY) {
                throw new IllegalArgumentException("bbox coordinates out of range or inverted");
            }
            return new double[]{minX, minY, maxX, maxY};
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("bbox values must be numeric");
        }
    }

    private String writeJson(Map<String, Object> map) {
        try {
            return json.writeValueAsString(map);
        } catch (Exception e) {
            throw new IllegalArgumentException("invalid geometry JSON");
        }
    }

    private static FeatureVersionDto withDiscrepancy(FeatureVersionDto d, BigDecimal discrepancyPct) {
        if (discrepancyPct == null) return d;
        return new FeatureVersionDto(
                d.id(), d.farmId(), d.subjectType(), d.subjectId(), d.version(), d.current(), d.validDuring(),
                d.geometry(), d.geomType(), d.sourceSrid(), d.calcSrid(), d.areaM2(), d.perimeterM(), d.lengthM(),
                d.centroidLon(), d.centroidLat(), d.sourceType(), d.importId(), d.changeReason(), d.createdBy(),
                d.createdAt(), discrepancyPct
        );
    }

    private static HierarchyNodeDto toDto(SpatialHierarchyNode n) {
        return new HierarchyNodeDto(
                n.getId(), n.getFarmId(), n.getParentId(), n.getNodeType(), n.getCode(), n.getName(),
                n.getLinkedTable(), n.getLinkedId(), n.getMetadata(), Boolean.TRUE.equals(n.getIsActive())
        );
    }

    private static SpatialAssetDto toDto(SpatialAsset a) {
        return new SpatialAssetDto(
                a.getId(), a.getFarmId(), a.getHierarchyNodeId(), a.getAssetCategory(), a.getCode(), a.getName(),
                a.getLinkedTable(), a.getLinkedId(), a.getAttributes(), a.getStatus(), a.getCreatedAt()
        );
    }

    private static SpatialLayerDto toDto(SpatialLayer l) {
        return new SpatialLayerDto(
                l.getId(), l.getFarmId(), l.getCode(), l.getNameKey(), l.getLayerGroup(), l.getSourceKind(),
                l.getStyleJson(), l.getZOrder() == null ? 0 : l.getZOrder(),
                Boolean.TRUE.equals(l.getDefaultVisible()),
                l.getMinZoom() == null ? 0 : l.getMinZoom(),
                l.getMaxZoom() == null ? 22 : l.getMaxZoom()
        );
    }
}
