package com.bumi.agropastura.livestock.vaccine;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** When a tagged animal or the untagged heads of a herd are due, per disease. Dates are farm calendar days. */
public final class VaccineRules {
    public static final int SOON_DAYS = 14;

    /** Resolves vaccine_due_soon_days from livestock.calendar config, falling back to SOON_DAYS (14). */
    public static int effectiveSoonDays(org.springframework.jdbc.core.JdbcTemplate jdbc, java.util.UUID farmId, LocalDate day) {
        var raw = com.bumi.agropastura.settings.RuntimeCalcConfig
                .forFarm(jdbc, "livestock.calendar", day, farmId).orElse(null);
        return com.bumi.agropastura.settings.RuntimeCalcConfig.parseLivestockCalendar(raw).vaccineDueSoonDays();
    }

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

    /** heads and herdHeads (all untagged heads in the herd that day) are only used for untagged shots. */
    public record Shot(String dose, LocalDate givenOn, int heads, int herdHeads) {}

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
        return summarize(groupsOn(s, heads, births, shots, today), heads, today);
    }

    /** Replays the shots over the herd's untagged heads and returns the groups as they stand today. */
    private static List<Group> groupsOn(Schedule s, int heads, List<Birth> births, List<Shot> shots,
                                        LocalDate today) {
        List<Group> groups = new ArrayList<>();
        LocalDate matchedOn = LocalDate.MIN;
        for (Shot shot : shots.stream().sorted(BY_DATE).toList()) {
            matchToHerd(groups, s, shot.herdHeads(), births, matchedOn, shot.givenOn());
            recordShot(groups, s, shot);
            matchedOn = shot.givenOn();
        }
        matchToHerd(groups, s, heads, births, matchedOn, today);
        return groups;
    }

    /** Makes the groups add up to the real head count on that day. after: the day they were last matched. */
    private static void matchToHerd(List<Group> groups, Schedule s, int heads, List<Birth> births,
                                    LocalDate after, LocalDate day) {
        int counted = total(groups);
        if (counted > heads) {
            removeLeavers(groups, counted - heads);
        } else {
            addNewcomers(groups, s, heads - counted, births, after, day);
        }
        groups.removeIf(group -> group.heads <= 0);
    }

    /** Which heads left is not known, so they come off the latest dates first and late heads stay. */
    private static void removeLeavers(List<Group> groups, int leavers) {
        Comparator<Group> latestDateFirst =
                Comparator.comparing(group -> group.dueOn, Comparator.nullsLast(Comparator.reverseOrder()));
        for (Group group : groups.stream().sorted(latestDateFirst).toList()) {
            leavers -= group.take(leavers);
        }
    }

    /** New heads are the births since the last match, newest first; the rest have no known history. */
    private static void addNewcomers(List<Group> groups, Schedule s, int newcomers, List<Birth> births,
                                     LocalDate after, LocalDate day) {
        int age = Math.max(s.firstAgeDays(), s.firstAgeDamDays());
        List<Birth> since = births.stream()
                .filter(birth -> birth.on().isAfter(after) && !birth.on().isAfter(day))
                .sorted(Comparator.comparing(Birth::on).thenComparingInt(Birth::heads).reversed())
                .toList();
        for (Birth birth : since) {
            int born = Math.min(birth.heads(), newcomers);
            if (born > 0) {
                groups.add(new Group(FIRST, birth.on().plusDays(age), born));
                newcomers -= born;
            }
        }
        if (newcomers > 0) {
            groups.add(new Group(null, null, newcomers));
        }
    }

    /** Moves the shot heads into a new group with the next dose and date. */
    private static void recordShot(List<Group> groups, Schedule s, Shot shot) {
        int left = shot.heads();
        for (Group group : groups.stream().sorted(takingOrder(shot)).toList()) {
            left -= group.take(left);
        }
        groups.removeIf(group -> group.heads <= 0);
        groups.add(new Group(nextDose(s, shot.dose()), nextDate(s, shot.dose(), shot.givenOn()),
                shot.heads() - left));
    }

    /** Heads whose turn it is, then unknown history, then the rest; earliest date first in each. */
    private static Comparator<Group> takingOrder(Shot shot) {
        LocalDate turnBy = shot.givenOn().plusDays(SOON_DAYS);
        return Comparator.<Group>comparingInt(group -> {
            if (group.isUnknown()) {
                return 1;
            }
            if (group.dose.equals(shot.dose())) {
                return group.dueOn.isAfter(turnBy) ? 2 : 0;
            }
            return 3;
        }).thenComparing(group -> group.dueOn, Comparator.nullsFirst(Comparator.naturalOrder()));
    }

    /** The row shows the most urgent group. */
    private static Due summarize(List<Group> groups, int heads, LocalDate today) {
        if (heads <= 0) {
            return new Due(State.UP_TO_DATE, null, null, 0, 0, null);
        }
        List<Group> late = groups.stream()
                .filter(group -> !group.isUnknown() && group.dueOn.isBefore(today))
                .toList();
        int unknown = total(groups.stream().filter(Group::isUnknown).toList());
        int young = total(groups.stream()
                .filter(group -> FIRST.equals(group.dose) && group.dueOn.isAfter(today))
                .toList());
        int needed = heads - young;
        int covered = needed - total(late) - unknown;

        if (!late.isEmpty()) {
            Group oldest = late.stream()
                    .min(Comparator.<Group, LocalDate>comparing(group -> group.dueOn)
                            .thenComparing(group -> group.heads, Comparator.reverseOrder()))
                    .orElseThrow();
            return new Due(State.OVERDUE, oldest.dose, oldest.dueOn, covered, needed, null);
        }
        if (unknown > 0) {
            return unknown == needed
                    ? new Due(State.UNKNOWN, FIRST, null, covered, needed, "history")
                    : new Due(State.PARTLY_DONE, FIRST, null, covered, needed, null);
        }
        Group next = groups.stream().min(Comparator.comparing(group -> group.dueOn)).orElseThrow();
        return new Due(stateOn(next.dueOn, today), next.dose, next.dueOn, covered, needed, null);
    }

    private static int total(List<Group> groups) {
        return groups.stream().mapToInt(group -> group.heads).sum();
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

    /** Untagged heads that share a next dose and date; both are null when their history is unknown. */
    private static final class Group {
        private final String dose;
        private final LocalDate dueOn;
        private int heads;

        private Group(String dose, LocalDate dueOn, int heads) {
            this.dose = dose;
            this.dueOn = dueOn;
            this.heads = heads;
        }

        private boolean isUnknown() {
            return dose == null;
        }

        /** Removes up to that many heads and returns how many went. */
        private int take(int wanted) {
            int taken = Math.min(wanted, heads);
            heads -= taken;
            return taken;
        }
    }
}
