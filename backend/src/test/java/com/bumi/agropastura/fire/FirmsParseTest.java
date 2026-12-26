package com.bumi.agropastura.fire;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FirmsParseTest {

    private static final String SRC = "VIIRS_SNPP_NRT";

    @Test
    void readsColumnsByNameInAnyOrder() {
        List<FirmsClient.Detection> out = FirmsClient.parse(SRC, """
                frp,confidence,acq_time,acq_date,longitude,latitude,satellite
                4.5,h,1342,2026-09-09,102.12345,1.54321,N
                """);
        assertEquals(1, out.size());
        FirmsClient.Detection d = out.get(0);
        assertEquals(1.54321, d.lat());
        assertEquals(102.12345, d.lon());
        assertEquals(OffsetDateTime.parse("2026-09-09T13:42Z"), d.acquiredAt());
        assertEquals("high", d.confidence());
        assertEquals(4.5, d.frp());
        assertEquals(SRC, d.source());
    }

    @Test
    void shortTimeIsMinutesAfterMidnightUtc() {
        FirmsClient.Detection d = FirmsClient.parse(SRC, """
                latitude,longitude,acq_date,acq_time,confidence,frp
                1.5,102.1,2026-09-09,45,n,
                """).get(0);
        assertEquals(OffsetDateTime.parse("2026-09-09T00:45Z"), d.acquiredAt());
        assertNull(d.frp());
    }

    @Test
    void mapsConfidenceLetters() {
        List<FirmsClient.Detection> out = FirmsClient.parse(SRC, """
                latitude,longitude,acq_date,acq_time,confidence
                1.5,102.1,2026-09-09,100,l
                1.5,102.1,2026-09-09,100,n
                1.5,102.1,2026-09-09,100,h
                """);
        assertEquals(List.of("low", "nominal", "high"),
                out.stream().map(FirmsClient.Detection::confidence).toList());
    }

    @Test
    void headerOnlyIsNoDetections() {
        assertTrue(FirmsClient.parse(SRC, "latitude,longitude,acq_date,acq_time,confidence,frp\n").isEmpty());
    }

    @Test
    void plainTextErrorIsNeverNoHotSpots() {
        assertThrows(IllegalStateException.class, () -> FirmsClient.parse(SRC, "Invalid MAP_KEY."));
    }

    @Test
    void shortRowThrows() {
        assertThrows(IllegalStateException.class, () -> FirmsClient.parse(SRC, """
                latitude,longitude,acq_date,acq_time,confidence,frp
                1.5,102.1,2026-09-09
                """));
    }
}
