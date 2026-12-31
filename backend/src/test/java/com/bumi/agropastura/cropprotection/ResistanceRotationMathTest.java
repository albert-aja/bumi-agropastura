package com.bumi.agropastura.cropprotection;

import static org.junit.jupiter.api.Assertions.*;

import com.bumi.agropastura.cropprotection.ResistanceRotationMath.RotationEvaluation;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class ResistanceRotationMathTest {

    @Test
    void normalizeAndCanonicalKey_collapseWhitespaceAndPreserveNull() {
        assertNull(ResistanceRotationMath.normalizeGroup(null));
        assertNull(ResistanceRotationMath.normalizeGroup("   "));
        assertEquals("FRAC 11", ResistanceRotationMath.normalizeGroup("  FRAC   11 "));
        assertEquals("FRAC 11", ResistanceRotationMath.canonicalKey("frac  11"));
    }

    @Test
    void evaluateConsecutive_warnsAtThreeOrMoreAndBreaksOnDifferentOrNull() {
        assertFalse(ResistanceRotationMath.evaluateConsecutive(List.of()).warned());
        assertEquals(0, ResistanceRotationMath.evaluateConsecutive(Arrays.asList(null, "IRAC 6", "IRAC 6")).consecutiveCount());

        RotationEvaluation one = ResistanceRotationMath.evaluateConsecutive(List.of("IRAC 6"));
        assertEquals(1, one.consecutiveCount());
        assertFalse(one.warned());

        RotationEvaluation two = ResistanceRotationMath.evaluateConsecutive(List.of("IRAC 6", "irac   6", "IRAC 4A"));
        assertEquals(2, two.consecutiveCount());
        assertFalse(two.warned());

        RotationEvaluation three = ResistanceRotationMath.evaluateConsecutive(List.of("IRAC 6", "irac 6", "IRAC  6"));
        assertEquals(3, three.consecutiveCount());
        assertTrue(three.warned());
        assertEquals("IRAC 6", three.modeOfActionGroup());

        RotationEvaluation four = ResistanceRotationMath.evaluateConsecutive(List.of("FRAC M03", "FRAC M03", "FRAC M03", "FRAC M03"));
        assertEquals(4, four.consecutiveCount());
        assertTrue(four.warned());

        // Null (unclassified) in the middle MUST break the streak
        RotationEvaluation brokenByNull = ResistanceRotationMath.evaluateConsecutive(
                Arrays.asList("IRAC 6", "IRAC 6", null, "IRAC 6"));
        assertEquals(2, brokenByNull.consecutiveCount());
        assertFalse(brokenByNull.warned());

        // Different group resets the streak
        RotationEvaluation brokenByDiff = ResistanceRotationMath.evaluateConsecutive(
                List.of("IRAC 6", "IRAC 4A", "IRAC 6", "IRAC 6"));
        assertEquals(1, brokenByDiff.consecutiveCount());
        assertFalse(brokenByDiff.warned());
    }

    @Test
    void evaluateUpcoming_previewsThirdApplicationAndIgnoresBlankCandidate() {
        RotationEvaluation none = ResistanceRotationMath.evaluateUpcoming("   ", List.of("FRAC 11", "FRAC 11"));
        assertNull(none.modeOfActionGroup());
        assertFalse(none.warned());

        RotationEvaluation warn = ResistanceRotationMath.evaluateUpcoming("frac 11", List.of("FRAC 11", "FRAC  11"));
        assertEquals(3, warn.consecutiveCount());
        assertTrue(warn.warned());

        RotationEvaluation safe = ResistanceRotationMath.evaluateUpcoming("FRAC M03", List.of("FRAC 11", "FRAC 11"));
        assertEquals(1, safe.consecutiveCount());
        assertFalse(safe.warned());
    }
}
