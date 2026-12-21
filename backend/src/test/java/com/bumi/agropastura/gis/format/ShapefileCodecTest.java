package com.bumi.agropastura.gis.format;

import com.bumi.agropastura.gis.ImportFileParser.ParseResult;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ShapefileCodecTest {

    @Test
    void parse_readsPointLinePolygonWithHoleDbfAndUtm48SPrj() throws IOException {
        byte[] shp = buildMixedShp(
                new double[]{788000, 9235000},
                new double[][]{{788000, 9235000}, {788100, 9235000}},
                // ESRI Polygon winding: CW outer shell, CCW inner hole
                new double[][]{{788000, 9235000}, {788000, 9235100}, {788100, 9235100}, {788100, 9235000}, {788000, 9235000}},
                new double[][]{{788020, 9235020}, {788080, 9235020}, {788080, 9235080}, {788020, 9235080}, {788020, 9235020}}
        );
        byte[] dbf = buildSimpleDbf(
                new String[]{"CODE", "NAME"},
                new int[]{10, 20},
                new String[][]{
                        {"PT-SHP-1", "Well 1"},
                        {"LN-SHP-1", "Canal 1"},
                        {"PG-SHP-1", "Plot Hole"}
                }
        );
        String prj = "PROJCS[\"WGS_1984_UTM_Zone_48S\",GEOGCS[\"GCS_WGS_1984\"],PROJECTION[\"Transverse_Mercator\"]]";

        byte[] zip = zipEntries(
                new ZipItem("estate.shp", shp),
                new ZipItem("estate.dbf", dbf),
                new ZipItem("estate.prj", prj.getBytes(StandardCharsets.UTF_8))
        );

        ParseResult res = ShapefileCodec.parse(zip, null);
        assertEquals(32748, res.detectedSrid());
        assertEquals(3, res.featureCount());
        assertEquals(3, res.validCount());
        assertEquals(0, res.errorCount());

        assertEquals("Point", res.features().get(0).geomType());
        assertEquals("PT-SHP-1", res.features().get(0).properties().get("CODE"));
        assertEquals("Well 1", res.features().get(0).properties().get("NAME"));

        assertEquals("LineString", res.features().get(1).geomType());
        assertEquals("LN-SHP-1", res.features().get(1).properties().get("CODE"));

        assertEquals("Polygon", res.features().get(2).geomType());
        assertEquals("PG-SHP-1", res.features().get(2).properties().get("CODE"));
        @SuppressWarnings("unchecked")
        List<List<?>> rings = (List<List<?>>) res.features().get(2).geometry().get("coordinates");
        assertEquals(2, rings.size(), "polygon must keep outer shell + 1 CCW hole");
    }

    @Test
    void detectSridFromPrj_handlesAuthorityAndUtmPatterns() {
        assertEquals(4326, ShapefileCodec.detectSridFromPrj(
                "GEOGCS[\"GCS_WGS_1984\",DATUM[\"D_WGS_1984\"],AUTHORITY[\"EPSG\",\"4326\"]]"));
        assertEquals(32749, ShapefileCodec.detectSridFromPrj(
                "PROJCS[\"WGS 84 / UTM zone 49S\",GEOGCS[\"WGS 84\",AUTHORITY[\"EPSG\",\"4326\"]],AUTHORITY[\"EPSG\",\"32749\"]]"));
        assertEquals(32647, ShapefileCodec.detectSridFromPrj("PROJCS[\"WGS_1984_UTM_Zone_47N\"]"));
        assertEquals(32748, ShapefileCodec.detectSridFromPrj("PROJCS[\"WGS_1984_UTM_Zone_48S\"]"));
    }

    @Test
    void parse_rejectsZipSlipZipBombAndMissingShp() throws IOException {
        byte[] zipSlip = zipEntries(new ZipItem("../../evil.shp", new byte[]{1, 2, 3}));
        assertThrows(IllegalArgumentException.class, () -> ShapefileCodec.parse(zipSlip, null));

        // 2 MiB of zeros compresses > 50x and exceeds MIN_RATIO_CHECK_BYTES (1 MiB)
        byte[] zipBomb = zipEntries(new ZipItem("huge.dbf", new byte[2 * 1024 * 1024]));
        assertThrows(IllegalArgumentException.class, () -> ShapefileCodec.parse(zipBomb, null));

        byte[] noShp = zipEntries(new ZipItem("only.prj", "GEOGCS[\"WGS_84\"]".getBytes(StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class, () -> ShapefileCodec.parse(noShp, null));
    }

    // ------------------------------------------------------------------ binary fixture builders

    private record ZipItem(String name, byte[] data) {}

    private static byte[] zipEntries(ZipItem... items) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            for (ZipItem item : items) {
                zos.putNextEntry(new ZipEntry(item.name()));
                zos.write(item.data());
                zos.closeEntry();
            }
        }
        return baos.toByteArray();
    }

    private static byte[] buildMixedShp(double[] pt, double[][] line, double[][] outerCw, double[][] holeCcw) {
        ByteArrayOutputStream records = new ByteArrayOutputStream();
        writePointRecord(records, 1, pt[0], pt[1]);
        writePolyLineRecord(records, 2, line);
        writePolygonRecord(records, 3, new double[][][]{outerCw, holeCcw});
        byte[] body = records.toByteArray();
        int totalLen = 100 + body.length;

        ByteBuffer header = ByteBuffer.allocate(100);
        header.order(ByteOrder.BIG_ENDIAN);
        header.putInt(0, 9994);
        header.putInt(24, totalLen / 2);
        header.order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(28, 1000);
        header.putInt(32, 0);

        ByteArrayOutputStream out = new ByteArrayOutputStream(totalLen);
        out.writeBytes(header.array());
        out.writeBytes(body);
        return out.toByteArray();
    }

    private static void writePointRecord(ByteArrayOutputStream out, int recNum, double x, double y) {
        ByteBuffer content = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN);
        content.putInt(1); // Point
        content.putDouble(x);
        content.putDouble(y);
        writeRecord(out, recNum, content.array());
    }

    private static void writePolyLineRecord(ByteArrayOutputStream out, int recNum, double[][] pts) {
        int size = 4 + 32 + 4 + 4 + 4 + pts.length * 16;
        ByteBuffer content = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        content.putInt(3); // PolyLine
        content.position(4 + 32); // skip bbox
        content.putInt(1); // numParts
        content.putInt(pts.length); // numPoints
        content.putInt(0); // part 0 start
        for (double[] p : pts) {
            content.putDouble(p[0]);
            content.putDouble(p[1]);
        }
        writeRecord(out, recNum, content.array());
    }

    private static void writePolygonRecord(ByteArrayOutputStream out, int recNum, double[][][] rings) {
        int numPoints = 0;
        for (double[][] r : rings) numPoints += r.length;
        int size = 4 + 32 + 4 + 4 + rings.length * 4 + numPoints * 16;
        ByteBuffer content = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        content.putInt(5); // Polygon
        content.position(4 + 32); // skip bbox
        content.putInt(rings.length);
        content.putInt(numPoints);
        int offset = 0;
        for (double[][] r : rings) {
            content.putInt(offset);
            offset += r.length;
        }
        for (double[][] r : rings) {
            for (double[] p : r) {
                content.putDouble(p[0]);
                content.putDouble(p[1]);
            }
        }
        writeRecord(out, recNum, content.array());
    }

    private static void writeRecord(ByteArrayOutputStream out, int recNum, byte[] content) {
        ByteBuffer rh = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN);
        rh.putInt(recNum);
        rh.putInt(content.length / 2);
        out.writeBytes(rh.array());
        out.writeBytes(content);
    }

    private static byte[] buildSimpleDbf(String[] names, int[] lengths, String[][] rows) {
        int headerLen = 32 + names.length * 32 + 1;
        int recLen = 1;
        for (int l : lengths) recLen += l;
        ByteBuffer buf = ByteBuffer.allocate(headerLen + rows.length * recLen + 1).order(ByteOrder.LITTLE_ENDIAN);
        buf.put(0, (byte) 0x03);
        buf.putInt(4, rows.length);
        buf.putShort(8, (short) headerLen);
        buf.putShort(10, (short) recLen);

        int off = 32;
        for (int i = 0; i < names.length; i++) {
            byte[] nb = names[i].getBytes(StandardCharsets.US_ASCII);
            for (int j = 0; j < Math.min(11, nb.length); j++) buf.put(off + j, nb[j]);
            buf.put(off + 11, (byte) 'C');
            buf.put(off + 16, (byte) lengths[i]);
            off += 32;
        }
        buf.put(off, (byte) 0x0D);

        int pos = headerLen;
        for (String[] row : rows) {
            buf.put(pos, (byte) ' '); // not deleted
            int fPos = pos + 1;
            for (int c = 0; c < names.length; c++) {
                byte[] vb = row[c].getBytes(StandardCharsets.UTF_8);
                for (int j = 0; j < lengths[c]; j++) {
                    buf.put(fPos + j, j < vb.length ? vb[j] : (byte) ' ');
                }
                fPos += lengths[c];
            }
            pos += recLen;
        }
        buf.put(pos, (byte) 0x1A);
        return buf.array();
    }
}
