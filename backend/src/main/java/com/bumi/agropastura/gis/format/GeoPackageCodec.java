package com.bumi.agropastura.gis.format;

import com.bumi.agropastura.gis.GeoMath;
import com.bumi.agropastura.gis.ImportFileParser;
import com.bumi.agropastura.gis.ImportFileParser.ParseResult;
import com.bumi.agropastura.gis.ImportFileParser.ParsedFeature;
import com.bumi.agropastura.gis.dto.GisDtos.ImportValidationIssueDto;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.io.ByteOrderValues;
import org.locationtech.jts.io.WKBReader;
import org.locationtech.jts.io.WKBWriter;
import org.locationtech.jts.io.WKTReader;
import org.locationtech.jts.io.geojson.GeoJsonWriter;
import org.sqlite.SQLiteConfig;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.*;

/**
 * Pure OGC GeoPackage 1.3 vector codec (sqlite-jdbc + JTS WKB).
 * Opens uploaded files strictly read-only on a temp file deleted immediately in finally.
 */
public final class GeoPackageCodec {

    private static final byte[] SQLITE_MAGIC = "SQLite format 3\0".getBytes(StandardCharsets.US_ASCII);
    private static final int GPKG_APPLICATION_ID = 1196444487; // 0x47504B47 ('GPKG')
    private static final int GPKG_USER_VERSION = 10300;        // GeoPackage 1.3.0
    private static final String WGS84_WKT =
            "GEOGCS[\"WGS 84\",DATUM[\"WGS_1984\",SPHEROID[\"WGS 84\",6378137,298.257223563," +
            "AUTHORITY[\"EPSG\",\"7030\"]],AUTHORITY[\"EPSG\",\"6326\"]]," +
            "PRIMEM[\"Greenwich\",0,AUTHORITY[\"EPSG\",\"8901\"]]," +
            "UNIT[\"degree\",0.0174532925199433,AUTHORITY[\"EPSG\",\"9122\"]]," +
            "AUTHORITY[\"EPSG\",\"4326\"]]";

    private static final GeometryFactory GF = new GeometryFactory();
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private GeoPackageCodec() {}

    public static ParseResult parse(byte[] content, Integer requestedSrid) {
        validateSqliteHeader(content);
        Path tmp = null;
        try {
            tmp = Files.createTempFile("bumi-gpkg-in-", ".gpkg");
            Files.write(tmp, content);

            SQLiteConfig config = new SQLiteConfig();
            config.setReadOnly(true);
            String url = "jdbc:sqlite:" + tmp.toAbsolutePath();

            try (Connection conn = DriverManager.getConnection(url, config.toProperties())) {
                LayerMeta layer = discoverFirstFeatureLayer(conn);
                int layerSrid = requestedSrid != null ? requestedSrid : (layer.srsId > 0 ? layer.srsId : GeoMath.WGS84_SRID);
                return readLayer(conn, layer, layerSrid, requestedSrid);
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("failed to parse GeoPackage: " + e.getMessage(), e);
        } finally {
            deleteQuietly(tmp);
        }
    }

    public static byte[] writeGeoPackage(String layerName, List<ExportFeatureRow> rows) {
        String safeLayer = (layerName == null || layerName.isBlank()) ? "features" : layerName;
        Path tmp = null;
        try {
            tmp = Files.createTempFile("bumi-gpkg-out-", ".gpkg");
            // Remove empty temp file so sqlite-jdbc creates a clean database header
            Files.deleteIfExists(tmp);

            String url = "jdbc:sqlite:" + tmp.toAbsolutePath();
            WKTReader wktReader = new WKTReader(GF);
            WKBWriter wkbWriter = new WKBWriter(2, ByteOrderValues.LITTLE_ENDIAN);

            try (Connection conn = DriverManager.getConnection(url)) {
                conn.setAutoCommit(false);
                try (Statement st = conn.createStatement()) {
                    st.execute("PRAGMA application_id = " + GPKG_APPLICATION_ID);
                    st.execute("PRAGMA user_version = " + GPKG_USER_VERSION);
                    st.execute("""
                            CREATE TABLE gpkg_spatial_ref_sys (
                                srs_name TEXT NOT NULL,
                                srs_id INTEGER NOT NULL PRIMARY KEY,
                                organization TEXT NOT NULL,
                                organization_coordsys_id INTEGER NOT NULL,
                                definition TEXT NOT NULL,
                                description TEXT
                            )""");
                    st.execute("""
                            CREATE TABLE gpkg_contents (
                                table_name TEXT NOT NULL PRIMARY KEY,
                                data_type TEXT NOT NULL,
                                identifier TEXT UNIQUE,
                                description TEXT DEFAULT '',
                                last_change DATETIME NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
                                min_x DOUBLE, min_y DOUBLE, max_x DOUBLE, max_y DOUBLE,
                                srs_id INTEGER,
                                CONSTRAINT fk_gc_r_srs_id FOREIGN KEY (srs_id) REFERENCES gpkg_spatial_ref_sys(srs_id)
                            )""");
                    st.execute("""
                            CREATE TABLE gpkg_geometry_columns (
                                table_name TEXT NOT NULL,
                                column_name TEXT NOT NULL,
                                geometry_type_name TEXT NOT NULL,
                                srs_id INTEGER NOT NULL,
                                z TINYINT NOT NULL,
                                m TINYINT NOT NULL,
                                CONSTRAINT pk_geom_cols PRIMARY KEY (table_name, column_name),
                                CONSTRAINT fk_gc_tn FOREIGN KEY (table_name) REFERENCES gpkg_contents(table_name),
                                CONSTRAINT fk_gc_srs FOREIGN KEY (srs_id) REFERENCES gpkg_spatial_ref_sys(srs_id)
                            )""");
                    st.execute("""
                            CREATE TABLE features (
                                fid INTEGER PRIMARY KEY AUTOINCREMENT,
                                geom BLOB,
                                subject_type TEXT,
                                subject_id TEXT,
                                code TEXT,
                                name TEXT,
                                version INTEGER,
                                source_srid INTEGER,
                                calc_srid INTEGER,
                                area_m2 REAL,
                                perimeter_m REAL,
                                length_m REAL,
                                centroid_lon REAL,
                                centroid_lat REAL
                            )""");
                }

                try (PreparedStatement psSrs = conn.prepareStatement(
                        "INSERT INTO gpkg_spatial_ref_sys(srs_name, srs_id, organization, organization_coordsys_id, definition, description) VALUES (?,?,?,?,?,?)")) {
                    insertSrs(psSrs, "Undefined Cartesian SRS", -1, "NONE", -1, "undefined", "undefined Cartesian");
                    insertSrs(psSrs, "Undefined Geographic SRS", 0, "NONE", 0, "undefined", "undefined geographic");
                    insertSrs(psSrs, "WGS 84 geodetic", 4326, "EPSG", 4326, WGS84_WKT, "WGS 84");
                }

                Envelope bbox = new Envelope();
                List<byte[]> encodedGeoms = new ArrayList<>(rows.size());
                for (ExportFeatureRow r : rows) {
                    if (r.wkt() == null || r.wkt().isBlank()) {
                        encodedGeoms.add(null);
                        continue;
                    }
                    Geometry g = wktReader.read(r.wkt());
                    if (!g.isEmpty()) bbox.expandToInclude(g.getEnvelopeInternal());
                    encodedGeoms.add(encodeGpb(g, 4326, wkbWriter));
                }

                try (PreparedStatement psContent = conn.prepareStatement(
                        "INSERT INTO gpkg_contents(table_name, data_type, identifier, description, min_x, min_y, max_x, max_y, srs_id) VALUES (?,?,?,?,?,?,?,?,?)")) {
                    psContent.setString(1, "features");
                    psContent.setString(2, "features");
                    psContent.setString(3, safeLayer);
                    psContent.setString(4, "Bumi Agropastura spatial export");
                    if (bbox.isNull()) {
                        psContent.setNull(5, Types.DOUBLE);
                        psContent.setNull(6, Types.DOUBLE);
                        psContent.setNull(7, Types.DOUBLE);
                        psContent.setNull(8, Types.DOUBLE);
                    } else {
                        psContent.setDouble(5, bbox.getMinX());
                        psContent.setDouble(6, bbox.getMinY());
                        psContent.setDouble(7, bbox.getMaxX());
                        psContent.setDouble(8, bbox.getMaxY());
                    }
                    psContent.setInt(9, 4326);
                    psContent.executeUpdate();
                }

                try (PreparedStatement psGc = conn.prepareStatement(
                        "INSERT INTO gpkg_geometry_columns(table_name, column_name, geometry_type_name, srs_id, z, m) VALUES ('features','geom','GEOMETRY',4326,0,0)")) {
                    psGc.executeUpdate();
                }

                try (PreparedStatement psIns = conn.prepareStatement("""
                        INSERT INTO features(
                            geom, subject_type, subject_id, code, name, version,
                            source_srid, calc_srid, area_m2, perimeter_m, length_m, centroid_lon, centroid_lat
                        ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)""")) {
                    for (int i = 0; i < rows.size(); i++) {
                        ExportFeatureRow r = rows.get(i);
                        byte[] gpb = encodedGeoms.get(i);
                        if (gpb == null) psIns.setNull(1, Types.BLOB); else psIns.setBytes(1, gpb);
                        psIns.setString(2, r.subjectType());
                        psIns.setString(3, r.subjectId());
                        psIns.setString(4, r.code());
                        psIns.setString(5, r.name());
                        psIns.setInt(6, r.version());
                        psIns.setInt(7, r.sourceSrid());
                        if (r.calcSrid() == null) psIns.setNull(8, Types.INTEGER); else psIns.setInt(8, r.calcSrid());
                        setReal(psIns, 9, r.areaM2());
                        setReal(psIns, 10, r.perimeterM());
                        setReal(psIns, 11, r.lengthM());
                        setReal(psIns, 12, r.centroidLon());
                        setReal(psIns, 13, r.centroidLat());
                        psIns.executeUpdate();
                    }
                }
                conn.commit();
            }
            return Files.readAllBytes(tmp);
        } catch (Exception e) {
            throw new IllegalStateException("failed to write GeoPackage: " + e.getMessage(), e);
        } finally {
            deleteQuietly(tmp);
        }
    }

    // ------------------------------------------------------------------ internals

    private static void validateSqliteHeader(byte[] content) {
        if (content == null || content.length < SQLITE_MAGIC.length) {
            throw new IllegalArgumentException("file is not a valid SQLite/GeoPackage database");
        }
        for (int i = 0; i < SQLITE_MAGIC.length; i++) {
            if (content[i] != SQLITE_MAGIC[i]) {
                throw new IllegalArgumentException("file is not a valid SQLite/GeoPackage database");
            }
        }
    }

    private static LayerMeta discoverFirstFeatureLayer(Connection conn) throws SQLException {
        String sql = """
                SELECT c.table_name, gc.column_name, gc.srs_id
                  FROM gpkg_contents c
                  JOIN gpkg_geometry_columns gc ON c.table_name = gc.table_name
                 WHERE c.data_type = 'features'
                 ORDER BY c.table_name
                 LIMIT 1
                """;
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            if (!rs.next()) {
                throw new IllegalArgumentException("GeoPackage contains no vector feature layers");
            }
            String tableName = rs.getString(1);
            String geomColumn = rs.getString(2);
            int srsId = rs.getInt(3);

            try (PreparedStatement check = conn.prepareStatement(
                    "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?")) {
                check.setString(1, tableName);
                try (ResultSet exists = check.executeQuery()) {
                    if (!exists.next()) {
                        throw new IllegalArgumentException("GeoPackage feature table not found: " + tableName);
                    }
                }
            }
            return new LayerMeta(tableName, geomColumn, srsId);
        }
    }

    private static ParseResult readLayer(Connection conn, LayerMeta layer, int defaultSrid, Integer requestedSrid) throws Exception {
        String sql = "SELECT * FROM " + quoteIdent(layer.tableName) + " LIMIT " + (ImportFileParser.MAX_FEATURES + 1);
        WKBReader wkbReader = new WKBReader(GF);
        GeoJsonWriter geoJsonWriter = new GeoJsonWriter();
        geoJsonWriter.setEncodeCRS(false);

        List<ParsedFeature> features = new ArrayList<>();
        List<ImportValidationIssueDto> issues = new ArrayList<>();
        int detectedSrid = defaultSrid;
        int validCount = 0;

        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            ResultSetMetaData md = rs.getMetaData();
            int colCount = md.getColumnCount();
            int geomColIdx = -1;
            for (int c = 1; c <= colCount; c++) {
                if (md.getColumnName(c).equalsIgnoreCase(layer.geomColumn)) {
                    geomColIdx = c;
                    break;
                }
            }
            if (geomColIdx < 0) {
                throw new IllegalArgumentException("geometry column not found in GeoPackage table: " + layer.geomColumn);
            }

            int idx = 0;
            while (rs.next()) {
                if (idx >= ImportFileParser.MAX_FEATURES) {
                    throw new IllegalArgumentException("GeoPackage contains more than " + ImportFileParser.MAX_FEATURES + " features");
                }
                Map<String, Object> props = new LinkedHashMap<>();
                for (int c = 1; c <= colCount; c++) {
                    if (c == geomColIdx) continue;
                    Object val = rs.getObject(c);
                    if (val != null && !(val instanceof byte[])) {
                        props.put(md.getColumnName(c), val);
                    }
                }

                byte[] gpb = rs.getBytes(geomColIdx);
                if (gpb == null || gpb.length == 0) {
                    issues.add(new ImportValidationIssueDto(idx, "ERROR", "MISSING_GEOMETRY", "feature has null geometry"));
                    features.add(new ParsedFeature(idx, props, null, null, false, "feature has null geometry"));
                    idx++;
                    continue;
                }

                try {
                    DecodedGpb decoded = decodeGpb(gpb, wkbReader);
                    if (decoded.empty) {
                        issues.add(new ImportValidationIssueDto(idx, "ERROR", "EMPTY_GEOMETRY", "geometry is empty"));
                        features.add(new ParsedFeature(idx, props, null, null, false, "geometry is empty"));
                        idx++;
                        continue;
                    }
                    int featureSrid = requestedSrid != null ? requestedSrid : (layer.srsId > 0 ? layer.srsId : (decoded.srsId > 0 ? decoded.srsId : GeoMath.WGS84_SRID));
                    if (idx == 0) detectedSrid = featureSrid;

                    String geoJson = geoJsonWriter.write(decoded.geometry);
                    GeoMath.ValidationResult vr = GeoMath.validateGeoJson(geoJson, featureSrid, ImportFileParser.MAX_VERTICES_PER_FEATURE);
                    if (!vr.valid()) {
                        issues.add(new ImportValidationIssueDto(idx, "ERROR", vr.errorCode(), vr.errorMessage()));
                        features.add(new ParsedFeature(idx, props, null, null, false, vr.errorMessage()));
                    } else {
                        Map<String, Object> geomMap = MAPPER.readValue(geoJson, MAP_TYPE);
                        features.add(new ParsedFeature(idx, props, geomMap, vr.geomType(), true, null));
                        validCount++;
                    }
                } catch (Exception e) {
                    issues.add(new ImportValidationIssueDto(idx, "ERROR", "INVALID_GPB_GEOMETRY", e.getMessage()));
                    features.add(new ParsedFeature(idx, props, null, null, false, e.getMessage()));
                }
                idx++;
            }
        }
        return new ParseResult(detectedSrid, features, issues, features.size(), validCount, features.size() - validCount);
    }

    static byte[] encodeGpb(Geometry geom, int srsId, WKBWriter wkbWriter) {
        byte[] wkb = wkbWriter.write(geom);
        ByteBuffer buf = ByteBuffer.allocate(8 + wkb.length).order(ByteOrder.LITTLE_ENDIAN);
        buf.put((byte) 'G');
        buf.put((byte) 'P');
        buf.put((byte) 0);    // version
        buf.put((byte) 0x01); // flags: little endian, no envelope, standard, non-empty
        buf.putInt(srsId);
        buf.put(wkb);
        return buf.array();
    }

    static DecodedGpb decodeGpb(byte[] gpb, WKBReader wkbReader) throws Exception {
        if (gpb.length < 8 || gpb[0] != 'G' || gpb[1] != 'P') {
            throw new IllegalArgumentException("invalid GeoPackage binary geometry header");
        }
        int flags = gpb[3] & 0xFF;
        boolean littleEndian = (flags & 0x01) == 1;
        int envCode = (flags >> 1) & 0x07;
        int envBytes = switch (envCode) {
            case 0 -> 0;
            case 1 -> 32;
            case 2, 3 -> 48;
            case 4 -> 64;
            default -> throw new IllegalArgumentException("invalid GeoPackage envelope indicator: " + envCode);
        };
        boolean isEmpty = ((flags >> 4) & 0x01) == 1;
        ByteBuffer buf = ByteBuffer.wrap(gpb).order(littleEndian ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        int srsId = buf.getInt(4);
        if (isEmpty) {
            return new DecodedGpb(srsId, null, true);
        }
        int wkbOffset = 8 + envBytes;
        if (wkbOffset >= gpb.length) {
            throw new IllegalArgumentException("truncated GeoPackage binary geometry");
        }
        byte[] wkb = Arrays.copyOfRange(gpb, wkbOffset, gpb.length);
        return new DecodedGpb(srsId, wkbReader.read(wkb), false);
    }

    private static void insertSrs(PreparedStatement ps, String name, int srsId, String org, int orgId, String def, String desc) throws SQLException {
        ps.setString(1, name);
        ps.setInt(2, srsId);
        ps.setString(3, org);
        ps.setInt(4, orgId);
        ps.setString(5, def);
        ps.setString(6, desc);
        ps.executeUpdate();
    }

    private static void setReal(PreparedStatement ps, int idx, java.math.BigDecimal v) throws SQLException {
        if (v == null) ps.setNull(idx, Types.DOUBLE); else ps.setDouble(idx, v.doubleValue());
    }

    private static String quoteIdent(String ident) {
        return "\"" + ident.replace("\"", "\"\"") + "\"";
    }

    private static void deleteQuietly(Path p) {
        if (p != null) {
            try { Files.deleteIfExists(p); } catch (IOException ignored) {}
        }
    }

    private record LayerMeta(String tableName, String geomColumn, int srsId) {}
    record DecodedGpb(int srsId, Geometry geometry, boolean empty) {}
}
