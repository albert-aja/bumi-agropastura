package com.bumi.agropastura.livestock.parasite;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Pure deterministic date math for Livestock Parasite Control V1 & V2.
 * Preserves zero-vs-missing semantics: unscheduled herds or missing treatment/move history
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
    public static final String TYPE_PADDOCK_MOVE = "PADDOCK_MOVE";
    public static final String TYPE_SEASONAL = "SEASONAL";

    public static final String ALERT_CODE = "PARASITE_CONTROL_DUE";

    private ParasiteControlMath() {
    }

    public record IntervalEvaluation(
            String state,
            LocalDate nextDueDate,
            Integer daysUntilDue,
            boolean deferred) {
    }

    public record SeasonalEvaluation(
            String state,
            LocalDate windowStart,
            LocalDate windowEnd,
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

    /**
     * Evaluates a post-paddock-move cue. If the herd has never entered a paddock ({@code movedOn == null}),
     * returns {@code UNSCHEDULED} with null dates/days (never 0 or epoch-overdue).
     */
    public static IntervalEvaluation evaluatePaddockMove(
            boolean enabled,
            Integer offsetDays,
            int dueSoonDays,
            LocalDate movedOn,
            LocalDate lastTreatmentDate,
            LocalDate today,
            LocalDate activeDeferUntil) {
        if (!enabled || offsetDays == null || offsetDays < 0 || movedOn == null) {
            return new IntervalEvaluation(STATE_UNSCHEDULED, null, null, false);
        }
        LocalDate due = movedOn.plusDays(offsetDays);
        Integer daysUntil = today == null ? null : (int) ChronoUnit.DAYS.between(today, due);

        if (lastTreatmentDate != null && !lastTreatmentDate.isBefore(movedOn)) {
            return new IntervalEvaluation(STATE_ON_TRACK, due, daysUntil, false);
        }
        if (activeDeferUntil != null && today != null && !activeDeferUntil.isBefore(today)) {
            return new IntervalEvaluation(STATE_DEFERRED, due, daysUntil, true);
        }
        if (daysUntil == null) {
            return new IntervalEvaluation(STATE_DUE_SOON, due, null, false);
        }
        if (daysUntil < 0) {
            return new IntervalEvaluation(STATE_OVERDUE, due, daysUntil, false);
        }
        if (daysUntil <= dueSoonDays) {
            return new IntervalEvaluation(STATE_DUE_SOON, due, daysUntil, false);
        }
        return new IntervalEvaluation(STATE_ON_TRACK, due, daysUntil, false);
    }

    /**
     * Evaluates a farm-timezone seasonal calendar window, including wrap-around seasons
     * (e.g. Nov 1 to Mar 31). Leap-day Feb 29 clamps to Feb 28 on non-leap years.
     */
    public static SeasonalEvaluation evaluateSeasonal(
            boolean enabled,
            Integer startMonth,
            Integer startDay,
            Integer endMonth,
            Integer endDay,
            int dueSoonDays,
            LocalDate lastTreatmentDate,
            LocalDate today,
            LocalDate activeDeferUntil) {
        if (!enabled || startMonth == null || startDay == null || endMonth == null || endDay == null || today == null) {
            return new SeasonalEvaluation(STATE_UNSCHEDULED, null, null, null, null, false);
        }
        int year = today.getYear();
        LocalDate thisStart = safeDate(year, startMonth, startDay);
        LocalDate thisEnd = safeDate(year, endMonth, endDay);
        boolean wrapsYear = thisEnd.isBefore(thisStart);

        LocalDate windowStart;
        LocalDate windowEnd;
        boolean inside;

        if (!wrapsYear) {
            if (!today.isBefore(thisStart) && !today.isAfter(thisEnd)) {
                windowStart = thisStart;
                windowEnd = thisEnd;
                inside = true;
            } else if (today.isBefore(thisStart)) {
                windowStart = thisStart;
                windowEnd = thisEnd;
                inside = false;
            } else {
                windowStart = safeDate(year + 1, startMonth, startDay);
                windowEnd = safeDate(year + 1, endMonth, endDay);
                inside = false;
            }
        } else {
            // Wrap-around season, e.g., Nov 1 -> Mar 31
            if (!today.isAfter(thisEnd)) {
                windowStart = safeDate(year - 1, startMonth, startDay);
                windowEnd = thisEnd;
                inside = true;
            } else if (!today.isBefore(thisStart)) {
                windowStart = thisStart;
                windowEnd = safeDate(year + 1, endMonth, endDay);
                inside = true;
            } else {
                windowStart = thisStart;
                windowEnd = safeDate(year + 1, endMonth, endDay);
                inside = false;
            }
        }

        if (inside) {
            boolean treatedInWindow = lastTreatmentDate != null
                    && !lastTreatmentDate.isBefore(windowStart)
                    && !lastTreatmentDate.isAfter(windowEnd);
            int daysUntilEnd = (int) ChronoUnit.DAYS.between(today, windowEnd);
            if (treatedInWindow) {
                return new SeasonalEvaluation(STATE_ON_TRACK, windowStart, windowEnd, windowEnd, daysUntilEnd, false);
            }
            if (activeDeferUntil != null && !activeDeferUntil.isBefore(today)) {
                return new SeasonalEvaluation(STATE_DEFERRED, windowStart, windowEnd, windowEnd, daysUntilEnd, true);
            }
            return new SeasonalEvaluation(STATE_DUE_SOON, windowStart, windowEnd, windowEnd, daysUntilEnd, false);
        }

        int daysUntilStart = (int) ChronoUnit.DAYS.between(today, windowStart);
        if (activeDeferUntil != null && !activeDeferUntil.isBefore(today)) {
            return new SeasonalEvaluation(STATE_DEFERRED, windowStart, windowEnd, windowStart, daysUntilStart, true);
        }
        String state = daysUntilStart <= dueSoonDays ? STATE_DUE_SOON : STATE_ON_TRACK;
        return new SeasonalEvaluation(state, windowStart, windowEnd, windowStart, daysUntilStart, false);
    }

    private static LocalDate safeDate(int year, int month, int day) {
        YearMonth ym = YearMonth.of(year, month);
        return ym.atDay(Math.min(day, ym.lengthOfMonth()));
    }

    public static String intervalCueKey(UUID farmId, UUID groupId) {
        return farmId + ":" + ALERT_CODE + ":" + groupId;
    }

    public static String paddockMoveCueKey(UUID farmId, UUID groupId, UUID grazingId) {
        return farmId + ":" + ALERT_CODE + ":" + groupId + ":move:" + (grazingId == null ? "none" : grazingId);
    }

    public static String seasonalCueKey(UUID farmId, UUID groupId, LocalDate windowStart) {
        return farmId + ":" + ALERT_CODE + ":" + groupId + ":season:"
                + (windowStart == null ? "none" : windowStart.getYear());
    }

    public static String followUpCueKey(UUID farmId, UUID visitId) {
        return farmId + ":VET_FOLLOW_UP_DUE:" + visitId;
    }
}
