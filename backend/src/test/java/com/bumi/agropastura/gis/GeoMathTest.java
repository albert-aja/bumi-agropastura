package com.bumi.agropastura.gis;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GeoMathTest {

    @Test
    void utmSridForPoint_coversIndonesianZonesAndHemispheres() {
        // North Sumatra (Medan: ~98.67E, 3.59N -> Zone 47N = 32647)
        assertEquals(32647, GeoMath.utmSridForPoint(98.67, 3.59));
        // Riau / Aceh south of equator (Padang: ~100.35E, -0.95S -> Zone 47S = 32747)
        assertEquals(32747, GeoMath.utmSridForPoint(100.35, -0.95));
        // West Java (Bandung: ~107.61E, -6.91S -> Zone 48S = 32748)
        assertEquals(32748, GeoMath.utmSridForPoint(107.61, -6.91));
        // Central Kalimantan (Palangka Raya: ~113.92E, -2.21S -> Zone 49S = 32749)
        assertEquals(32749, GeoMath.utmSridForPoint(113.92, -2.21));
        // South Sulawesi (Makassar: ~119.43E, -5.14S -> Zone 50S = 32750)
        assertEquals(32750, GeoMath.utmSridForPoint(119.43, -5.14));
        // Papua (Jayapura: ~140.71E, -2.53S -> Zone 54S = 32754)
        assertEquals(32754, GeoMath.utmSridForPoint(140.71, -2.53));
        // Equator edge (lat = 0 -> Northern hemisphere)
        assertEquals(32649, GeoMath.utmSridForPoint(110.0, 0.0));
        // Exact zone boundary (108E -> zone 49)
        assertEquals(32749, GeoMath.utmSridForPoint(108.0, -6.0));
    }

    @Test
    void utmSridForPoint_rejectsOutOfRangeOrNonFinite() {
        assertThrows(IllegalArgumentException.class, () -> GeoMath.utmSridForPoint(181.0, 0.0));
        assertThrows(IllegalArgumentException.class, () -> GeoMath.utmSridForPoint(107.0, -91.0));
        assertThrows(IllegalArgumentException.class, () -> GeoMath.utmSridForPoint(Double.NaN, -6.0));
        assertThrows(IllegalArgumentException.class, () -> GeoMath.utmSridForPoint(107.0, Double.POSITIVE_INFINITY));
    }

    @Test
    void validateGeoJson_acceptsValidPolygonAndDetectsWideSpan() {
        String valid = """
                {"type":"Polygon","coordinates":[[[107.60,-6.91],[107.61,-6.91],[107.61,-6.90],[107.60,-6.90],[107.60,-6.91]]]}
                """;
        GeoMath.ValidationResult vr = GeoMath.validateGeoJson(valid);
        assertTrue(vr.valid());
        assertEquals("Polygon", vr.geomType());
        assertEquals(5, vr.vertexCount());
        assertFalse(vr.wideSpan());

        String wide = """
                {"type":"LineString","coordinates":[[100.0,-2.0],[110.0,-2.0]]}
                """;
        GeoMath.ValidationResult wvr = GeoMath.validateGeoJson(wide);
        assertTrue(wvr.valid());
        assertTrue(wvr.wideSpan());
    }

    @Test
    void validateGeoJson_rejectsSelfIntersectionEmptyAndVertexLimit() {
        // Bowtie self-intersecting polygon
        String bowtie = """
                {"type":"Polygon","coordinates":[[[0,0],[2,2],[2,0],[0,2],[0,0]]]}
                """;
        GeoMath.ValidationResult bt = GeoMath.validateGeoJson(bowtie);
        assertFalse(bt.valid());
        assertEquals("INVALID_TOPOLOGY", bt.errorCode());

        // Empty polygon
        String empty = """
                {"type":"Polygon","coordinates":[]}
                """;
        GeoMath.ValidationResult emp = GeoMath.validateGeoJson(empty);
        assertFalse(emp.valid());
        assertEquals("EMPTY_GEOMETRY", emp.errorCode());

        // Vertex cap
        String line = """
                {"type":"LineString","coordinates":[[107.0,-6.0],[107.1,-6.0],[107.2,-6.0],[107.3,-6.0]]}
                """;
        GeoMath.ValidationResult cap = GeoMath.validateGeoJson(line, 4326, 3);
        assertFalse(cap.valid());
        assertEquals("TOO_MANY_VERTICES", cap.errorCode());

        // Out of WGS84 range
        String badBounds = """
                {"type":"Point","coordinates":[200.0,-6.0]}
                """;
        GeoMath.ValidationResult oob = GeoMath.validateGeoJson(badBounds, 4326, 100);
        assertFalse(oob.valid());
        assertEquals("OUT_OF_RANGE_WGS84", oob.errorCode());
    }
}
