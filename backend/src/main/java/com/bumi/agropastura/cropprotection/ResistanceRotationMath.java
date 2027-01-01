package com.bumi.agropastura.cropprotection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure deterministic math for consecutive mode-of-action (MoA) resistance rotation warnings.
 * Advisory only: never blocks treatments and breaks streaks immediately on unclassified (null) entries.
 */
public final class ResistanceRotationMath {

    public static final int DEFAULT_THRESHOLD = 3;
    public static final String ALERT_CODE = "RESISTANCE_ROTATION_WARNING";

    private ResistanceRotationMath() {
    }

    public record RotationEvaluation(
            String modeOfActionGroup,
            int consecutiveCount,
            boolean warned) {
    }

    /** Trims and collapses internal whitespace. Blank or null stays null. */
    public static String normalizeGroup(String raw) {
        if (raw == null) return null;
        String collapsed = raw.trim().replaceAll("\\s+", " ");
        return collapsed.isEmpty() ? null : collapsed;
    }

    /** Uppercased canonical comparison key, or null when blank. */
    public static String canonicalKey(String raw) {
        String norm = normalizeGroup(raw);
        return norm == null ? null : norm.toUpperCase(Locale.ROOT);
    }

    public static RotationEvaluation evaluateConsecutive(List<String> groupsNewestFirst) {
        return evaluateConsecutive(groupsNewestFirst, DEFAULT_THRESHOLD);
    }

    /**
     * Counts consecutive treatments from index 0 matching the newest entry's MoA group.
     * Stops immediately on null (unclassified) or a different group.
     */
    public static RotationEvaluation evaluateConsecutive(List<String> groupsNewestFirst, int threshold) {
        if (groupsNewestFirst == null || groupsNewestFirst.isEmpty()) {
            return new RotationEvaluation(null, 0, false);
        }
        String newest = normalizeGroup(groupsNewestFirst.get(0));
        if (newest == null) {
            return new RotationEvaluation(null, 0, false);
        }
        String targetKey = newest.toUpperCase(Locale.ROOT);
        int count = 0;
        for (String raw : groupsNewestFirst) {
            String key = canonicalKey(raw);
            if (key == null || !key.equals(targetKey)) {
                break;
            }
            count++;
        }
        boolean warned = count >= Math.max(1, threshold);
        return new RotationEvaluation(newest, count, warned);
    }

    /** Previews the streak if {@code candidateGroup} were applied next. */
    public static RotationEvaluation evaluateUpcoming(String candidateGroup, List<String> priorGroupsNewestFirst) {
        String norm = normalizeGroup(candidateGroup);
        if (norm == null) {
            return new RotationEvaluation(null, 0, false);
        }
        List<String> combined = new ArrayList<>((priorGroupsNewestFirst == null ? 0 : priorGroupsNewestFirst.size()) + 1);
        combined.add(norm);
        if (priorGroupsNewestFirst != null) {
            combined.addAll(priorGroupsNewestFirst);
        }
        return evaluateConsecutive(combined, DEFAULT_THRESHOLD);
    }
}
