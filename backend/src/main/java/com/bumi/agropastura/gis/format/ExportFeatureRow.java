package com.bumi.agropastura.gis.format;

import java.math.BigDecimal;

/** Shared row projection for GIS vector exports (CSV, GeoPackage, KML). */
public record ExportFeatureRow(
        String subjectType,
        String subjectId,
        String code,
        String name,
        int version,
        int sourceSrid,
        Integer calcSrid,
        BigDecimal areaM2,
        BigDecimal perimeterM,
        BigDecimal lengthM,
        BigDecimal centroidLon,
        BigDecimal centroidLat,
        String wkt
) {}
