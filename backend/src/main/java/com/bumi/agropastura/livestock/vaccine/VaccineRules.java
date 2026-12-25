package com.bumi.agropastura.livestock.vaccine;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** When a tagged animal or the untagged heads of a herd are due, per disease. Dates are farm calendar days. */
public final class VaccineRules {
    public static final int SOON_DAYS = 14;

    private static final String FIRST = "first";
    private static final String SECOND = "second";
    private static final String REPEAT = "repeat";

    /** Oldest first; on one day the later dose is last. */
    private static final Comparator<Shot> BY_DATE =
            Comparator.comparing(Shot::givenOn).thenComparingInt(shot -> stage(shot.dose()));

    public enum State { OVERDUE, DUE_SOON, PARTLY_DONE, UNKNOWN, POSTPONED, UP_TO_DATE }

    public enum Dam { VACCINATED, NOT_VACCINATED, UNKNOWN }

    public record Schedule(String disease, Set<String> species, int firstAgeDays, int firstAgeDamDays,
                           Integer dose2GapDays, int repeatDays, Integer withdrawalDays) {}

    /** heads and needing are only used for untagged shots. */
    public record Shot(String dose, LocalDate givenOn, int heads, int needing) {}

    public record Birth(LocalDate on, int heads) {}

    /** missing: null, "birthDate", "dam" or "history". covered and needed: untagged rows only. */
    public record Due(State state, String dose, LocalDate dueOn, Integer covered, Integer needed, String missing) {}

    private VaccineRules() {}

    public static Due animal(Schedule s, LocalDate birth, Dam dam, List<Shot> shots, LocalDate postponedUntil,
                             LocalDate today) {
        return postpone(animalDue(s, birth, dam, shots, today), postponedUntil, today);
    }

    public static Due untagged(Schedule s, int heads, List<Birth> births, List<Shot> shots, LocalDate postponedUntil,
                               LocalDate today) {
        return postpone(untaggedDue(s, heads, births, shots, today), postponedUntil, today);
    }

    /** Heads that need the shot on that day: all of them, less those born here and still under the first age. */
    public static int needing(Schedule s, int heads, List<Birth> births, LocalDate day) {
        int young = births.stream()
                .filter(b -> day.isBefore(b.on().plusDays(s.firstAgeDays())))
                .mapToInt(Birth::heads)
                .sum();
        return Math.max(0, heads - young);
    }

    private static Due animalDue(Schedule s, LocalDate birth, Dam dam, List<Shot> shots, LocalDate today) {
        Shot last = shots.stream().max(BY_DATE).orElse(null);
        if (last != null) {
            LocalDate next = nextDate(s, last.dose(), last.givenOn());
            return new Due(stateOn(next, today), nextDose(s, last.dose()), next, null, null, null);
        }
        if (birth == null) {
            return new Due(State.UNKNOWN, FIRST, null, null, null, "birthDate");
        }
        int age = switch (dam) {
            case VACCINATED -> s.firstAgeDamDays();
            case NOT_VACCINATED -> s.firstAgeDays();
            case UNKNOWN -> Math.max(s.firstAgeDays(), s.firstAgeDamDays());
        };
        LocalDate dueOn = birth.plusDays(age);
        return new Due(stateOn(dueOn, today), FIRST, dueOn, null, null, dam == Dam.UNKNOWN ? "dam" : null);
    }

    private static Due untaggedDue(Schedule s, int heads, List<Birth> births, List<Shot> shots, LocalDate today) {
        if (heads <= 0) {
            return new Due(State.UP_TO_DATE, null, null, 0, 0, null);
        }
        int needed = needing(s, heads, births, today);
        if (needed == 0) {
            // Only newborns: due when the first of them reaches first age.
            LocalDate firstToGrow = births.stream()
                    .map(b -> b.on().plusDays(s.firstAgeDays()))
                    .filter(day -> day.isAfter(today))
                    .min(Comparator.naturalOrder())
                    .orElseThrow();
            return new Due(stateOn(firstToGrow, today), FIRST, firstToGrow, 0, 0, null);
        }
        Round round = lastRound(s, shots);
        if (round == null) {
            return new Due(State.UNKNOWN, FIRST, null, 0, needed, "history");
        }
        int covered = Math.min(round.heads, needed);
        boolean overdue = round.next.isBefore(today);
        if (!overdue && covered < needed) {
            // Starting a late round, and never finishing it, does not clear the lateness.
            if (!round.finished && round.dueSince != null && round.dueSince.isBefore(today)) {
                return new Due(State.OVERDUE, round.dose, round.dueSince, covered, needed, null);
            }
            return new Due(State.PARTLY_DONE, round.dose, today, covered, needed, null);
        }
        return new Due(stateOn(round.next, today), nextDose(s, round.dose), round.next, covered, needed, null);
    }

    /** Counts the shots into rounds and returns the last one, or null when there are no shots. */
    private static Round lastRound(Schedule s, List<Shot> shots) {
        Round round = null;
        for (Shot shot : shots.stream().sorted(BY_DATE).toList()) {
            int stage = stage(shot.dose());
            boolean open = round != null && round.heads < shot.needing();
            boolean past = round != null && !shot.givenOn().isBefore(round.next);
            if (round != null && stage < stage(round.dose) && shot.heads() < shot.needing()) {
                // Catch-up: a newborn or moved-in head. A second dose changes nothing.
                if (stage == 0) {
                    round.add(shot);
                }
            } else if (open && stage == stage(round.dose) && !(stage == 2 && past)) {
                round.add(shot);
            } else {
                round = new Round(shot.dose(), nextDate(s, shot.dose(), shot.givenOn()), dueSinceAfter(round));
                round.add(shot);
            }
        }
        return round;
    }

    /** The date a round started after this one has been owed since; an unfinished round hands on its older date. */
    private static LocalDate dueSinceAfter(Round previous) {
        if (previous == null) {
            return null;
        }
        return !previous.finished && previous.dueSince != null ? previous.dueSince : previous.next;
    }

    private static Due postpone(Due due, LocalDate postponedUntil, LocalDate today) {
        if (postponedUntil == null || !postponedUntil.isAfter(today)) {
            return due;
        }
        return new Due(State.POSTPONED, due.dose(), due.dueOn(), due.covered(), due.needed(), due.missing());
    }

    private static State stateOn(LocalDate dueOn, LocalDate today) {
        if (dueOn.isBefore(today)) {
            return State.OVERDUE;
        }
        return dueOn.isAfter(today.plusDays(SOON_DAYS)) ? State.UP_TO_DATE : State.DUE_SOON;
    }

    private static int stage(String dose) {
        return switch (dose) {
            case FIRST -> 0;
            case SECOND -> 1;
            case REPEAT -> 2;
            default -> throw new IllegalArgumentException("unknown dose: " + dose);
        };
    }

    private static boolean hasSecondDose(Schedule s, String dose) {
        return FIRST.equals(dose) && s.dose2GapDays() != null;
    }

    private static String nextDose(Schedule s, String dose) {
        return hasSecondDose(s, dose) ? SECOND : REPEAT;
    }

    private static LocalDate nextDate(Schedule s, String dose, LocalDate givenOn) {
        return givenOn.plusDays(hasSecondDose(s, dose) ? s.dose2GapDays() : s.repeatDays());
    }

    /** One pass over the untagged heads of a herd: the dose and next date come from its first shot. */
    private static final class Round {
        private final String dose;
        private final LocalDate next;
        /** The previous round's next date; null for the first round. */
        private final LocalDate dueSince;
        private int heads;
        /** True once the heads reached the number needing one of its shots. */
        private boolean finished;

        private Round(String dose, LocalDate next, LocalDate dueSince) {
            this.dose = dose;
            this.next = next;
            this.dueSince = dueSince;
        }

        private void add(Shot shot) {
            heads += shot.heads();
            finished |= heads >= shot.needing();
        }
    }
}
