package com.bumi.agropastura.iot.ingest;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class IngestUnitNormalizationTest {

    // U+00C5 (composed) versus 'A' + U+030A combining ring (decomposed)
    private static final String COMPOSED = "\u00C5";
    private static final String DECOMPOSED = "A\u030A";

    private static String reason(String channelUnit, String readingUnit) {
        IngestReading r = new IngestReading("SN", "c", OffsetDateTime.parse("2026-03-01T00:00:00Z"),
                BigDecimal.ONE, readingUnit, 0);
        return IngestService.missingReason(r, Map.of("unit", channelUnit), Instant.parse("2026-03-02T00:00:00Z"));
    }

    @Test
    void composedAndDecomposedUnitsMatch_bothWays() {
        assertNotEquals(COMPOSED, DECOMPOSED);
        assertEquals(COMPOSED, Normalizer.normalize(DECOMPOSED, Normalizer.Form.NFC));
        assertNull(reason(COMPOSED, DECOMPOSED));
        assertNull(reason(DECOMPOSED, COMPOSED));
    }

    @Test
    void differentOrMissingUnitsStillMismatch() {
        assertEquals("unit_mismatch", reason(COMPOSED, "A"));
        assertEquals("unit_mismatch", reason(COMPOSED, null));
    }
}
