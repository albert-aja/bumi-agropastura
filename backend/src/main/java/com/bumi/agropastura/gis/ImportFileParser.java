package com.bumi.agropastura.gis;

import com.bumi.agropastura.gis.dto.GisDtos.ImportValidationIssueDto;
import com.bumi.agropastura.gis.format.GeoPackageCodec;
import com.bumi.agropastura.gis.format.KmlCodec;
import com.bumi.agropastura.gis.format.ShapefileCodec;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.io.WKTReader;
import org.locationtech.jts.io.geojson.GeoJsonWriter;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure parser for GIS import formats (GeoJSON, CSV with lat/lon or WKT, GeoPackage, KML, and Shapefile .zip).
 * Enforces strict feature and vertex caps to prevent memory/PostGIS DoS.
 */
public final class ImportFileParser {

    public static final int MAX_FILE_BYTES = 25 * 1024 * 1024; // 25 MiB
    public static final int MAX_FEATURES = 10_000;
    public static final int MAX_VERTICES_PER_FEATURE = GeoMath.DEFAULT_MAX_VERTICES;

    private static final Pattern EPSG_PATTERN = Pattern.compile("EPSG[:/]+(\\d{4,6})", Pattern.CASE_INSENSITIVE);
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ImportFileParser() {}

    public static String detectFormat(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            throw new IllegalArgumentException("file name is required");
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".geojson") || lower.endsWith(".json")) return "geojson";
        if (lower.endsWith(".csv")) return "csv";
        if (lower.endsWith(".gpkg")) return "geopackage";
        if (lower.endsWith(".kml")) return "kml";
        if (lower.endsWith(".zip")) return "shapefile";
        if (lower.endsWith(".shp")) {
            throw new IllegalArgumentException("upload Shapefile as a .zip archive containing .shp, .dbf, and .prj files");
        }
        throw new IllegalArgumentException("unsupported import format (supported: .geojson, .json, .csv, .gpkg, .kml, .zip): " + fileName);
    }

    public static ParseResult parse(byte[] content, String format, Integer requestedSrid) {
        if (content == null || content.length == 0) {
            throw new IllegalArgumentException("uploaded file is empty");
        }
        if (content.length > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("uploaded file exceeds maximum size of 25 MiB");
        }
        return switch (format) {
            case "geojson" -> parseGeoJson(toUtf8NoBom(content), requestedSrid);
            case "csv" -> parseCsv(toUtf8NoBom(content), requestedSrid);
            case "geopackage" -> GeoPackageCodec.parse(content, requestedSrid);
            case "kml" -> KmlCodec.parse(content, requestedSrid);
            case "shapefile" -> ShapefileCodec.parse(content, requestedSrid);
            default -> throw new IllegalArgumentException("unsupported format: " + format);
        };
    }

    private static String toUtf8NoBom(byte[] content) {
        String text = new String(content, StandardCharsets.UTF_8);
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    private static ParseResult parseGeoJson(String text, Integer requestedSrid) {
        JsonNode root;
        try {
            root = MAPPER.readTree(text);
        } catch (Exception e) {
            throw new IllegalArgumentException("invalid GeoJSON syntax: " + e.getMessage());
        }
        if (root == null || !root.isObject() || !root.hasNonNull("type")) {
            throw new IllegalArgumentException("GeoJSON root must be an object with a 'type' field");
        }
        int srid = requestedSrid != null ? requestedSrid : detectCrsFromGeoJson(root);
        String type = root.get("type").asText();

        List<JsonNode> rawFeatures = new ArrayList<>();
        if ("FeatureCollection".equals(type)) {
            JsonNode arr = root.get("features");
            if (arr == null || !arr.isArray()) {
                throw new IllegalArgumentException("GeoJSON FeatureCollection requires a 'features' array");
            }
            if (arr.size() > MAX_FEATURES) {
                throw new IllegalArgumentException("file contains " + arr.size() + " features; maximum is " + MAX_FEATURES);
            }
            arr.forEach(rawFeatures::add);
        } else if ("Feature".equals(type)) {
            rawFeatures.add(root);
        } else {
            // Bare geometry object
            rawFeatures.add(MAPPER.createObjectNode().put("type", "Feature").set("geometry", root));
        }

        List<ParsedFeature> parsed = new ArrayList<>();
        List<ImportValidationIssueDto> issues = new ArrayList<>();
        int validCount = 0;

        for (int i = 0; i < rawFeatures.size(); i++) {
            JsonNode f = rawFeatures.get(i);
            Map<String, Object> props = extractProperties(f.get("properties"));
            JsonNode geomNode = f.get("geometry");
            if (geomNode == null || geomNode.isNull()) {
                issues.add(new ImportValidationIssueDto(i, "ERROR", "MISSING_GEOMETRY", "feature has null geometry"));
                parsed.add(new ParsedFeature(i, props, null, null, false, "feature has null geometry"));
                continue;
            }
            String geomJson = geomNode.toString();
            GeoMath.ValidationResult vr = GeoMath.validateGeoJson(geomJson, srid, MAX_VERTICES_PER_FEATURE);
            if (!vr.valid()) {
                issues.add(new ImportValidationIssueDto(i, "ERROR", vr.errorCode(), vr.errorMessage()));
                parsed.add(new ParsedFeature(i, props, null, null, false, vr.errorMessage()));
                continue;
            }
            Map<String, Object> geomMap = MAPPER.convertValue(geomNode, MAP_TYPE);
            parsed.add(new ParsedFeature(i, props, geomMap, vr.geomType(), true, null));
            validCount++;
        }
        return new ParseResult(srid, parsed, issues, parsed.size(), validCount, parsed.size() - validCount);
    }

    private static int detectCrsFromGeoJson(JsonNode root) {
        JsonNode crsName = root.path("crs").path("properties").path("name");
        if (crsName.isTextual()) {
            Matcher m = EPSG_PATTERN.matcher(crsName.asText());
            if (m.find()) {
                return Integer.parseInt(m.group(1));
            }
        }
        return GeoMath.WGS84_SRID;
    }

    private static Map<String, Object> extractProperties(JsonNode propsNode) {
        if (propsNode == null || !propsNode.isObject()) return Map.of();
        return MAPPER.convertValue(propsNode, MAP_TYPE);
    }

    private static ParseResult parseCsv(String text, Integer requestedSrid) {
        int srid = requestedSrid != null ? requestedSrid : GeoMath.WGS84_SRID;
        List<List<String>> rows = splitCsvRows(text);
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("CSV file is empty");
        }
        List<String> headers = rows.get(0).stream().map(h -> h.trim()).toList();
        int dataRows = rows.size() - 1;
        if (dataRows > MAX_FEATURES) {
            throw new IllegalArgumentException("CSV contains " + dataRows + " rows; maximum is " + MAX_FEATURES);
        }

        int wktIdx = findHeader(headers, "wkt", "geometry", "geom");
        int latIdx = findHeader(headers, "lat", "latitude", "y");
        int lonIdx = findHeader(headers, "lon", "lng", "longitude", "x");
        if (wktIdx < 0 && (latIdx < 0 || lonIdx < 0)) {
            throw new IllegalArgumentException("CSV must contain either a WKT/geometry column or lat/lon columns");
        }

        WKTReader wktReader = new WKTReader();
        GeoJsonWriter geoJsonWriter = new GeoJsonWriter();
        geoJsonWriter.setEncodeCRS(false);

        List<ParsedFeature> parsed = new ArrayList<>();
        List<ImportValidationIssueDto> issues = new ArrayList<>();
        int validCount = 0;

        for (int r = 1; r < rows.size(); r++) {
            int idx = r - 1;
            List<String> cols = rows.get(r);
            if (cols.stream().allMatch(String::isBlank)) continue;

            Map<String, Object> props = new LinkedHashMap<>();
            for (int c = 0; c < headers.size(); c++) {
                String val = c < cols.size() ? cols.get(c).trim() : "";
                if (c != wktIdx) {
                    props.put(headers.get(c), val);
                }
            }

            try {
                String geomJson;
                if (wktIdx >= 0) {
                    String wkt = wktIdx < cols.size() ? cols.get(wktIdx).trim() : "";
                    if (wkt.isEmpty()) {
                        throw new IllegalArgumentException("empty WKT geometry");
                    }
                    Geometry g = wktReader.read(wkt);
                    geomJson = geoJsonWriter.write(g);
                } else {
                    String latStr = latIdx < cols.size() ? cols.get(latIdx).trim() : "";
                    String lonStr = lonIdx < cols.size() ? cols.get(lonIdx).trim() : "";
                    if (latStr.isEmpty() || lonStr.isEmpty()) {
                        throw new IllegalArgumentException("missing lat/lon value");
                    }
                    double lat = Double.parseDouble(latStr);
                    double lon = Double.parseDouble(lonStr);
                    geomJson = String.format(Locale.ROOT, "{\"type\":\"Point\",\"coordinates\":[%s,%s]}", lon, lat);
                }

                GeoMath.ValidationResult vr = GeoMath.validateGeoJson(geomJson, srid, MAX_VERTICES_PER_FEATURE);
                if (!vr.valid()) {
                    issues.add(new ImportValidationIssueDto(idx, "ERROR", vr.errorCode(), vr.errorMessage()));
                    parsed.add(new ParsedFeature(idx, props, null, null, false, vr.errorMessage()));
                    continue;
                }
                Map<String, Object> geomMap = MAPPER.readValue(geomJson, MAP_TYPE);
                parsed.add(new ParsedFeature(idx, props, geomMap, vr.geomType(), true, null));
                validCount++;
            } catch (Exception e) {
                String msg = "row " + (r + 1) + ": " + e.getMessage();
                issues.add(new ImportValidationIssueDto(idx, "ERROR", "INVALID_ROW_GEOMETRY", msg));
                parsed.add(new ParsedFeature(idx, props, null, null, false, msg));
            }
        }
        return new ParseResult(srid, parsed, issues, parsed.size(), validCount, parsed.size() - validCount);
    }

    private static int findHeader(List<String> headers, String... candidates) {
        for (int i = 0; i < headers.size(); i++) {
            String h = headers.get(i).toLowerCase(Locale.ROOT);
            for (String cand : candidates) {
                if (h.equals(cand)) return i;
            }
        }
        return -1;
    }

    /** RFC-4180-compatible CSV splitter handling quoted fields, escaped quotes, and embedded commas/newlines. */
    static List<List<String>> splitCsvRows(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> currentRow = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(ch);
                }
            } else {
                if (ch == '"') {
                    inQuotes = true;
                } else if (ch == ',') {
                    currentRow.add(field.toString());
                    field.setLength(0);
                } else if (ch == '\r') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                    currentRow.add(field.toString());
                    field.setLength(0);
                    if (!currentRow.isEmpty() && !(currentRow.size() == 1 && currentRow.get(0).isEmpty())) {
                        rows.add(currentRow);
                    }
                    currentRow = new ArrayList<>();
                } else if (ch == '\n') {
                    currentRow.add(field.toString());
                    field.setLength(0);
                    if (!currentRow.isEmpty() && !(currentRow.size() == 1 && currentRow.get(0).isEmpty())) {
                        rows.add(currentRow);
                    }
                    currentRow = new ArrayList<>();
                } else {
                    field.append(ch);
                }
            }
        }
        if (field.length() > 0 || !currentRow.isEmpty()) {
            currentRow.add(field.toString());
            rows.add(currentRow);
        }
        return rows;
    }

    public record ParsedFeature(
            int index,
            Map<String, Object> properties,
            Map<String, Object> geometry,
            String geomType,
            boolean valid,
            String error
    ) {}

    public record ParseResult(
            int detectedSrid,
            List<ParsedFeature> features,
            List<ImportValidationIssueDto> issues,
            int featureCount,
            int validCount,
            int errorCount
    ) {}
}
