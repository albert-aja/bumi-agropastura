package com.bumi.agropastura.gis;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.io.ParseException;
import org.locationtech.jts.io.geojson.GeoJsonReader;
import org.locationtech.jts.operation.valid.IsValidOp;
import org.locationtech.jts.operation.valid.TopologyValidationError;

/** Pure geospatial utilities and JTS validation helpers (no DB, no Spring dependencies). */
public final class GeoMath {

    public static final int WGS84_SRID = 4326;
    public static final int DEFAULT_MAX_VERTICES = 50_000;
    public static final double UTM_ZONE_WIDTH_DEG = 6.0;

    private static final GeometryFactory GEOM_FACTORY = new GeometryFactory();

    private GeoMath() {}

    /**
     * Derives the WGS84 UTM EPSG code for a lon/lat point.
     * Matches SQL function {@code utm_srid_for_point(p_lon, p_lat)}.
     * Indonesia spans zones 46..54 (N: 32646..32654, S: 32746..32754).
     */
    public static int utmSridForPoint(double lon, double lat) {
        if (!Double.isFinite(lon) || !Double.isFinite(lat)) {
            throw new IllegalArgumentException("coordinates must be finite numbers");
        }
        if (lon < -180.0 || lon > 180.0) {
            throw new IllegalArgumentException("longitude out of range [-180, 180]: " + lon);
        }
        if (lat < -90.0 || lat > 90.0) {
            throw new IllegalArgumentException("latitude out of range [-90, 90]: " + lat);
        }
        int base = lat >= 0.0 ? 32600 : 32700;
        int zone = (int) Math.floor((lon + 180.0) / UTM_ZONE_WIDTH_DEG) + 1;
        zone = Math.max(1, Math.min(60, zone));
        return base + zone;
    }

    /** True when geometry spans wider than one 6-degree UTM zone and should fall back to geodetic calculation. */
    public static boolean isWideSpan(double minLon, double maxLon) {
        return (maxLon - minLon) > UTM_ZONE_WIDTH_DEG;
    }

    /**
     * Validates a GeoJSON geometry string using JTS before it reaches PostGIS.
     * Checks syntax, non-empty, finite coordinates, WGS84 bounds (when sourceSrid is 4326), vertex count cap, and topology.
     */
    public static ValidationResult validateGeoJson(String geoJson, int sourceSrid, int maxVertices) {
        if (geoJson == null || geoJson.isBlank()) {
            return ValidationResult.invalid("EMPTY_GEOMETRY", "geometry is required");
        }
        Geometry geom;
        try {
            GeoJsonReader reader = new GeoJsonReader(GEOM_FACTORY);
            geom = reader.read(geoJson);
        } catch (ParseException | RuntimeException e) {
            return ValidationResult.invalid("INVALID_GEOJSON", "invalid GeoJSON geometry: " + e.getMessage());
        }
        if (geom == null || geom.isEmpty()) {
            return ValidationResult.invalid("EMPTY_GEOMETRY", "geometry must not be empty");
        }
        Coordinate[] coords = geom.getCoordinates();
        if (coords.length > maxVertices) {
            return ValidationResult.invalid("TOO_MANY_VERTICES",
                    "geometry has " + coords.length + " vertices, max allowed is " + maxVertices);
        }
        for (Coordinate c : coords) {
            if (!Double.isFinite(c.x) || !Double.isFinite(c.y)) {
                return ValidationResult.invalid("NON_FINITE_COORD", "geometry contains NaN or Infinity coordinate");
            }
            if (sourceSrid == WGS84_SRID && (c.x < -180.0 || c.x > 180.0 || c.y < -90.0 || c.y > 90.0)) {
                return ValidationResult.invalid("OUT_OF_RANGE_WGS84",
                        "WGS84 coordinate out of range: [" + c.x + ", " + c.y + "]");
            }
        }
        IsValidOp validOp = new IsValidOp(geom);
        TopologyValidationError err = validOp.getValidationError();
        if (err != null) {
            return ValidationResult.invalid("INVALID_TOPOLOGY", err.getMessage());
        }
        Envelope env = geom.getEnvelopeInternal();
        boolean wide = sourceSrid == WGS84_SRID && isWideSpan(env.getMinX(), env.getMaxX());
        return new ValidationResult(true, geom.getGeometryType(), coords.length, wide, null, null);
    }

    public static ValidationResult validateGeoJson(String geoJson) {
        return validateGeoJson(geoJson, WGS84_SRID, DEFAULT_MAX_VERTICES);
    }

    public record ValidationResult(
            boolean valid,
            String geomType,
            int vertexCount,
            boolean wideSpan,
            String errorCode,
            String errorMessage
    ) {
        static ValidationResult invalid(String code, String message) {
            return new ValidationResult(false, null, 0, false, code, message);
        }
    }
}
