package com.bumi.agropastura.livestock.vaccine;

import static org.assertj.core.api.Assertions.assertThat;

import com.bumi.agropastura.livestock.vaccine.VaccineRules.Birth;
import com.bumi.agropastura.livestock.vaccine.VaccineRules.Dam;
import com.bumi.agropastura.livestock.vaccine.VaccineRules.Due;
import com.bumi.agropastura.livestock.vaccine.VaccineRules.Schedule;
import com.bumi.agropastura.livestock.vaccine.VaccineRules.Shot;
import com.bumi.agropastura.livestock.vaccine.VaccineRules.State;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VaccineRulesTest {
    private static final LocalDate TODAY = date("2027-03-01");
    private static final Schedule PMK = new Schedule("PMK", Set.of("cattle"), 90, 90, 28, 180, null);
    private static final Schedule LSD = new Schedule("LSD", Set.of("cattle"), 0, 180, null, 365, null);

    @Test
    void noShotDueAtFirstAge() {
        Due due = animal(PMK, "2026-12-01", Dam.NOT_VACCINATED);
        assertDue(due, State.DUE_SOON, "first", "2027-03-01");
    }

    @Test
    void noShotNoBirthDate() {
        Due due = animal(PMK, null, Dam.UNKNOWN);
        assertDue(due, State.UNKNOWN, "first", null);
        assertThat(due.missing()).isEqualTo("birthDate");
    }

    @Test
    void damUnknownUsesLaterAge() {
        Due due = animal(LSD, "2026-12-01", Dam.UNKNOWN);
        assertDue(due, State.UP_TO_DATE, "first", "2027-05-30");
        assertThat(due.missing()).isEqualTo("dam");
    }

    @Test
    void damNotVaccinatedUsesFirstAge() {
        Due due = animal(LSD, "2026-12-01", Dam.NOT_VACCINATED);
        assertDue(due, State.OVERDUE, "first", "2026-12-01");
    }

    @Test
    void damVaccinatedUsesDamAge() {
        Due due = animal(LSD, "2026-12-01", Dam.VACCINATED);
        assertDue(due, State.UP_TO_DATE, "first", "2027-05-30");
    }

    @Test
    void firstThenSecond() {
        Due due = shotAnimal(PMK, shot("first", "2027-02-01"));
        assertDue(due, State.DUE_SOON, "second", "2027-03-01");
    }

    @Test
    void lateSecondStaysSecond() {
        Due due = shotAnimal(PMK, shot("first", "2026-06-01"));
        assertDue(due, State.OVERDUE, "second", "2026-06-29");
    }

    @Test
    void singleDoseGoesToRepeat() {
        Due due = shotAnimal(LSD, shot("first", "2026-03-01"));
        assertDue(due, State.DUE_SOON, "repeat", "2027-03-01");
    }

    @Test
    void repeatFromLastShot() {
        Due due = shotAnimal(PMK, shot("repeat", "2026-09-02"));
        assertDue(due, State.DUE_SOON, "repeat", "2027-03-01");
    }

    @Test
    void soonEdge() {
        // 180 days on: today + 14 and today + 15
        assertDue(shotAnimal(PMK, shot("repeat", "2026-09-16")), State.DUE_SOON, "repeat", "2027-03-15");
        assertDue(shotAnimal(PMK, shot("repeat", "2026-09-17")), State.UP_TO_DATE, "repeat", "2027-03-16");
    }

    @Test
    void yesterdayIsOverdue() {
        assertDue(shotAnimal(PMK, shot("repeat", "2026-09-01")), State.OVERDUE, "repeat", "2027-02-28");
    }

    @Test
    void postponedUntilTomorrow() {
        Due due = VaccineRules.animal(LSD, date("2026-12-01"), Dam.NOT_VACCINATED, List.of(), date("2027-03-02"),
                TODAY);
        assertDue(due, State.POSTPONED, "first", "2026-12-01");
    }

    @Test
    void postponeEndsOnItsDay() {
        Due due = VaccineRules.animal(LSD, date("2026-12-01"), Dam.NOT_VACCINATED, List.of(), TODAY, TODAY);
        assertDue(due, State.OVERDUE, "first", "2026-12-01");
    }

    @Test
    void untaggedNoRound() {
        Due due = untagged(25, List.of());
        assertThat(due.state()).isEqualTo(State.UNKNOWN);
        assertThat(due.dueOn()).isNull();
        assertThat(due.missing()).isEqualTo("history");
    }

    @Test
    void untaggedFullRound() {
        Due due = untagged(25, List.of(), shot("first", "2027-02-20", 25, 25));
        assertDue(due, State.UP_TO_DATE, "second", "2027-03-20");
    }

    @Test
    void untaggedPartRound() {
        Due due = untagged(25, List.of(), shot("first", "2027-02-20", 18, 25));
        assertPartly(due, "first", 18, 25);
    }

    @Test
    void lateFirstJoins() {
        Due due = untagged(25, List.of(),
                shot("first", "2027-01-10", 18, 25),
                shot("first", "2027-02-20", 7, 25));
        assertDue(due, State.OVERDUE, "second", "2027-02-07");
        assertHeads(due, 25, 25);
    }

    @Test
    void partRepeatPastNextDate() {
        Due due = untagged(25, List.of(), shot("repeat", "2026-08-01", 18, 25));
        assertDue(due, State.OVERDUE, "repeat", "2027-01-28");
    }

    @Test
    void newbornsWait() {
        Due due = untagged(26, births("2027-02-01", 1), shot("first", "2027-02-20", 25, 25));
        assertDue(due, State.UP_TO_DATE, "second", "2027-03-20");
        assertHeads(due, 25, 25);
    }

    @Test
    void grownNewbornReopens() {
        Due due = untagged(26, births("2026-11-01", 1), shot("repeat", "2027-01-10", 25, 25));
        assertPartly(due, "repeat", 25, 26);
    }

    @Test
    void catchUpFirstJoinsRepeatRound() {
        Due due = untagged(26, births("2026-11-01", 1),
                shot("repeat", "2027-01-10", 25, 25),
                shot("first", "2027-02-20", 1, 26));
        assertDue(due, State.UP_TO_DATE, "repeat", "2027-07-09");
        assertHeads(due, 26, 26);
    }

    @Test
    void catchUpSecondChangesNothing() {
        Due due = untagged(26, births("2026-11-01", 1),
                shot("repeat", "2027-01-10", 25, 25),
                shot("first", "2027-02-20", 1, 26),
                shot("second", "2027-02-25", 1, 26));
        assertDue(due, State.UP_TO_DATE, "repeat", "2027-07-09");
        assertHeads(due, 26, 26);
    }

    @Test
    void catchUpNeverHidesOverdue() {
        Due due = untagged(26, births("2026-11-01", 1),
                shot("repeat", "2026-08-01", 25, 25),
                shot("first", "2027-02-20", 1, 26));
        assertDue(due, State.OVERDUE, "repeat", "2027-01-28");
    }

    @Test
    void wholeHerdRestart() {
        Due due = untagged(25, List.of(),
                shot("repeat", "2025-08-01", 25, 25),
                shot("first", "2027-02-20", 25, 25));
        assertDue(due, State.UP_TO_DATE, "second", "2027-03-20");
    }

    @Test
    void startedLateRoundStaysOverdue() {
        Due due = untagged(25, List.of(),
                shot("repeat", "2026-08-01", 25, 25),
                shot("repeat", "2027-02-20", 1, 25));
        assertDue(due, State.OVERDUE, "repeat", "2027-01-28");
        assertHeads(due, 1, 25);
    }

    @Test
    void skippedDoseStaysOverdue() {
        Due due = untagged(25, List.of(),
                shot("first", "2027-01-10", 25, 25),
                shot("repeat", "2027-02-20", 1, 25));
        assertDue(due, State.OVERDUE, "repeat", "2027-02-07");
        assertHeads(due, 1, 25);
    }

    @Test
    void lateRoundOnceFinishedReopensSoftly() {
        Due due = untagged(26, births("2026-11-20", 1),
                shot("repeat", "2026-06-01", 25, 25),
                shot("repeat", "2027-01-10", 25, 25));
        assertPartly(due, "repeat", 25, 26);
    }

    @Test
    void movedInHeadsReopen() {
        Due due = untagged(30, List.of(), shot("repeat", "2027-01-10", 25, 25));
        assertPartly(due, "repeat", 25, 30);
    }

    @Test
    void onlyNewborns() {
        Due due = untagged(3, births("2027-02-01", 3));
        assertDue(due, State.UP_TO_DATE, "first", "2027-05-02");
    }

    @Test
    void noHeads() {
        Due due = untagged(0, List.of());
        assertThat(due.state()).isEqualTo(State.UP_TO_DATE);
        assertThat(due.dueOn()).isNull();
    }

    private static LocalDate date(String iso) {
        return LocalDate.parse(iso);
    }

    private static Due animal(Schedule schedule, String birth, Dam dam) {
        return VaccineRules.animal(schedule, birth == null ? null : date(birth), dam, List.of(), null, TODAY);
    }

    private static Due shotAnimal(Schedule schedule, Shot shot) {
        return VaccineRules.animal(schedule, null, Dam.UNKNOWN, List.of(shot), null, TODAY);
    }

    /** All untagged cases use the PMK schedule. */
    private static Due untagged(int heads, List<Birth> births, Shot... shots) {
        return VaccineRules.untagged(PMK, heads, births, List.of(shots), null, TODAY);
    }

    private static List<Birth> births(String on, int heads) {
        return List.of(new Birth(date(on), heads));
    }

    private static Shot shot(String dose, String givenOn) {
        return shot(dose, givenOn, 1, 1);
    }

    private static Shot shot(String dose, String givenOn, int heads, int needing) {
        return new Shot(dose, date(givenOn), heads, needing);
    }

    private static void assertDue(Due due, State state, String dose, String dueOn) {
        assertThat(due.state()).isEqualTo(state);
        assertThat(due.dose()).isEqualTo(dose);
        assertThat(due.dueOn()).isEqualTo(dueOn == null ? null : date(dueOn));
    }

    private static void assertHeads(Due due, int covered, int needed) {
        assertThat(due.covered()).isEqualTo(covered);
        assertThat(due.needed()).isEqualTo(needed);
    }

    private static void assertPartly(Due due, String dose, int covered, int needed) {
        assertThat(due.state()).isEqualTo(State.PARTLY_DONE);
        assertThat(due.dose()).isEqualTo(dose);
        assertHeads(due, covered, needed);
    }
}
