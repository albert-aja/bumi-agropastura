package com.bumi.agropastura.fire;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** NASA FIRMS near-real-time satellite detections. */
public interface FirmsClient {

    record Detection(String source, OffsetDateTime acquiredAt, double lat, double lon,
                     String confidence /* low | nominal | high */, Double frp) {
    }

    boolean configured();

    /** bbox is west, south, east, north. */
    List<Detection> area(String source, double[] bbox, int days);

    /**
     * Reads columns by header name. Anything that is not the expected CSV (FIRMS reports some errors as plain
     * text with status 200) throws, so it is never mistaken for "no hot spots".
     */
    static List<Detection> parse(String source, String csv) {
        String[] lines = csv.strip().split("\\R");
        List<String> header = Arrays.asList(lines[0].split(","));
        int lat = header.indexOf("latitude"), lon = header.indexOf("longitude"), date = header.indexOf("acq_date"),
                time = header.indexOf("acq_time"), conf = header.indexOf("confidence"), frp = header.indexOf("frp");
        if (lat < 0 || lon < 0 || date < 0 || time < 0 || conf < 0) {
            throw new IllegalStateException("FIRMS: unexpected answer");
        }
        List<Detection> out = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) try {
            String[] c = lines[i].split(",", -1);
            if (c.length < header.size()) throw new IllegalStateException("FIRMS: short row");
            int hhmm = Integer.parseInt(c[time].trim()); // UTC; leading zeros may be dropped
            OffsetDateTime at = OffsetDateTime.of(LocalDate.parse(c[date].trim()),
                    LocalTime.of(hhmm / 100, hhmm % 100), ZoneOffset.UTC);
            String confidence = switch (c[conf].trim().toLowerCase()) {
                case "l", "low" -> "low";
                case "h", "high" -> "high";
                default -> "nominal";
            };
            out.add(new Detection(source, at, Double.parseDouble(c[lat]), Double.parseDouble(c[lon]), confidence,
                    frp < 0 || c[frp].isBlank() ? null : Double.valueOf(c[frp])));
        } catch (java.time.DateTimeException | NumberFormatException e) {
            throw new IllegalStateException("FIRMS: unreadable row");
        }
        return out;
    }
}
