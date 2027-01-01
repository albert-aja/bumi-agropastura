package com.bumi.agropastura.livestock.parasite;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Pure deterministic date math for Livestock Parasite Control V1.
 * Preserves zero-vs-missing semantics: unscheduled herds or missing treatment history
 * never fabricate 0 or epoch-overdue dates.
 */
public final class ParasiteControlMath {

    public static final int DEFAULT_DUE_SOON_DAYS = 7;

    public static final String STATE_OVERDUE = "OVERDUE";
    public static final String STATE_DUE_SOON = "DUE_SOON";
    public static final String STATE_FOLLOW_UP_DUE = "FOLLOW_UP_DUE";
    public static final String STATE_ON_TRACK = "ON_TRACK";
    public static final String STATE_UNSCHEDULED = "UNSCHEDULED";
    public static final String STATE_DEFERRED = "DEFERRED";

    public static final String TYPE_INTERVAL = "INTERVAL";
    public static final String TYPE_FOLLOW_UP = "FOLLOW_UP";

    public static final String ALERT_CODE = "PARASITE_CONTROL_DUE";

    private ParasiteControlMath() {
    }

    public record IntervalEvaluation(
            String state,
            LocalDate nextDueDate,
            Integer daysUntilDue,
            boolean deferred) {
    }

    public static IntervalEvaluation evaluateInterval(
            boolean enabled,
            Integer intervalDays,
            int dueSoonDays,
            LocalDate lastTreatmentDate,
            LocalDate today,
            LocalDate activeDeferUntil) {
        if (!enabled || intervalDays == null || intervalDays <= 0) {
            return new IntervalEvaluation(STATE_UNSCHEDULED, null, null, false);
        }
        LocalDate nextDue = lastTreatmentDate == null ? null : lastTreatmentDate.plusDays(intervalDays);
        Integer daysUntil = (nextDue == null || today == null)
                ? null
                : (int) ChronoUnit.DAYS.between(today, nextDue);

        if (activeDeferUntil != null && today != null && !activeDeferUntil.isBefore(today)) {
            return new IntervalEvaluation(STATE_DEFERRED, nextDue, daysUntil, true);
        }
        if (nextDue == null) {
            // Schedule is active but no prior treatment has been logged: surface as DUE_SOON without fake date/days.
            return new IntervalEvaluation(STATE_DUE_SOON, null, null, false);
        }
        if (daysUntil < 0) {
            return new IntervalEvaluation(STATE_OVERDUE, nextDue, daysUntil, false);
        }
        if (daysUntil <= dueSoonDays) {
            return new IntervalEvaluation(STATE_DUE_SOON, nextDue, daysUntil, false);
        }
        return new IntervalEvaluation(STATE_ON_TRACK, nextDue, daysUntil, false);
    }

    public static String intervalCueKey(java.util.UUID farmId, java.util.UUID groupId) {
        return farmId + ":" + ALERT_CODE + ":" + groupId;
    }

    public static String followUpCueKey(java.util.UUID farmId, java.util.UUID visitId) {
        return farmId + ":VET_FOLLOW_UP_DUE:" + visitId;
    }
}
