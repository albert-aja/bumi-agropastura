package com.bumi.agropastura.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The farm-local days a plan occupies, and the days a cancel has to recalculate. */
class PlanDaysTest {

    static final LocalDate D = LocalDate.of(2027, 1, 4);

    @Test
    void aPlanOccupiesItsDay_andTheNextOnlyWhenItRunsPastMidnight() {
        assertEquals(List.of(D), InputService.plannedDays(D, null, null));
        assertEquals(List.of(D), InputService.plannedDays(D, LocalTime.of(23, 0), new BigDecimal("60")));
        assertEquals(List.of(D, D.plusDays(1)), InputService.plannedDays(D, LocalTime.of(23, 0), new BigDecimal("61")));
    }

    @Test
    void aCancelRecalculatesPassedDaysAsToday_becauseTheModuleSkipsThePast() {
        assertEquals(List.of(D), InputService.cancelRecalcDays(List.of(D), D.minusDays(2)));
        assertEquals(List.of(D.plusDays(2)), InputService.cancelRecalcDays(List.of(D, D.plusDays(1)), D.plusDays(2)));
        assertEquals(List.of(D.plusDays(1)), InputService.cancelRecalcDays(List.of(D, D.plusDays(1)), D.plusDays(1)));
    }
}
