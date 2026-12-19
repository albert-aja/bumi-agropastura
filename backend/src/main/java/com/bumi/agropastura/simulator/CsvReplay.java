package com.bumi.agropastura.simulator;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads recorded readings for replay. UTF-8, header exactly {@code device_serial,channel,ts,value,unit,seq}, no quoting.
 * {@code ts} is ISO-8601 with an offset; an empty {@code value} is a missing reading (null, never 0); an empty
 * {@code seq} is 0. Blank lines are skipped. Each reading is delivered at its own {@code ts}.
 */
public final class CsvReplay {
    static final String HEADER = "device_serial,channel,ts,value,unit,seq";

    private CsvReplay() {
    }

    public static List<SimReading> read(Path csv) {
        List<String> lines;
        try {
            lines = Files.readAllLines(csv, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + csv, e);
        }
        if (lines.isEmpty() || !strip(lines.get(0)).equals(HEADER)) {
            throw new IllegalArgumentException(csv + ": header must be " + HEADER);
        }
        List<SimReading> out = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i).strip();
            if (line.isEmpty()) continue;
            String[] f = line.split(",", -1);
            try {
                if (f.length != 6) throw new IllegalArgumentException("expected 6 fields, got " + f.length);
                Instant ts = OffsetDateTime.parse(f[2].strip()).toInstant();
                String v = f[3].strip();
                Double value = v.isEmpty() ? null : Double.valueOf(v);
                if (value != null && !Double.isFinite(value)) throw new IllegalArgumentException("non-finite value " + v);
                String seq = f[5].strip();
                out.add(new SimReading(f[0].strip(), f[1].strip(), ts, value, f[4].strip(),
                        seq.isEmpty() ? 0 : Integer.parseInt(seq), ts));
            } catch (RuntimeException e) {
                throw new IllegalArgumentException(csv + " line " + (i + 1) + ": " + e.getMessage(), e);
            }
        }
        return out;
    }

    /** Header without a UTF-8 BOM or surrounding whitespace. */
    private static String strip(String s) {
        return (s.startsWith("\uFEFF") ? s.substring(1) : s).strip();
    }
}
