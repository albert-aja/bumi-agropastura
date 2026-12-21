package com.bumi.agropastura.gis;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class ImportFileParserTest {

    @Test
    void detectFormat_acceptsAllPhase1bFormats_rejectsBareShpAndUnknown() {
        assertEquals("geojson", ImportFileParser.detectFormat("plots.geojson"));
        assertEquals("geojson", ImportFileParser.detectFormat("PLOTS.JSON"));
        assertEquals("csv", ImportFileParser.detectFormat("assets.csv"));
        assertEquals("geopackage", ImportFileParser.detectFormat("estate.gpkg"));
        assertEquals("kml", ImportFileParser.detectFormat("estate.KML"));
        assertEquals("shapefile", ImportFileParser.detectFormat("estate.zip"));

        IllegalArgumentException shpErr = assertThrows(IllegalArgumentException.class,
                () -> ImportFileParser.detectFormat("estate.shp"));
        assertTrue(shpErr.getMessage().contains(".zip"));
        assertThrows(IllegalArgumentException.class, () -> ImportFileParser.detectFormat("estate.pdf"));
        assertThrows(IllegalArgumentException.class, () -> ImportFileParser.detectFormat(""));
    }

    @Test
    void parseGeoJson_handlesFeatureCollectionAndFlagsInvalidFeatures() {
        String geojson = """
                {
                  "type": "FeatureCollection",
                  "crs": {"type": "name", "properties": {"name": "urn:ogc:def:crs:EPSG::4326"}},
                  "features": [
                    {
                      "type": "Feature",
                      "properties": {"code": "WH-10", "name": "Warehouse 10"},
                      "geometry": {"type": "Point", "coordinates": [107.606, -6.915]}
                    },
                    {
                      "type": "Feature",
                      "properties": {"code": "BAD-1"},
                      "geometry": {"type": "Polygon", "coordinates": [[[0,0],[2,2],[2,0],[0,2],[0,0]]]}
                    },
                    {
                      "type": "Feature",
                      "properties": {"code": "NULL-1"},
                      "geometry": null
                    }
                  ]
                }
                """;
        ImportFileParser.ParseResult res = ImportFileParser.parse(geojson.getBytes(StandardCharsets.UTF_8), "geojson", null);
        assertEquals(4326, res.detectedSrid());
        assertEquals(3, res.featureCount());
        assertEquals(1, res.validCount());
        assertEquals(2, res.errorCount());
        assertEquals("WH-10", res.features().get(0).properties().get("code"));
        assertTrue(res.features().get(0).valid());
        assertEquals("INVALID_TOPOLOGY", res.issues().get(0).code());
        assertEquals("MISSING_GEOMETRY", res.issues().get(1).code());
    }

    @Test
    void parseGeoJson_handlesSingleFeatureAndMalformedJson() {
        String single = """
                {"type":"Feature","properties":{"code":"PT-1"},"geometry":{"type":"Point","coordinates":[107.6,-6.9]}}
                """;
        ImportFileParser.ParseResult res = ImportFileParser.parse(single.getBytes(StandardCharsets.UTF_8), "geojson", null);
        assertEquals(1, res.validCount());
        assertEquals("Point", res.features().get(0).geomType());

        assertThrows(IllegalArgumentException.class,
                () -> ImportFileParser.parse("{not-json".getBytes(StandardCharsets.UTF_8), "geojson", null));
    }

    @Test
    void parseCsv_supportsLatLonAndFlagsBadRowsWithoutAbortingValidOnes() {
        String csv = "\uFEFFcode,name,lat,lon,category\n"
                + "WS-10,\"North Well, A\",-6.915,107.606,water_source\n"
                + "WS-BAD,Broken Row,not-a-num,107.607,water_source\n"
                + "WS-EMPTY,Empty Row,,,water_source\n";
        ImportFileParser.ParseResult res = ImportFileParser.parse(csv.getBytes(StandardCharsets.UTF_8), "csv", null);
        assertEquals(3, res.featureCount());
        assertEquals(1, res.validCount());
        assertEquals(2, res.errorCount());
        assertEquals("North Well, A", res.features().get(0).properties().get("name"));
        assertEquals("Point", res.features().get(0).geomType());
    }

    @Test
    void parseCsv_supportsWktColumn() {
        String csv = "code,name,wkt\n"
                + "CAN-1,Main Canal,\"LINESTRING (107.60 -6.91, 107.61 -6.91)\"\n";
        ImportFileParser.ParseResult res = ImportFileParser.parse(csv.getBytes(StandardCharsets.UTF_8), "csv", null);
        assertEquals(1, res.featureCount());
        assertEquals(1, res.validCount());
        assertEquals("LineString", res.features().get(0).geomType());
    }
}
