package com.bumi.agropastura.gis.format;

import com.bumi.agropastura.gis.GeoMath;
import com.bumi.agropastura.gis.ImportFileParser;
import com.bumi.agropastura.gis.ImportFileParser.ParseResult;
import com.bumi.agropastura.gis.ImportFileParser.ParsedFeature;
import com.bumi.agropastura.gis.dto.GisDtos.ImportValidationIssueDto;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.locationtech.jts.geom.*;
import org.locationtech.jts.io.WKTReader;
import org.locationtech.jts.io.geojson.GeoJsonWriter;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Pure KML 2.2 codec (JDK XML DOM + JTS).
 * XXE-hardened: DOCTYPE declarations and external entities are strictly forbidden.
 */
public final class KmlCodec {

    private static final GeometryFactory GF = new GeometryFactory();
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private KmlCodec() {}

    public static ParseResult parse(byte[] content, Integer requestedSrid) {
        int srid = requestedSrid != null ? requestedSrid : GeoMath.WGS84_SRID;
        Document doc = parseXmlSecure(content);
        NodeList placemarks = doc.getElementsByTagNameNS("*", "Placemark");
        if (placemarks.getLength() > ImportFileParser.MAX_FEATURES) {
            throw new IllegalArgumentException(
                    "KML contains " + placemarks.getLength() + " placemarks; maximum is " + ImportFileParser.MAX_FEATURES);
        }

        GeoJsonWriter geoJsonWriter = new GeoJsonWriter();
        geoJsonWriter.setEncodeCRS(false);

        List<ParsedFeature> features = new ArrayList<>();
        List<ImportValidationIssueDto> issues = new ArrayList<>();
        int validCount = 0;

        for (int i = 0; i < placemarks.getLength(); i++) {
            Element pm = (Element) placemarks.item(i);
            Map<String, Object> props = extractProperties(pm);
            Geometry geom = findAndParseGeometry(pm);
            if (geom == null) {
                issues.add(new ImportValidationIssueDto(i, "ERROR", "MISSING_GEOMETRY", "placemark has no supported geometry"));
                features.add(new ParsedFeature(i, props, null, null, false, "placemark has no supported geometry"));
                continue;
            }
            String geoJson = geoJsonWriter.write(geom);
            GeoMath.ValidationResult vr = GeoMath.validateGeoJson(geoJson, srid, ImportFileParser.MAX_VERTICES_PER_FEATURE);
            if (!vr.valid()) {
                issues.add(new ImportValidationIssueDto(i, "ERROR", vr.errorCode(), vr.errorMessage()));
                features.add(new ParsedFeature(i, props, null, null, false, vr.errorMessage()));
                continue;
            }
            try {
                Map<String, Object> geomMap = MAPPER.readValue(geoJson, MAP_TYPE);
                features.add(new ParsedFeature(i, props, geomMap, vr.geomType(), true, null));
                validCount++;
            } catch (Exception e) {
                issues.add(new ImportValidationIssueDto(i, "ERROR", "INVALID_GEOJSON", e.getMessage()));
                features.add(new ParsedFeature(i, props, null, null, false, e.getMessage()));
            }
        }
        return new ParseResult(srid, features, issues, features.size(), validCount, features.size() - validCount);
    }

    public static byte[] writeKml(String docName, List<ExportFeatureRow> rows) {
        WKTReader wktReader = new WKTReader(GF);
        StringBuilder sb = new StringBuilder(1024);
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<kml xmlns=\"http://www.opengis.net/kml/2.2\">\n");
        sb.append("<Document>\n");
        sb.append("  <name>").append(xmlEscape(docName == null ? "Bumi Export" : docName)).append("</name>\n");
        for (ExportFeatureRow r : rows) {
            sb.append("  <Placemark>\n");
            String label = r.name() != null && !r.name().isBlank() ? r.name() : (r.code() != null ? r.code() : r.subjectId());
            sb.append("    <name>").append(xmlEscape(label)).append("</name>\n");
            sb.append("    <ExtendedData>\n");
            appendData(sb, "subject_type", r.subjectType());
            appendData(sb, "subject_id", r.subjectId());
            appendData(sb, "code", r.code());
            appendData(sb, "version", String.valueOf(r.version()));
            appendData(sb, "source_srid", String.valueOf(r.sourceSrid()));
            if (r.calcSrid() != null) appendData(sb, "calc_srid", String.valueOf(r.calcSrid()));
            if (r.areaM2() != null) appendData(sb, "area_m2", r.areaM2().toPlainString());
            if (r.perimeterM() != null) appendData(sb, "perimeter_m", r.perimeterM().toPlainString());
            if (r.lengthM() != null) appendData(sb, "length_m", r.lengthM().toPlainString());
            sb.append("    </ExtendedData>\n");
            if (r.wkt() != null && !r.wkt().isBlank()) {
                try {
                    Geometry g = wktReader.read(r.wkt());
                    sb.append(geometryToKml(g, "    "));
                } catch (Exception e) {
                    throw new IllegalStateException("failed to serialize WKT to KML for " + r.subjectId(), e);
                }
            }
            sb.append("  </Placemark>\n");
        }
        sb.append("</Document>\n");
        sb.append("</kml>\n");
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ secure XML parsing

    private static Document parseXmlSecure(byte[] content) {
        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setNamespaceAware(true);
            dbf.setXIncludeAware(false);
            dbf.setExpandEntityReferences(false);
            dbf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
            dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            dbf.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            DocumentBuilder builder = dbf.newDocumentBuilder();
            return builder.parse(new ByteArrayInputStream(content));
        } catch (Exception e) {
            throw new IllegalArgumentException("invalid or disallowed KML XML: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ KML -> JTS

    private static Map<String, Object> extractProperties(Element pm) {
        Map<String, Object> props = new LinkedHashMap<>();
        String name = directChildText(pm, "name");
        if (name != null && !name.isBlank()) props.put("name", name.trim());
        String desc = directChildText(pm, "description");
        if (desc != null && !desc.isBlank()) props.put("description", desc.trim());

        NodeList children = pm.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (!(children.item(i) instanceof Element el) || !"ExtendedData".equals(localName(el))) continue;
            NodeList dataNodes = el.getElementsByTagNameNS("*", "Data");
            for (int d = 0; d < dataNodes.getLength(); d++) {
                Element dataEl = (Element) dataNodes.item(d);
                String key = dataEl.getAttribute("name");
                String val = directChildText(dataEl, "value");
                if (key != null && !key.isBlank() && val != null) {
                    props.put(key.trim(), val.trim());
                }
            }
            NodeList simpleNodes = el.getElementsByTagNameNS("*", "SimpleData");
            for (int s = 0; s < simpleNodes.getLength(); s++) {
                Element sd = (Element) simpleNodes.item(s);
                String key = sd.getAttribute("name");
                String val = sd.getTextContent();
                if (key != null && !key.isBlank() && val != null) {
                    props.put(key.trim(), val.trim());
                }
            }
        }
        return props;
    }

    private static Geometry findAndParseGeometry(Element parent) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            if (!(n instanceof Element el)) continue;
            Geometry g = parseGeometryElement(el);
            if (g != null) return g;
        }
        return null;
    }

    private static Geometry parseGeometryElement(Element el) {
        return switch (localName(el)) {
            case "Point" -> {
                Coordinate[] coords = parseCoordinates(firstDescendantText(el, "coordinates"));
                yield coords.length == 0 ? null : GF.createPoint(coords[0]);
            }
            case "LineString" -> {
                Coordinate[] coords = parseCoordinates(firstDescendantText(el, "coordinates"));
                yield coords.length == 0 ? null : GF.createLineString(coords);
            }
            case "Polygon" -> parsePolygon(el);
            case "MultiGeometry" -> parseMultiGeometry(el);
            default -> null;
        };
    }

    private static Polygon parsePolygon(Element el) {
        LinearRing shell = null;
        List<LinearRing> holes = new ArrayList<>();
        NodeList children = el.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (!(children.item(i) instanceof Element child)) continue;
            String tag = localName(child);
            if ("outerBoundaryIs".equals(tag)) {
                Coordinate[] c = parseCoordinates(firstDescendantText(child, "coordinates"));
                if (c.length >= 4) shell = GF.createLinearRing(closeRing(c));
            } else if ("innerBoundaryIs".equals(tag)) {
                Coordinate[] c = parseCoordinates(firstDescendantText(child, "coordinates"));
                if (c.length >= 4) holes.add(GF.createLinearRing(closeRing(c)));
            }
        }
        if (shell == null) return null;
        return GF.createPolygon(shell, holes.toArray(new LinearRing[0]));
    }

    private static Geometry parseMultiGeometry(Element el) {
        List<Geometry> parts = new ArrayList<>();
        NodeList children = el.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (!(children.item(i) instanceof Element child)) continue;
            Geometry g = parseGeometryElement(child);
            if (g != null) parts.add(g);
        }
        if (parts.isEmpty()) return null;
        if (parts.stream().allMatch(g -> g instanceof Point)) {
            return GF.createMultiPoint(parts.stream().map(g -> (Point) g).toArray(Point[]::new));
        }
        if (parts.stream().allMatch(g -> g instanceof LineString)) {
            return GF.createMultiLineString(parts.stream().map(g -> (LineString) g).toArray(LineString[]::new));
        }
        if (parts.stream().allMatch(g -> g instanceof Polygon)) {
            return GF.createMultiPolygon(parts.stream().map(g -> (Polygon) g).toArray(Polygon[]::new));
        }
        return GF.createGeometryCollection(parts.toArray(new Geometry[0]));
    }

    private static Coordinate[] parseCoordinates(String text) {
        if (text == null || text.isBlank()) return new Coordinate[0];
        String[] tuples = text.trim().split("\\s+");
        List<Coordinate> coords = new ArrayList<>(tuples.length);
        for (String t : tuples) {
            if (t.isBlank()) continue;
            String[] parts = t.split(",");
            if (parts.length < 2) {
                throw new IllegalArgumentException("invalid KML coordinate tuple: " + t);
            }
            double lon = Double.parseDouble(parts[0].trim());
            double lat = Double.parseDouble(parts[1].trim());
            coords.add(new Coordinate(lon, lat));
        }
        return coords.toArray(new Coordinate[0]);
    }

    private static Coordinate[] closeRing(Coordinate[] coords) {
        if (coords.length >= 3 && !coords[0].equals2D(coords[coords.length - 1])) {
            Coordinate[] closed = Arrays.copyOf(coords, coords.length + 1);
            closed[closed.length - 1] = new Coordinate(coords[0].x, coords[0].y);
            return closed;
        }
        return coords;
    }

    // ------------------------------------------------------------------ JTS -> KML

    private static String geometryToKml(Geometry g, String indent) {
        if (g instanceof Point p) {
            return indent + "<Point><coordinates>" + formatCoord(p.getCoordinate()) + "</coordinates></Point>\n";
        }
        if (g instanceof LineString ls) {
            return indent + "<LineString><coordinates>" + formatCoords(ls.getCoordinates()) + "</coordinates></LineString>\n";
        }
        if (g instanceof Polygon poly) {
            StringBuilder sb = new StringBuilder();
            sb.append(indent).append("<Polygon>\n");
            sb.append(indent).append("  <outerBoundaryIs><LinearRing><coordinates>")
                    .append(formatCoords(poly.getExteriorRing().getCoordinates()))
                    .append("</coordinates></LinearRing></outerBoundaryIs>\n");
            for (int i = 0; i < poly.getNumInteriorRing(); i++) {
                sb.append(indent).append("  <innerBoundaryIs><LinearRing><coordinates>")
                        .append(formatCoords(poly.getInteriorRingN(i).getCoordinates()))
                        .append("</coordinates></LinearRing></innerBoundaryIs>\n");
            }
            sb.append(indent).append("</Polygon>\n");
            return sb.toString();
        }
        if (g instanceof GeometryCollection gc) {
            StringBuilder sb = new StringBuilder();
            sb.append(indent).append("<MultiGeometry>\n");
            for (int i = 0; i < gc.getNumGeometries(); i++) {
                sb.append(geometryToKml(gc.getGeometryN(i), indent + "  "));
            }
            sb.append(indent).append("</MultiGeometry>\n");
            return sb.toString();
        }
        return "";
    }

    private static String formatCoords(Coordinate[] coords) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < coords.length; i++) {
            if (i > 0) sb.append(' ');
            sb.append(formatCoord(coords[i]));
        }
        return sb.toString();
    }

    private static String formatCoord(Coordinate c) {
        return c.x + "," + c.y;
    }

    private static void appendData(StringBuilder sb, String name, String value) {
        if (value == null) return;
        sb.append("      <Data name=\"").append(xmlEscape(name)).append("\"><value>")
                .append(xmlEscape(value)).append("</value></Data>\n");
    }

    private static String localName(Element el) {
        String ln = el.getLocalName();
        return ln != null ? ln : el.getTagName();
    }

    private static String directChildText(Element parent, String tag) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element el && tag.equals(localName(el))) {
                return el.getTextContent();
            }
        }
        return null;
    }

    private static String firstDescendantText(Element parent, String tag) {
        NodeList list = parent.getElementsByTagNameNS("*", tag);
        return list.getLength() > 0 ? list.item(0).getTextContent() : null;
    }

    private static String xmlEscape(String s) {
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
