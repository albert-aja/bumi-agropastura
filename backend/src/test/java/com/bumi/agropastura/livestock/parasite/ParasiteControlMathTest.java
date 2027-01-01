package com.bumi.agropastura.livestock.parasite;

import com.bumi.agropastura.livestock.parasite.ParasiteControlMath.IntervalEvaluation;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class ParasiteControlMathTest {

    private static final LocalDate TODAY = LocalDate.of(2027, 1, 1);

    @Test
    void unscheduledOrDisabledReturnsNullDatesAndDays() {
        IntervalEvaluation disabled = ParasiteControlMath.evaluateInterval(false, 60, 7, TODAY.minusDays(90), TODAY, null);
        assertThat(disabled.state()).isEqualTo(ParasiteControlMath.STATE_UNSCHEDULED);
        assertThat(disabled.nextDueDate()).isNull();
        assertThat(disabled.daysUntilDue()).isNull();
        assertThat(disabled.deferred()).isFalse();

        IntervalEvaluation missingInterval = ParasiteControlMath.evaluateInterval(true, null, 7, TODAY.minusDays(90), TODAY, null);
        assertThat(missingInterval.state()).isEqualTo(ParasiteControlMath.STATE_UNSCHEDULED);
        assertThat(missingInterval.nextDueDate()).isNull();
        assertThat(missingInterval.daysUntilDue()).isNull();
    }

    @Test
    void missingPriorTreatmentNeverFabricatesEpochOverdue() {
        IntervalEvaluation eval = ParasiteControlMath.evaluateInterval(true, 60, 7, null, TODAY, null);
        assertThat(eval.state()).isEqualTo(ParasiteControlMath.STATE_DUE_SOON);
        assertThat(eval.nextDueDate()).isNull();
        assertThat(eval.daysUntilDue()).isNull();
    }

    @Test
    void overdueDueSoonAndOnTrackBoundaries() {
        IntervalEvaluation overdue = ParasiteControlMath.evaluateInterval(true, 30, 7, TODAY.minusDays(31), TODAY, null);
        assertThat(overdue.state()).isEqualTo(ParasiteControlMath.STATE_OVERDUE);
        assertThat(overdue.nextDueDate()).isEqualTo(TODAY.minusDays(1));
        assertThat(overdue.daysUntilDue()).isEqualTo(-1);

        IntervalEvaluation dueToday = ParasiteControlMath.evaluateInterval(true, 30, 7, TODAY.minusDays(30), TODAY, null);
        assertThat(dueToday.state()).isEqualTo(ParasiteControlMath.STATE_DUE_SOON);
        assertThat(dueToday.daysUntilDue()).isEqualTo(0);

        IntervalEvaluation dueSoonEdge = ParasiteControlMath.evaluateInterval(true, 30, 7, TODAY.minusDays(23), TODAY, null);
        assertThat(dueSoonEdge.state()).isEqualTo(ParasiteControlMath.STATE_DUE_SOON);
        assertThat(dueSoonEdge.daysUntilDue()).isEqualTo(7);

        IntervalEvaluation onTrack = ParasiteControlMath.evaluateInterval(true, 30, 7, TODAY.minusDays(22), TODAY, null);
        assertThat(onTrack.state()).isEqualTo(ParasiteControlMath.STATE_ON_TRACK);
        assertThat(onTrack.daysUntilDue()).isEqualTo(8);
    }

    @Test
    void activeDeferSuppressesOverdueButExpiredDeferDoesNot() {
        IntervalEvaluation deferred = ParasiteControlMath.evaluateInterval(
                true, 30, 7, TODAY.minusDays(45), TODAY, TODAY);
        assertThat(deferred.state()).isEqualTo(ParasiteControlMath.STATE_DEFERRED);
        assertThat(deferred.deferred()).isTrue();

        IntervalEvaluation expired = ParasiteControlMath.evaluateInterval(
                true, 30, 7, TODAY.minusDays(45), TODAY, TODAY.minusDays(1));
        assertThat(expired.state()).isEqualTo(ParasiteControlMath.STATE_OVERDUE);
        assertThat(expired.deferred()).isFalse();
    }
}
