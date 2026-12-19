package com.bumi.agropastura.simulator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CsvReplayTest {

    @Test
    void readsSample_emptyValueIsNull_deliverAtIsTs() throws Exception {
        List<SimReading> rows = CsvReplay.read(Path.of(getClass().getResource("/sim/replay_sample.csv").toURI()));
        assertEquals(10, rows.size());
        SimReading first = rows.get(0);
        assertEquals(new SimReading("SIM-SP-CORN-01", "soil_moisture_mm", Instant.parse("2026-03-01T00:00:00Z"),
                120.5, "mm", 0, Instant.parse("2026-03-01T00:00:00Z")), first);
        assertNull(rows.get(2).value());
        assertEquals(1, rows.stream().filter(r -> r.value() == null).count());
        assertEquals("°C", rows.get(5).unit());
        assertTrue(rows.stream().allMatch(r -> r.ts().equals(r.deliverAt())));
    }

    @Test
    void acceptsOffsetTimestamps_andSkipsBlankLines(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("a.csv");
        Files.writeString(f, "device_serial,channel,ts,value,unit,seq\r\n\r\nSN,c,2026-03-01T07:00:00+07:00,1.5,mm,3\r\n");
        List<SimReading> rows = CsvReplay.read(f);
        assertEquals(1, rows.size());
        assertEquals(Instant.parse("2026-03-01T00:00:00Z"), rows.get(0).ts());
        assertEquals(3, rows.get(0).seq());
    }

    @Test
    void badHeaderOrRow_isRejectedWithLineNumber(@TempDir Path dir) throws Exception {
        Path h = dir.resolve("h.csv");
        Files.writeString(h, "serial,channel,ts,value,unit,seq\n");
        assertThrows(IllegalArgumentException.class, () -> CsvReplay.read(h));

        Path r = dir.resolve("r.csv");
        Files.writeString(r, "device_serial,channel,ts,value,unit,seq\nSN,c,not-a-time,1,mm,0\n");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> CsvReplay.read(r));
        assertTrue(e.getMessage().contains("line 2"), e.getMessage());

        Path c = dir.resolve("c.csv");
        Files.writeString(c, "device_serial,channel,ts,value,unit,seq\nSN,c,2026-03-01T00:00:00Z,1,mm\n");
        assertThrows(IllegalArgumentException.class, () -> CsvReplay.read(c));
    }
}
