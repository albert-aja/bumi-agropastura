package com.bumi.agropastura.gis.format;

import com.bumi.agropastura.gis.GeoMath;
import com.bumi.agropastura.gis.ImportFileParser;
import com.bumi.agropastura.gis.ImportFileParser.ParseResult;
import com.bumi.agropastura.gis.ImportFileParser.ParsedFeature;
import com.bumi.agropastura.gis.dto.GisDtos.ImportValidationIssueDto;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.locationtech.jts.algorithm.Orientation;
import org.locationtech.jts.geom.*;
import org.locationtech.jts.io.geojson.GeoJsonWriter;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Pure ESRI Shapefile (.zip) reader (JDK ZipInputStream + ByteBuffer + JTS).
 * Hardened against Zip-Slip path traversal and zip-bomb decompression attacks.
 * Always extracts in memory; never writes zip entries to disk.
 */
public final class ShapefileCodec {

    private static final int SHP_FILE_CODE = 9994;
    private static final int MAX_ZIP_ENTRIES = 100;
    private static final long MAX_UNCOMPRESSED_BYTES = 100L * 1024 * 1024; // 100 MiB
    private static final long MIN_RATIO_CHECK_BYTES = 1024 * 1024;         // 1 MiB
    private static final int MAX_COMPRESSION_RATIO = 50;

    private static final Pattern AUTHORITY_EPSG = Pattern.compile("AUTHORITY\\[\"EPSG\"\\s*,\\s*\"(\\d+)\"\\]", Pattern.CASE_INSENSITIVE);
    private static final Pattern UTM_ZONE = Pattern.compile("UTM[_\\s]Zone[_\\s](\\d{1,2})([NS])", Pattern.CASE_INSENSITIVE);

    private static final GeometryFactory GF = new GeometryFactory();
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private ShapefileCodec() {}

    public static ParseResult parse(byte[] zipBytes, Integer requestedSrid) {
        Map<String, byte[]> entries = extractZipSafely(zipBytes);
        List<String> shpNames = entries.keySet().stream()
                .filter(k -> k.toLowerCase(Locale.ROOT).endsWith(".shp"))
                .toList();
        if (shpNames.isEmpty()) {
            throw new IllegalArgumentException("Shapefile archive does not contain a .shp file");
        }
        if (shpNames.size() > 1) {
            throw new IllegalArgumentException("Shapefile archive must contain exactly one .shp file (found " + shpNames.size() + ")");
        }

        String shpKey = shpNames.get(0);
        String basePrefix = shpKey.substring(0, shpKey.length() - 4).toLowerCase(Locale.ROOT);
        byte[] shpBytes = entries.get(shpKey);
        byte[] dbfBytes = findCompanion(entries, basePrefix + ".dbf");
        byte[] prjBytes = findCompanion(entries, basePrefix + ".prj");
        byte[] cpgBytes = findCompanion(entries, basePrefix + ".cpg");

        int srid = requestedSrid != null ? requestedSrid
                : (prjBytes != null ? detectSridFromPrj(new String(prjBytes, StandardCharsets.UTF_8)) : GeoMath.WGS84_SRID);
        Charset dbfCharset = resolveCharset(cpgBytes);
        List<DbfRow> dbfRows = dbfBytes != null ? parseDbf(dbfBytes, dbfCharset) : List.of();

        return parseShp(shpBytes, dbfRows, srid);
    }

    public static int detectSridFromPrj(String wkt) {
        if (wkt == null || wkt.isBlank()) return GeoMath.WGS84_SRID;

        // Prefer the last AUTHORITY["EPSG","..."] which corresponds to the root CRS node.
        Matcher auth = AUTHORITY_EPSG.matcher(wkt);
        String lastEpsg = null;
        while (auth.find()) {
            lastEpsg = auth.group(1);
        }
        if (lastEpsg != null) {
            return Integer.parseInt(lastEpsg);
        }

        Matcher utm = UTM_ZONE.matcher(wkt);
        if (utm.find()) {
            int zone = Integer.parseInt(utm.group(1));
            boolean north = "N".equalsIgnoreCase(utm.group(2));
            if (zone >= 1 && zone <= 60) {
                return (north ? 32600 : 32700) + zone;
            }
        }

        String lower = wkt.toLowerCase(Locale.ROOT);
        if (lower.contains("web_mercator") || lower.contains("pseudo_mercator")) return 3857;
        return GeoMath.WGS84_SRID;
    }

    // ------------------------------------------------------------------ hardened ZIP extraction

    static Map<String, byte[]> extractZipSafely(byte[] zipBytes) {
        if (zipBytes == null || zipBytes.length == 0) {
            throw new IllegalArgumentException("uploaded ZIP archive is empty");
        }
        Map<String, byte[]> files = new LinkedHashMap<>();
        long totalBytes = 0;
        int entryCount = 0;
        byte[] buffer = new byte[8192];

        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName();
                validateZipEntryName(name);
                if (entry.isDirectory()) {
                    zis.closeEntry();
                    continue;
                }
                entryCount++;
                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw new IllegalArgumentException("ZIP archive contains too many entries (max " + MAX_ZIP_ENTRIES + ")");
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int read;
                while ((read = zis.read(buffer)) != -1) {
                    totalBytes += read;
                    if (totalBytes > MAX_UNCOMPRESSED_BYTES) {
                        throw new IllegalArgumentException("ZIP uncompressed size exceeds limit (100 MiB)");
                    }
                    if (totalBytes > MIN_RATIO_CHECK_BYTES && totalBytes > (long) zipBytes.length * MAX_COMPRESSION_RATIO) {
                        throw new IllegalArgumentException("ZIP compression ratio exceeds safety limit (possible zip bomb)");
                    }
                    out.write(buffer, 0, read);
                }
                files.put(name, out.toByteArray());
                zis.closeEntry();
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (IOException e) {
            throw new IllegalArgumentException("invalid ZIP archive: " + e.getMessage());
        }
        return files;
    }

    private static void validateZipEntryName(String name) {
        if (name == null || name.isBlank()
                || name.startsWith("/") || name.startsWith("\\")
                || name.contains("..") || name.contains(":")) {
            throw new IllegalArgumentException("unsafe zip entry path: " + name);
        }
    }

    private static byte[] findCompanion(Map<String, byte[]> entries, String lowerTarget) {
        for (Map.Entry<String, byte[]> e : entries.entrySet()) {
            if (e.getKey().toLowerCase(Locale.ROOT).equals(lowerTarget)) {
                return e.getValue();
            }
        }
        return null;
    }

    private static Charset resolveCharset(byte[] cpgBytes) {
        if (cpgBytes == null || cpgBytes.length == 0) return StandardCharsets.UTF_8;
        String name = new String(cpgBytes, StandardCharsets.US_ASCII).trim();
        try {
            return Charset.forName(name);
        } catch (Exception ignored) {
            return StandardCharsets.UTF_8;
        }
    }

    // ------------------------------------------------------------------ .shp parser

    private static ParseResult parseShp(byte[] shp, List<DbfRow> dbfRows, int srid) {
        if (shp.length < 100) {
            throw new IllegalArgumentException("invalid Shapefile: header shorter than 100 bytes");
        }
        ByteBuffer buf = ByteBuffer.wrap(shp);
        buf.order(ByteOrder.BIG_ENDIAN);
        int fileCode = buf.getInt(0);
        if (fileCode != SHP_FILE_CODE) {
            throw new IllegalArgumentException("invalid Shapefile header file code: " + fileCode);
        }

        GeoJsonWriter geoJsonWriter = new GeoJsonWriter();
        geoJsonWriter.setEncodeCRS(false);

        List<ParsedFeature> features = new ArrayList<>();
        List<ImportValidationIssueDto> issues = new ArrayList<>();
        int validCount = 0;
        int pos = 100;
        int idx = 0;

        while (pos + 8 <= shp.length) {
            if (idx >= ImportFileParser.MAX_FEATURES) {
                throw new IllegalArgumentException("Shapefile contains more than " + ImportFileParser.MAX_FEATURES + " features");
            }
            buf.order(ByteOrder.BIG_ENDIAN);
            buf.getInt(pos); // record number
            int contentLenWords = buf.getInt(pos + 4);
            int contentBytes = contentLenWords * 2;
            int recStart = pos + 8;
            int recEnd = recStart + contentBytes;
            if (contentBytes < 4 || recEnd > shp.length) {
                throw new IllegalArgumentException("truncated Shapefile record at index " + idx);
            }

            Map<String, Object> props = idx < dbfRows.size() && !dbfRows.get(idx).deleted
                    ? dbfRows.get(idx).properties : Map.of();

            // Skip DBF-deleted rows if both match
            if (idx < dbfRows.size() && dbfRows.get(idx).deleted) {
                pos = recEnd;
                idx++;
                continue;
            }

            buf.order(ByteOrder.LITTLE_ENDIAN);
            int shapeType = buf.getInt(recStart);
            try {
                Geometry geom = readShapeGeometry(buf, recStart + 4, contentBytes - 4, shapeType);
                if (geom == null) {
                    issues.add(new ImportValidationIssueDto(idx, "ERROR", "MISSING_GEOMETRY", "null shape geometry"));
                    features.add(new ParsedFeature(idx, props, null, null, false, "null shape geometry"));
                } else {
                    String geoJson = geoJsonWriter.write(geom);
                    GeoMath.ValidationResult vr = GeoMath.validateGeoJson(geoJson, srid, ImportFileParser.MAX_VERTICES_PER_FEATURE);
                    if (!vr.valid()) {
                        issues.add(new ImportValidationIssueDto(idx, "ERROR", vr.errorCode(), vr.errorMessage()));
                        features.add(new ParsedFeature(idx, props, null, null, false, vr.errorMessage()));
                    } else {
                        Map<String, Object> geomMap = MAPPER.readValue(geoJson, MAP_TYPE);
                        features.add(new ParsedFeature(idx, props, geomMap, vr.geomType(), true, null));
                        validCount++;
                    }
                }
            } catch (Exception e) {
                issues.add(new ImportValidationIssueDto(idx, "ERROR", "INVALID_SHAPE", e.getMessage()));
                features.add(new ParsedFeature(idx, props, null, null, false, e.getMessage()));
            }
            pos = recEnd;
            idx++;
        }
        return new ParseResult(srid, features, issues, features.size(), validCount, features.size() - validCount);
    }

    private static Geometry readShapeGeometry(ByteBuffer buf, int off, int len, int shapeType) {
        buf.order(ByteOrder.LITTLE_ENDIAN);
        return switch (shapeType) {
            case 0 -> null; // Null shape
            case 1, 11, 21 -> { // Point, PointZ, PointM -> 2D Point
                double x = buf.getDouble(off);
                double y = buf.getDouble(off + 8);
                yield GF.createPoint(new Coordinate(x, y));
            }
            case 8, 18, 28 -> { // MultiPoint, MultiPointZ, MultiPointM
                int numPoints = buf.getInt(off + 32);
                validateVertexCount(numPoints);
                Point[] pts = new Point[numPoints];
                int pOff = off + 36;
                for (int i = 0; i < numPoints; i++) {
                    pts[i] = GF.createPoint(new Coordinate(buf.getDouble(pOff + i * 16), buf.getDouble(pOff + i * 16 + 8)));
                }
                yield GF.createMultiPoint(pts);
            }
            case 3, 13, 23 -> { // PolyLine, PolyLineZ, PolyLineM
                List<Coordinate[]> parts = readPartCoordinates(buf, off);
                if (parts.size() == 1) yield GF.createLineString(parts.get(0));
                LineString[] lines = parts.stream().map(GF::createLineString).toArray(LineString[]::new);
                yield GF.createMultiLineString(lines);
            }
            case 5, 15, 25 -> buildPolygonGeometry(readPartCoordinates(buf, off));
            default -> throw new IllegalArgumentException("unsupported Shapefile geometry type: " + shapeType);
        };
    }

    private static List<Coordinate[]> readPartCoordinates(ByteBuffer buf, int off) {
        int numParts = buf.getInt(off + 32);
        int numPoints = buf.getInt(off + 36);
        validateVertexCount(numPoints);
        int[] partStarts = new int[numParts];
        int partsOff = off + 40;
        for (int p = 0; p < numParts; p++) {
            partStarts[p] = buf.getInt(partsOff + p * 4);
        }
        int ptsOff = partsOff + numParts * 4;
        Coordinate[] all = new Coordinate[numPoints];
        for (int i = 0; i < numPoints; i++) {
            all[i] = new Coordinate(buf.getDouble(ptsOff + i * 16), buf.getDouble(ptsOff + i * 16 + 8));
        }
        List<Coordinate[]> parts = new ArrayList<>(numParts);
        for (int p = 0; p < numParts; p++) {
            int start = partStarts[p];
            int end = (p + 1 < numParts) ? partStarts[p + 1] : numPoints;
            parts.add(Arrays.copyOfRange(all, start, end));
        }
        return parts;
    }

    private static Geometry buildPolygonGeometry(List<Coordinate[]> parts) {
        if (parts.isEmpty()) return GF.createPolygon();
        List<LinearRing> rings = new ArrayList<>(parts.size());
        for (Coordinate[] raw : parts) {
            Coordinate[] closed = (raw.length >= 3 && !raw[0].equals2D(raw[raw.length - 1]))
                    ? appendClosing(raw) : raw;
            rings.add(GF.createLinearRing(closed));
        }
        if (rings.size() == 1) {
            return GF.createPolygon(rings.get(0));
        }

        List<LinearRing> shells = new ArrayList<>();
        List<LinearRing> holes = new ArrayList<>();
        for (LinearRing r : rings) {
            // ESRI Shapefile spec: exterior rings are clockwise (!isCCW), holes are counter-clockwise (isCCW).
            if (Orientation.isCCW(r.getCoordinates())) {
                holes.add(r);
            } else {
                shells.add(r);
            }
        }
        if (shells.isEmpty()) {
            // Fallback when writers ignore ESRI winding order and emit all CCW rings
            shells.addAll(holes);
            holes.clear();
        }

        Map<Integer, List<LinearRing>> holeMap = new HashMap<>();
        List<Polygon> shellPolys = shells.stream().map(GF::createPolygon).toList();
        for (LinearRing hole : holes) {
            Point probe = GF.createPolygon(hole).getInteriorPoint();
            int owner = -1;
            double minArea = Double.MAX_VALUE;
            for (int s = 0; s < shellPolys.size(); s++) {
                Polygon sp = shellPolys.get(s);
                if (sp.contains(probe) && sp.getArea() < minArea) {
                    minArea = sp.getArea();
                    owner = s;
                }
            }
            if (owner >= 0) {
                holeMap.computeIfAbsent(owner, k -> new ArrayList<>()).add(hole);
            }
        }

        Polygon[] polygons = new Polygon[shells.size()];
        for (int s = 0; s < shells.size(); s++) {
            List<LinearRing> h = holeMap.getOrDefault(s, List.of());
            polygons[s] = GF.createPolygon(shells.get(s), h.toArray(new LinearRing[0]));
        }
        return polygons.length == 1 ? polygons[0] : GF.createMultiPolygon(polygons);
    }

    private static Coordinate[] appendClosing(Coordinate[] raw) {
        Coordinate[] out = Arrays.copyOf(raw, raw.length + 1);
        out[out.length - 1] = new Coordinate(raw[0].x, raw[0].y);
        return out;
    }

    private static void validateVertexCount(int count) {
        if (count < 0 || count > ImportFileParser.MAX_VERTICES_PER_FEATURE) {
            throw new IllegalArgumentException(
                    "feature has " + count + " vertices, max allowed is " + ImportFileParser.MAX_VERTICES_PER_FEATURE);
        }
    }

    // ------------------------------------------------------------------ .dbf parser

    private static List<DbfRow> parseDbf(byte[] dbf, Charset charset) {
        if (dbf.length < 32) return List.of();
        ByteBuffer buf = ByteBuffer.wrap(dbf).order(ByteOrder.LITTLE_ENDIAN);
        int recordCount = buf.getInt(4);
        int headerLength = Short.toUnsignedInt(buf.getShort(8));
        int recordLength = Short.toUnsignedInt(buf.getShort(10));
        if (recordCount < 0 || recordCount > ImportFileParser.MAX_FEATURES || recordLength <= 0) {
            return List.of();
        }

        List<DbfField> fields = new ArrayList<>();
        int off = 32;
        while (off + 32 <= dbf.length && off < headerLength && dbf[off] != 0x0D) {
            String rawName = new String(dbf, off, 11, charset);
            int nul = rawName.indexOf('\0');
            String name = (nul >= 0 ? rawName.substring(0, nul) : rawName).trim();
            char type = (char) dbf[off + 11];
            int length = Byte.toUnsignedInt(dbf[off + 16]);
            fields.add(new DbfField(name, type, length));
            off += 32;
        }

        List<DbfRow> rows = new ArrayList<>(recordCount);
        int pos = headerLength;
        for (int r = 0; r < recordCount && pos + recordLength <= dbf.length; r++) {
            boolean deleted = dbf[pos] == 0x2A;
            Map<String, Object> props = new LinkedHashMap<>();
            if (!deleted) {
                int fPos = pos + 1;
                for (DbfField f : fields) {
                    if (fPos + f.length > dbf.length) break;
                    String raw = new String(dbf, fPos, f.length, charset).trim();
                    if (!raw.isEmpty()) {
                        props.put(f.name, parseDbfValue(f.type, raw));
                    }
                    fPos += f.length;
                }
            }
            rows.add(new DbfRow(deleted, props));
            pos += recordLength;
        }
        return rows;
    }

    private static Object parseDbfValue(char type, String raw) {
        return switch (type) {
            case 'N', 'F' -> {
                try {
                    yield raw.contains(".") ? Double.parseDouble(raw) : Long.parseLong(raw);
                } catch (NumberFormatException e) {
                    yield raw;
                }
            }
            case 'L' -> switch (raw.toUpperCase(Locale.ROOT)) {
                case "T", "Y" -> Boolean.TRUE;
                case "F", "N" -> Boolean.FALSE;
                default -> raw;
            };
            default -> raw;
        };
    }

    private record DbfField(String name, char type, int length) {}
    private record DbfRow(boolean deleted, Map<String, Object> properties) {}
}
