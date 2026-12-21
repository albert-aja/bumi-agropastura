package com.bumi.agropastura.gis.format;

import com.bumi.agropastura.gis.ImportFileParser.ParseResult;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.io.ByteOrderValues;
import org.locationtech.jts.io.WKBWriter;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GeoPackageCodecTest {

    private static final int GPKG_APP_ID = 0x47504B47; // 'GPKG'

    @Test
    void writeAndParse_roundTripsPointLinePolygonAndGpkgHeader() {
        List<ExportFeatureRow> rows = List.of(
                new ExportFeatureRow("spatial_asset", "a1", "WH-G1", "Warehouse G1", 1, 4326, 32748,
                        null, null, null, BigDecimal.valueOf(107.606), BigDecimal.valueOf(-6.915),
                        "POINT (107.606 -6.915)"),
                new ExportFeatureRow("spatial_asset", "a2", "CAN-G1", "Canal G1", 1, 4326, 32748,
                        null, null, BigDecimal.valueOf(220.5), BigDecimal.valueOf(107.607), BigDecimal.valueOf(-6.915),
                        "LINESTRING (107.606 -6.915, 107.608 -6.915)"),
                new ExportFeatureRow("zone", "z1", "Z-G1", "Zone G1", 3, 4326, 32748,
                        BigDecimal.valueOf(1000), BigDecimal.valueOf(130), null,
                        BigDecimal.valueOf(107.605), BigDecimal.valueOf(-6.914),
                        "POLYGON ((107.60 -6.92, 107.61 -6.92, 107.61 -6.91, 107.60 -6.91, 107.60 -6.92))")
        );

        byte[] gpkg = GeoPackageCodec.writeGeoPackage("features", rows);
        assertTrue(gpkg.length > 100);
        int appId = ByteBuffer.wrap(gpkg).getInt(68);
        assertEquals(GPKG_APP_ID, appId, "SQLite application_id header at offset 68 must be 'GPKG'");

        ParseResult res = GeoPackageCodec.parse(gpkg, null);
        assertEquals(4326, res.detectedSrid());
        assertEquals(3, res.featureCount());
        assertEquals(3, res.validCount());
        assertEquals(0, res.errorCount());

        assertEquals("Point", res.features().get(0).geomType());
        assertEquals("WH-G1", res.features().get(0).properties().get("code"));
        assertEquals("LineString", res.features().get(1).geomType());
        assertEquals("CAN-G1", res.features().get(1).properties().get("code"));
        assertEquals("Polygon", res.features().get(2).geomType());
        assertEquals("Z-G1", res.features().get(2).properties().get("code"));
    }

    @Test
    void parse_rejectsNonSqliteBytes() {
        assertThrows(IllegalArgumentException.class,
                () -> GeoPackageCodec.parse("not a sqlite file".getBytes(StandardCharsets.UTF_8), null));
        assertThrows(IllegalArgumentException.class,
                () -> GeoPackageCodec.parse(new byte[4], null));
    }

    @Test
    void parse_detectsCustomUtmSrid32748() throws Exception {
        Path tmp = Files.createTempFile("bumi-utm-gpkg-", ".gpkg");
        Files.deleteIfExists(tmp);
        try {
            try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + tmp.toAbsolutePath());
                 Statement st = conn.createStatement()) {
                st.execute("PRAGMA application_id = " + GPKG_APP_ID);
                st.execute("PRAGMA user_version = 10300");
                st.execute("""
                        CREATE TABLE gpkg_spatial_ref_sys (
                            srs_name TEXT NOT NULL, srs_id INTEGER NOT NULL PRIMARY KEY,
                            organization TEXT NOT NULL, organization_coordsys_id INTEGER NOT NULL,
                            definition TEXT NOT NULL, description TEXT)""");
                st.execute("""
                        CREATE TABLE gpkg_contents (
                            table_name TEXT NOT NULL PRIMARY KEY, data_type TEXT NOT NULL,
                            identifier TEXT UNIQUE, description TEXT DEFAULT '',
                            last_change DATETIME NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
                            min_x DOUBLE, min_y DOUBLE, max_x DOUBLE, max_y DOUBLE, srs_id INTEGER)""");
                st.execute("""
                        CREATE TABLE gpkg_geometry_columns (
                            table_name TEXT NOT NULL, column_name TEXT NOT NULL,
                            geometry_type_name TEXT NOT NULL, srs_id INTEGER NOT NULL,
                            z TINYINT NOT NULL, m TINYINT NOT NULL)""");
                st.execute("INSERT INTO gpkg_spatial_ref_sys VALUES ('WGS 84 / UTM zone 48S', 32748, 'EPSG', 32748, 'PROJCS[\"WGS 84 / UTM zone 48S\"]', '')");
                st.execute("INSERT INTO gpkg_contents (table_name, data_type, identifier, srs_id) VALUES ('utm_pts', 'features', 'utm_pts', 32748)");
                st.execute("INSERT INTO gpkg_geometry_columns VALUES ('utm_pts', 'geom', 'POINT', 32748, 0, 0)");
                st.execute("CREATE TABLE utm_pts (fid INTEGER PRIMARY KEY, code TEXT, geom BLOB)");

                GeometryFactory gf = new GeometryFactory();
                WKBWriter wkbWriter = new WKBWriter(2, ByteOrderValues.LITTLE_ENDIAN);
                byte[] gpb = GeoPackageCodec.encodeGpb(gf.createPoint(new Coordinate(788000, 9235000)), 32748, wkbWriter);

                try (PreparedStatement ps = conn.prepareStatement("INSERT INTO utm_pts (fid, code, geom) VALUES (1, 'UTM-1', ?)")) {
                    ps.setBytes(1, gpb);
                    ps.executeUpdate();
                }
            }
            byte[] bytes = Files.readAllBytes(tmp);
            ParseResult res = GeoPackageCodec.parse(bytes, null);
            assertEquals(32748, res.detectedSrid());
            assertEquals(1, res.validCount());
            assertEquals("UTM-1", res.features().get(0).properties().get("code"));
            assertEquals("Point", res.features().get(0).geomType());
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
