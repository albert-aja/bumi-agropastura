package com.bumi.agropastura.gis.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.Block;
import com.bumi.agropastura.entity.Zone;
import com.bumi.agropastura.gis.ImportFileParser;
import com.bumi.agropastura.gis.dto.GisDtos.*;
import com.bumi.agropastura.gis.entity.SpatialAsset;
import com.bumi.agropastura.gis.entity.SpatialHierarchyNode;
import com.bumi.agropastura.gis.entity.SpatialImport;
import com.bumi.agropastura.gis.format.ExportFeatureRow;
import com.bumi.agropastura.gis.format.GeoPackageCodec;
import com.bumi.agropastura.gis.format.KmlCodec;
import com.bumi.agropastura.gis.mapper.SpatialAssetMapper;
import com.bumi.agropastura.gis.mapper.SpatialHierarchyNodeMapper;
import com.bumi.agropastura.gis.mapper.SpatialImportMapper;
import com.bumi.agropastura.gis.mapper.SpatialQueryDao;
import com.bumi.agropastura.mapper.BlockMapper;
import com.bumi.agropastura.mapper.ZoneMapper;
import com.bumi.agropastura.setup.FarmSetupService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Staged GIS import/export pipeline (GeoJSON, CSV, GeoPackage, KML, and Shapefile .zip import; GeoJSON, CSV, GeoPackage, KML export).
 * Workflow: upload & validate -> preview -> idempotent commit -> optional append-only revert.
 */
@Service
@RequiredArgsConstructor
public class GisImportExportService {

    private static final int PREVIEW_LIMIT = 20;
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final SpatialImportMapper imports;
    private final SpatialAssetMapper assets;
    private final SpatialHierarchyNodeMapper hierarchyNodes;
    private final BlockMapper blocks;
    private final ZoneMapper zones;
    private final SpatialQueryDao spatialDao;
    private final GisService gisService;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public List<ImportSummaryDto> listImports(UUID farmId) {
        return imports.selectList(new LambdaQueryWrapper<SpatialImport>()
                        .eq(SpatialImport::getFarmId, farmId)
                        .orderByDesc(SpatialImport::getCreatedAt))
                .stream().map(this::toSummaryDtoWithoutPreview).toList();
    }

    @Transactional
    public ImportSummaryDto uploadAndValidate(UUID farmId, MultipartFile file, String targetType, Integer sourceSrid, UUID userId) {
        GisService.validateSubjectType(targetType);
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("file is required");
        }
        String fileName = Objects.requireNonNullElse(file.getOriginalFilename(), "upload");
        String format = ImportFileParser.detectFormat(fileName);
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new IllegalArgumentException("failed to read uploaded file");
        }

        ImportFileParser.ParseResult parsed = ImportFileParser.parse(bytes, format, sourceSrid);
        List<ImportValidationIssueDto> issues = new ArrayList<>(parsed.issues());
        List<Map<String, Object>> staged = new ArrayList<>();
        int validCount = 0;

        for (ImportFileParser.ParsedFeature f : parsed.features()) {
            if (!f.valid()) continue;
            String geomJson = writeJson(f.geometry());
            String pgErr = spatialDao.checkPostGisValidity(geomJson, parsed.detectedSrid());
            if (pgErr != null) {
                issues.add(new ImportValidationIssueDto(f.index(), "ERROR", "INVALID_TOPOLOGY", pgErr));
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("index", f.index());
            item.put("properties", f.properties());
            item.put("geometry", f.geometry());
            item.put("geomType", f.geomType());
            staged.add(item);
            validCount++;
        }

        SpatialImport imp = new SpatialImport();
        imp.setFarmId(farmId);
        imp.setFileName(fileName);
        imp.setFormat(format);
        imp.setDetectedSrid(parsed.detectedSrid());
        imp.setTargetType(targetType);
        imp.setFieldMapping(Map.of());
        imp.setStagedFeatures(staged);
        imp.setStatus("validated");
        imp.setFeatureCount(parsed.featureCount());
        imp.setValidCount(validCount);
        imp.setErrorCount(parsed.featureCount() - validCount);
        imp.setValidationReport(issues.stream().map(i -> json.convertValue(i, MAP_TYPE)).toList());
        imp.setUploadedBy(userId);
        imports.insert(imp);

        return toSummaryDto(imports.selectById(imp.getId()), staged.stream().limit(PREVIEW_LIMIT).toList());
    }

    @Transactional
    public ImportSummaryDto commitImport(UUID farmId, UUID importId, String idempotencyKey, ImportCommitRequest req, UUID userId) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 128) {
            throw new IllegalArgumentException("Idempotency-Key must be 1..128 chars");
        }
        SpatialImport imp = imports.selectById(importId);
        if (imp == null || !farmId.equals(imp.getFarmId())) {
            throw new AccessDeniedException("access denied");
        }
        // Idempotent replay check
        if ("committed".equals(imp.getStatus()) && idempotencyKey.equals(imp.getIdempotencyKey())) {
            return toSummaryDtoWithoutPreview(imp);
        }
        SpatialImport dup = imports.selectOne(new LambdaQueryWrapper<SpatialImport>()
                .eq(SpatialImport::getFarmId, farmId)
                .eq(SpatialImport::getIdempotencyKey, idempotencyKey));
        if (dup != null && !dup.getId().equals(importId)) {
            throw new IllegalArgumentException("Idempotency-Key already used by another import");
        }
        if (!"validated".equals(imp.getStatus())) {
            throw new IllegalArgumentException("import is in status '" + imp.getStatus() + "' and cannot be committed");
        }

        String codeField = blankToNull(req.codeField()) == null ? "code" : req.codeField().trim();
        String nameField = blankToNull(req.nameField()) == null ? "name" : req.nameField().trim();
        String categoryField = blankToNull(req.categoryField()) == null ? "category" : req.categoryField().trim();
        String sourceType = switch (imp.getFormat()) {
            case "geojson" -> "import_geojson";
            case "csv" -> "import_csv";
            case "geopackage" -> "import_gpkg";
            case "shapefile" -> "import_shp";
            case "kml" -> "import_kml";
            default -> "import_geojson";
        };
        String reason = blankToNull(req.changeReason()) == null ? "import " + imp.getFileName() : req.changeReason().trim();
        UUID newZoneSoilId = "zone".equals(imp.getTargetType()) ? req.newZoneSoilProfileVersionId() : null;
        if (newZoneSoilId != null) {
            UUID orgId = jdbc.queryForObject("select organization_id from farms where id = ?", UUID.class, farmId);
            FarmSetupService.requireSoilInOrg(jdbc, orgId, newZoneSoilId);
        }

        for (Map<String, Object> staged : imp.getStagedFeatures()) {
            @SuppressWarnings("unchecked")
            Map<String, Object> props = (Map<String, Object>) staged.getOrDefault("properties", Map.of());
            @SuppressWarnings("unchecked")
            Map<String, Object> geom = (Map<String, Object>) staged.get("geometry");

            String code = stringVal(props.get(codeField));
            String name = stringVal(props.get(nameField));
            String cat = stringVal(props.get(categoryField));
            if (cat == null) cat = blankToNull(req.defaultCategory());

            boolean[] createdNewZone = {false};
            UUID subjectId = resolveOrCreateSubject(farmId, imp.getTargetType(), code, name, cat,
                    req.linkExistingByCode(), req.updateExistingGeometry(), newZoneSoilId, createdNewZone, userId);
            if (subjectId == null) continue;

            gisService.saveFeatureVersion(
                    farmId,
                    imp.getTargetType(),
                    subjectId,
                    new FeatureVersionCreateRequest(geom, imp.getDetectedSrid(), sourceType, reason),
                    userId,
                    imp.getId()
            );
            if (createdNewZone[0]) {
                gisService.syncZoneArea(farmId, subjectId);
            }
        }

        Map<String, Object> mapping = new LinkedHashMap<>();
        mapping.put("codeField", codeField);
        mapping.put("nameField", nameField);
        mapping.put("categoryField", categoryField);
        mapping.put("linkExistingByCode", req.linkExistingByCode());

        imp.setFieldMapping(mapping);
        imp.setIdempotencyKey(idempotencyKey);
        imp.setStatus("committed");
        imp.setCommittedBy(userId);
        imp.setCommittedAt(OffsetDateTime.now(ZoneOffset.UTC));
        imports.updateById(imp);

        return toSummaryDtoWithoutPreview(imports.selectById(importId));
    }

    /** Append-only revert: demotes versions created by this import and re-appends prior version geometry (never DELETE). */
    @Transactional
    public ImportSummaryDto revertImport(UUID farmId, UUID importId, UUID userId) {
        SpatialImport imp = imports.selectById(importId);
        if (imp == null || !farmId.equals(imp.getFarmId())) {
            throw new AccessDeniedException("access denied");
        }
        if (!"committed".equals(imp.getStatus())) {
            throw new IllegalArgumentException("only committed imports can be reverted (status: " + imp.getStatus() + ")");
        }
        List<FeatureVersionDto> created = spatialDao.findCurrentVersionsByImport(farmId, importId);
        for (FeatureVersionDto fv : created) {
            if (fv.version() > 1) {
                Optional<FeatureVersionDto> prev = spatialDao.findVersionByNumber(
                        farmId, fv.subjectType(), fv.subjectId(), fv.version() - 1);
                if (prev.isPresent()) {
                    gisService.saveFeatureVersion(
                            farmId,
                            fv.subjectType(),
                            fv.subjectId(),
                            new FeatureVersionCreateRequest(
                                    prev.get().geometry(),
                                    4326,
                                    "revert",
                                    "revert import " + imp.getFileName()
                            ),
                            userId,
                            null
                    );
                    continue;
                }
            }
            // No prior version exists: demote the imported version so it is no longer current (row retained for audit).
            spatialDao.demoteCurrentVersion(farmId, fv.subjectType(), fv.subjectId());
        }

        imp.setStatus("rolled_back");
        imp.setRevertedBy(userId);
        imp.setRevertedAt(OffsetDateTime.now(ZoneOffset.UTC));
        imports.updateById(imp);
        return toSummaryDtoWithoutPreview(imports.selectById(importId));
    }

    public ExportPayload exportFeatures(UUID farmId, String format, String subjectType, OffsetDateTime asOf) {
        if (subjectType != null && !subjectType.isBlank()) {
            GisService.validateSubjectType(subjectType);
        }
        String fmt = format == null || format.isBlank() ? "geojson" : format.toLowerCase(Locale.ROOT);
        if ("geojson".equals(fmt)) {
            Map<String, Object> fc = spatialDao.queryFeaturesGeoJson(farmId, subjectType, null, asOf, null);
            fc.put("crs", "EPSG:4326");
            fc.put("exportedAt", OffsetDateTime.now(ZoneOffset.UTC).toString());
            try {
                return new ExportPayload("application/geo+json", "farm-" + farmId + ".geojson",
                        json.writeValueAsBytes(fc));
            } catch (Exception e) {
                throw new IllegalStateException("failed to serialize GeoJSON export", e);
            }
        }
        if ("csv".equals(fmt)) {
            List<Map<String, Object>> rows = spatialDao.queryFeaturesForCsvExport(farmId, subjectType, asOf);
            String[] cols = {"subject_type", "subject_id", "code", "name", "version", "source_srid",
                    "calc_srid", "area_m2", "perimeter_m", "length_m", "centroid_lon", "centroid_lat", "wkt"};
            StringBuilder sb = new StringBuilder();
            sb.append(String.join(",", cols)).append('\n');
            for (Map<String, Object> row : rows) {
                for (int i = 0; i < cols.length; i++) {
                    if (i > 0) sb.append(',');
                    sb.append(csvEscape(row.get(cols[i])));
                }
                sb.append('\n');
            }
            return new ExportPayload("text/csv; charset=utf-8", "farm-" + farmId + ".csv",
                    sb.toString().getBytes(StandardCharsets.UTF_8));
        }
        if ("gpkg".equals(fmt) || "geopackage".equals(fmt)) {
            List<ExportFeatureRow> exportRows = toExportRows(spatialDao.queryFeaturesForCsvExport(farmId, subjectType, asOf));
            return new ExportPayload(
                    "application/geopackage+sqlite3",
                    "farm-" + farmId + ".gpkg",
                    GeoPackageCodec.writeGeoPackage("features", exportRows)
            );
        }
        if ("kml".equals(fmt)) {
            List<ExportFeatureRow> exportRows = toExportRows(spatialDao.queryFeaturesForCsvExport(farmId, subjectType, asOf));
            return new ExportPayload(
                    "application/vnd.google-earth.kml+xml",
                    "farm-" + farmId + ".kml",
                    KmlCodec.writeKml("farm-" + farmId, exportRows)
            );
        }
        throw new IllegalArgumentException("unsupported export format (supported: geojson, csv, gpkg, kml): " + format);
    }

    // ------------------------------------------------------------------ helpers

    private static List<ExportFeatureRow> toExportRows(List<Map<String, Object>> rows) {
        List<ExportFeatureRow> out = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            out.add(new ExportFeatureRow(
                    stringVal(row.get("subject_type")),
                    row.get("subject_id") == null ? null : String.valueOf(row.get("subject_id")),
                    stringVal(row.get("code")),
                    stringVal(row.get("name")),
                    intVal(row.get("version"), 0),
                    intVal(row.get("source_srid"), 4326),
                    nullableIntVal(row.get("calc_srid")),
                    bigDecimalVal(row.get("area_m2")),
                    bigDecimalVal(row.get("perimeter_m")),
                    bigDecimalVal(row.get("length_m")),
                    bigDecimalVal(row.get("centroid_lon")),
                    bigDecimalVal(row.get("centroid_lat")),
                    stringVal(row.get("wkt"))
            ));
        }
        return out;
    }

    private static int intVal(Object o, int defaultValue) {
        return o instanceof Number n ? n.intValue() : defaultValue;
    }

    private static Integer nullableIntVal(Object o) {
        return o instanceof Number n ? n.intValue() : null;
    }

    private static BigDecimal bigDecimalVal(Object o) {
        if (o instanceof BigDecimal bd) return bd;
        if (o instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        return null;
    }

    private UUID resolveOrCreateSubject(
            UUID farmId, String targetType, String code, String name, String category,
            boolean linkExistingByCode, boolean updateExistingGeometry, UUID newZoneSoilProfileVersionId,
            boolean[] createdNewZone, UUID userId
    ) {
        if ("farm".equals(targetType)) {
            return farmId;
        }
        if ("zone".equals(targetType)) {
            if (!linkExistingByCode || code == null) {
                throw new IllegalArgumentException("zone import requires linkExistingByCode=true and a matching zone code");
            }
            Zone z = zones.selectOne(new LambdaQueryWrapper<Zone>()
                    .eq(Zone::getFarmId, farmId).eq(Zone::getCode, code));
            if (z == null) {
                if (newZoneSoilProfileVersionId == null) {
                    throw new IllegalArgumentException("zone code not found in farm: " + code);
                }
                createdNewZone[0] = true;
                return jdbc.queryForObject(
                        "insert into zones (farm_id, code, name, area_m2, soil_profile_version_id)"
                                + " values (?, ?, ?, 1, ?) returning id",
                        UUID.class, farmId, code, name == null ? code : name, newZoneSoilProfileVersionId);
            }
            if (!updateExistingGeometry && spatialDao.findCurrentVersion(farmId, "zone", z.getId()).isPresent()) {
                return null;
            }
            return z.getId();
        }
        if ("block".equals(targetType)) {
            if (!linkExistingByCode || code == null) {
                throw new IllegalArgumentException("block import requires linkExistingByCode=true and a matching block code");
            }
            Block b = blocks.selectOne(new LambdaQueryWrapper<Block>()
                    .eq(Block::getFarmId, farmId).eq(Block::getCode, code));
            if (b == null) {
                throw new IllegalArgumentException("block code not found in farm: " + code);
            }
            if (!updateExistingGeometry && spatialDao.findCurrentVersion(farmId, "block", b.getId()).isPresent()) {
                return null;
            }
            return b.getId();
        }
        if ("spatial_asset".equals(targetType)) {
            if (code == null) throw new IllegalArgumentException("spatial_asset import requires a code field value");
            SpatialAsset existing = assets.selectOne(new LambdaQueryWrapper<SpatialAsset>()
                    .eq(SpatialAsset::getFarmId, farmId).eq(SpatialAsset::getCode, code));
            if (existing != null) {
                if (!linkExistingByCode) throw new IllegalArgumentException("duplicate asset code: " + code);
                if (!updateExistingGeometry && spatialDao.findCurrentVersion(farmId, "spatial_asset", existing.getId()).isPresent()) {
                    return null;
                }
                return existing.getId();
            }
            SpatialAsset created = new SpatialAsset();
            created.setFarmId(farmId);
            created.setAssetCategory(category == null ? "custom" : category);
            created.setCode(code);
            created.setName(name == null ? code : name);
            created.setAttributes(Map.of());
            created.setStatus("active");
            created.setCreatedBy(userId);
            assets.insert(created);
            return created.getId();
        }
        if ("hierarchy_node".equals(targetType)) {
            if (code == null) throw new IllegalArgumentException("hierarchy_node import requires a code field value");
            String nodeType = category == null ? "agricultural_zone" : category;
            SpatialHierarchyNode existing = hierarchyNodes.selectOne(new LambdaQueryWrapper<SpatialHierarchyNode>()
                    .eq(SpatialHierarchyNode::getFarmId, farmId)
                    .eq(SpatialHierarchyNode::getNodeType, nodeType)
                    .eq(SpatialHierarchyNode::getCode, code));
            if (existing != null) {
                if (!linkExistingByCode) throw new IllegalArgumentException("duplicate hierarchy node code: " + code);
                if (!updateExistingGeometry && spatialDao.findCurrentVersion(farmId, "hierarchy_node", existing.getId()).isPresent()) {
                    return null;
                }
                return existing.getId();
            }
            SpatialHierarchyNode node = new SpatialHierarchyNode();
            node.setFarmId(farmId);
            node.setNodeType(nodeType);
            node.setCode(code);
            node.setName(name == null ? code : name);
            node.setMetadata(Map.of());
            node.setIsActive(true);
            node.setCreatedBy(userId);
            hierarchyNodes.insert(node);
            return node.getId();
        }
        throw new IllegalArgumentException("unsupported targetType: " + targetType);
    }

    private ImportSummaryDto toSummaryDtoWithoutPreview(SpatialImport imp) {
        return toSummaryDto(imp, List.of());
    }

    private ImportSummaryDto toSummaryDto(SpatialImport imp, List<Map<String, Object>> preview) {
        List<ImportValidationIssueDto> issues = imp.getValidationReport() == null ? List.of() :
                imp.getValidationReport().stream()
                        .map(m -> json.convertValue(m, ImportValidationIssueDto.class))
                        .toList();
        return new ImportSummaryDto(
                imp.getId(),
                imp.getFarmId(),
                imp.getFileName(),
                imp.getFormat(),
                imp.getDetectedSrid(),
                imp.getTargetType(),
                imp.getStatus(),
                imp.getFeatureCount() == null ? 0 : imp.getFeatureCount(),
                imp.getValidCount() == null ? 0 : imp.getValidCount(),
                imp.getErrorCount() == null ? 0 : imp.getErrorCount(),
                issues,
                imp.getUploadedBy(),
                imp.getCommittedAt(),
                imp.getRevertedAt(),
                imp.getCreatedAt(),
                preview
        );
    }

    private String writeJson(Map<String, Object> map) {
        try {
            return json.writeValueAsString(map);
        } catch (Exception e) {
            throw new IllegalArgumentException("invalid geometry JSON");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static String stringVal(Object o) {
        if (o == null) return null;
        String s = String.valueOf(o).trim();
        return s.isEmpty() ? null : s;
    }

    private static String csvEscape(Object o) {
        if (o == null) return "";
        String s = String.valueOf(o);
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    public record ExportPayload(String contentType, String fileName, byte[] content) {}
}
