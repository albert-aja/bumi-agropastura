package com.bumi.agropastura.gis.satellite;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Pure Sentinel-2 L2A vegetation index & SCL cloud-masking calculator.
 * Cloudy/missing observations ALWAYS emit null indices (never conflated with crop stress).
 * Indices are advisory canopy reflectance indicators — NOT definitive crop-health diagnoses.
 */
public final class VegetationIndexCalculator {

    public static final int MAX_CSV_ROWS = 100_000;
    // Sentinel-2 L2A Scene Classification Layer (SCL): 2=dark area, 4=vegetation, 5=bare soil, 6=water, 7=unclassified
    private static final Set<Integer> VALID_SCL = Set.of(2, 4, 5, 6, 7);

    private VegetationIndexCalculator() {}

    public static ZoneIndexMetrics compute(List<BandPixel> pixels) {
        if (pixels == null || pixels.isEmpty()) {
            return new ZoneIndexMetrics(
                    "missing", BigDecimal.ZERO.setScale(4), null,
                    null, null, null, null,
                    null, null, null,
                    null, null, null,
                    null, "No pixel observations available for this zone.", 0
            );
        }

        int total = pixels.size();
        List<Double> ndvis = new ArrayList<>();
        List<Double> ndwis = new ArrayList<>();
        List<Double> evis = new ArrayList<>();

        for (BandPixel p : pixels) {
            if (p.scl() != null && !VALID_SCL.contains(p.scl())) continue;
            double b02 = scaleReflectance(p.b02());
            double b03 = scaleReflectance(p.b03());
            double b04 = scaleReflectance(p.b04());
            double b08 = scaleReflectance(p.b08());
            if (!Double.isFinite(b02) || !Double.isFinite(b03) || !Double.isFinite(b04) || !Double.isFinite(b08)) continue;

            double ndviDen = b08 + b04;
            if (Math.abs(ndviDen) >= 1e-6) {
                ndvis.add(clamp((b08 - b04) / ndviDen, -1.0, 1.0));
            }
            double ndwiDen = b03 + b08;
            if (Math.abs(ndwiDen) >= 1e-6) {
                ndwis.add(clamp((b03 - b08) / ndwiDen, -1.0, 1.0));
            }
            double eviDen = b08 + 6.0 * b04 - 7.5 * b02 + 1.0;
            if (Math.abs(eviDen) >= 0.01) {
                evis.add(clamp(2.5 * (b08 - b04) / eviDen, -1.0, 1.0));
            }
        }

        int validCount = ndvis.size();
        double validRatio = (double) validCount / total;
        double cloudMaskedPct = (1.0 - validRatio) * 100.0;

        if (validRatio < 0.30 || validCount == 0) {
            return new ZoneIndexMetrics(
                    "cloudy_masked",
                    bd(validRatio, 4),
                    bd(cloudMaskedPct, 2),
                    null, null, null, null,
                    null, null, null,
                    null, null, null,
                    null,
                    "Observation unavailable due to cloud cover (SCL mask).",
                    validCount
            );
        }

        String quality = validRatio < 0.80 ? "partial_cloud" : "valid";
        double ndviMean = mean(ndvis);
        double suggestedFCover = clamp((ndviMean - 0.15) / 0.70, 0.0, 1.0);
        String note = "partial_cloud".equals(quality)
                ? "Partial cloud cover masked; interpret reflectance cautiously."
                : "Advisory canopy reflectance only; not a crop-health diagnosis.";

        return new ZoneIndexMetrics(
                quality,
                bd(validRatio, 4),
                bd(cloudMaskedPct, 2),
                bd(ndviMean, 4),
                bd(min(ndvis), 4),
                bd(max(ndvis), 4),
                bd(stddev(ndvis, ndviMean), 4),
                ndwis.isEmpty() ? null : bd(mean(ndwis), 4),
                ndwis.isEmpty() ? null : bd(min(ndwis), 4),
                ndwis.isEmpty() ? null : bd(max(ndwis), 4),
                evis.isEmpty() ? null : bd(mean(evis), 4),
                evis.isEmpty() ? null : bd(min(evis), 4),
                evis.isEmpty() ? null : bd(max(evis), 4),
                bd(suggestedFCover, 4),
                note,
                validCount
        );
    }

    /** Parses CSV rows: zone_code,b02,b03,b04,b08,scl (multiple pixels per zone allowed). */
    public static Map<String, List<BandPixel>> parseBandSamplesCsv(byte[] content) {
        if (content == null || content.length == 0) {
            throw new IllegalArgumentException("band samples CSV is empty");
        }
        String text = new String(content, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        String[] lines = text.split("\\r?\\n");
        if (lines.length < 2) {
            throw new IllegalArgumentException("band samples CSV requires header and data rows");
        }
        if (lines.length - 1 > MAX_CSV_ROWS) {
            throw new IllegalArgumentException("band samples CSV exceeds max rows of " + MAX_CSV_ROWS);
        }

        String[] headers = lines[0].trim().split(",");
        int zoneIdx = findCol(headers, "zone_code", "zone", "code");
        int b02Idx = findCol(headers, "b02", "blue");
        int b03Idx = findCol(headers, "b03", "green");
        int b04Idx = findCol(headers, "b04", "red");
        int b08Idx = findCol(headers, "b08", "nir");
        int sclIdx = findCol(headers, "scl", "cloud_class");
        if (zoneIdx < 0 || b02Idx < 0 || b03Idx < 0 || b04Idx < 0 || b08Idx < 0) {
            throw new IllegalArgumentException("CSV must contain zone_code, b02, b03, b04, b08 columns (optional scl)");
        }

        Map<String, List<BandPixel>> out = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            String[] cols = line.split(",");
            String zoneCode = cols[zoneIdx].trim();
            if (zoneCode.isEmpty()) continue;
            double b02 = Double.parseDouble(cols[b02Idx].trim());
            double b03 = Double.parseDouble(cols[b03Idx].trim());
            double b04 = Double.parseDouble(cols[b04Idx].trim());
            double b08 = Double.parseDouble(cols[b08Idx].trim());
            Integer scl = (sclIdx >= 0 && sclIdx < cols.length && !cols[sclIdx].trim().isEmpty())
                    ? Integer.parseInt(cols[sclIdx].trim()) : null;
            out.computeIfAbsent(zoneCode, k -> new ArrayList<>()).add(new BandPixel(b02, b03, b04, b08, scl));
        }
        return out;
    }

    public static Map<String, Object> toBandSamplesJson(Map<String, List<BandPixel>> samples) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, List<BandPixel>> e : samples.entrySet()) {
            List<Map<String, Object>> list = new ArrayList<>(e.getValue().size());
            for (BandPixel p : e.getValue()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("b02", p.b02());
                m.put("b03", p.b03());
                m.put("b04", p.b04());
                m.put("b08", p.b08());
                if (p.scl() != null) m.put("scl", p.scl());
                list.add(m);
            }
            out.put(e.getKey(), list);
        }
        return out;
    }

    public static List<BandPixel> parseZonePixelsFromJson(Object raw) {
        if (!(raw instanceof List<?> list)) return List.of();
        List<BandPixel> out = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> m)) continue;
            double b02 = toDouble(m.get("b02"));
            double b03 = toDouble(m.get("b03"));
            double b04 = toDouble(m.get("b04"));
            double b08 = toDouble(m.get("b08"));
            Integer scl = m.get("scl") instanceof Number n ? n.intValue() : null;
            out.add(new BandPixel(b02, b03, b04, b08, scl));
        }
        return out;
    }

    private static double scaleReflectance(double v) {
        return v > 1.5 ? v / 10_000.0 : v; // auto-handle Sentinel-2 integer DN (0..10000) vs float reflectance (0..1)
    }

    private static double toDouble(Object o) {
        return o instanceof Number n ? n.doubleValue() : Double.NaN;
    }

    private static int findCol(String[] headers, String... names) {
        for (int i = 0; i < headers.length; i++) {
            String h = headers[i].trim().toLowerCase(Locale.ROOT);
            for (String n : names) if (h.equals(n)) return i;
        }
        return -1;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static double mean(List<Double> vals) {
        double s = 0;
        for (double v : vals) s += v;
        return s / vals.size();
    }

    private static double min(List<Double> vals) {
        double m = vals.get(0);
        for (double v : vals) if (v < m) m = v;
        return m;
    }

    private static double max(List<Double> vals) {
        double m = vals.get(0);
        for (double v : vals) if (v > m) m = v;
        return m;
    }

    private static double stddev(List<Double> vals, double mean) {
        double s = 0;
        for (double v : vals) {
            double d = v - mean;
            s += d * d;
        }
        return Math.sqrt(s / vals.size());
    }

    private static BigDecimal bd(double v, int scale) {
        return Double.isFinite(v) ? BigDecimal.valueOf(v).setScale(scale, RoundingMode.HALF_UP) : null;
    }

    public record BandPixel(double b02, double b03, double b04, double b08, Integer scl) {}

    public record ZoneIndexMetrics(
            String observationQuality,
            BigDecimal validPixelRatio,
            BigDecimal cloudMaskedPct,
            BigDecimal ndviMean,
            BigDecimal ndviMin,
            BigDecimal ndviMax,
            BigDecimal ndviStd,
            BigDecimal ndwiMean,
            BigDecimal ndwiMin,
            BigDecimal ndwiMax,
            BigDecimal eviMean,
            BigDecimal eviMin,
            BigDecimal eviMax,
            BigDecimal suggestedFCover,
            String advisoryNote,
            int sampleCount
    ) {}
}
