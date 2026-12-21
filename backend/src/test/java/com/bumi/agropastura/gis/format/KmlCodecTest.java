package com.bumi.agropastura.gis.format;

import com.bumi.agropastura.gis.ImportFileParser.ParseResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class KmlCodecTest {

    @Test
    void parse_supportsPointLinePolygonHoleMultiGeometryAndExtendedData() {
        String kml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <kml xmlns="http://www.opengis.net/kml/2.2">
                  <Document>
                    <Placemark>
                      <name>Pump House A</name>
                      <description>Main intake</description>
                      <ExtendedData>
                        <Data name="code"><value>PS-01</value></Data>
                        <Data name="category"><value>pump_station</value></Data>
                      </ExtendedData>
                      <Point><coordinates>107.606,-6.915,12.5</coordinates></Point>
                    </Placemark>
                    <Placemark>
                      <name>Canal 1</name>
                      <ExtendedData>
                        <SchemaData schemaUrl="#s1">
                          <SimpleData name="code">CAN-01</SimpleData>
                        </SchemaData>
                      </ExtendedData>
                      <LineString><coordinates>107.606,-6.915 107.608,-6.915</coordinates></LineString>
                    </Placemark>
                    <Placemark>
                      <name>Block With Hole</name>
                      <Polygon>
                        <outerBoundaryIs><LinearRing><coordinates>
                          107.600,-6.920 107.610,-6.920 107.610,-6.910 107.600,-6.910 107.600,-6.920
                        </coordinates></LinearRing></outerBoundaryIs>
                        <innerBoundaryIs><LinearRing><coordinates>
                          107.603,-6.917 107.603,-6.913 107.607,-6.913 107.607,-6.917 107.603,-6.917
                        </coordinates></LinearRing></innerBoundaryIs>
                      </Polygon>
                    </Placemark>
                    <Placemark>
                      <name>Multi Asset</name>
                      <MultiGeometry>
                        <Point><coordinates>107.601,-6.911</coordinates></Point>
                        <Point><coordinates>107.602,-6.912</coordinates></Point>
                      </MultiGeometry>
                    </Placemark>
                  </Document>
                </kml>
                """;
        ParseResult res = KmlCodec.parse(kml.getBytes(StandardCharsets.UTF_8), null);
        assertEquals(4326, res.detectedSrid());
        assertEquals(4, res.featureCount());
        assertEquals(4, res.validCount());
        assertEquals(0, res.errorCount());

        assertEquals("Point", res.features().get(0).geomType());
        assertEquals("PS-01", res.features().get(0).properties().get("code"));
        assertEquals("pump_station", res.features().get(0).properties().get("category"));
        assertEquals("Pump House A", res.features().get(0).properties().get("name"));

        assertEquals("LineString", res.features().get(1).geomType());
        assertEquals("CAN-01", res.features().get(1).properties().get("code"));

        assertEquals("Polygon", res.features().get(2).geomType());
        @SuppressWarnings("unchecked")
        List<List<?>> rings = (List<List<?>>) res.features().get(2).geometry().get("coordinates");
        assertEquals(2, rings.size(), "polygon should preserve outer ring + 1 inner hole");

        assertEquals("MultiPoint", res.features().get(3).geomType());
    }

    @Test
    void parse_rejectsXxeDoctypeDeclaration() {
        String xxe = """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
                <kml xmlns="http://www.opengis.net/kml/2.2">
                  <Document>
                    <Placemark><name>&xxe;</name><Point><coordinates>107.6,-6.9</coordinates></Point></Placemark>
                  </Document>
                </kml>
                """;
        assertThrows(IllegalArgumentException.class, () -> KmlCodec.parse(xxe.getBytes(StandardCharsets.UTF_8), null));
    }

    @Test
    void writeKml_roundTripsThroughParse() {
        List<ExportFeatureRow> rows = List.of(
                new ExportFeatureRow("spatial_asset", "id-1", "WH-KML-1", "Warehouse KML", 1, 4326, 32748,
                        null, null, null, BigDecimal.valueOf(107.606), BigDecimal.valueOf(-6.915),
                        "POINT (107.606 -6.915)"),
                new ExportFeatureRow("zone", "id-2", "Z-KML-1", "Corn Plot", 2, 4326, 32748,
                        BigDecimal.valueOf(1000.0), BigDecimal.valueOf(130.0), null,
                        BigDecimal.valueOf(107.605), BigDecimal.valueOf(-6.914),
                        "POLYGON ((107.60 -6.92, 107.61 -6.92, 107.61 -6.91, 107.60 -6.91, 107.60 -6.92))")
        );
        byte[] bytes = KmlCodec.writeKml("RoundTrip", rows);
        ParseResult res = KmlCodec.parse(bytes, null);
        assertEquals(2, res.featureCount());
        assertEquals(2, res.validCount());
        assertEquals("WH-KML-1", res.features().get(0).properties().get("code"));
        assertEquals("Warehouse KML", res.features().get(0).properties().get("name"));
        assertEquals("Point", res.features().get(0).geomType());
        assertEquals("Z-KML-1", res.features().get(1).properties().get("code"));
        assertEquals("Polygon", res.features().get(1).geomType());
    }
}
