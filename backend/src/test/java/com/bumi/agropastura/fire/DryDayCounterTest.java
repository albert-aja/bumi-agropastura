package com.bumi.agropastura.fire;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.bumi.agropastura.fire.DryDayCounter.DryDays;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DryDayCounterTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 9, 10);

    private static LocalDate d(int day) {
        return LocalDate.of(2026, 9, day);
    }

    private static Map<LocalDate, Double> dryRun(int days) {
        Map<LocalDate, Double> rain = new HashMap<>();
        for (int i = 1; i <= days; i++) rain.put(TODAY.minusDays(i), 0.0);
        rain.put(TODAY.minusDays(days + 1), 20.0);
        return rain;
    }

    private static DryDays count(Map<LocalDate, Double> rain) {
        return DryDayCounter.count(TODAY, rain);
    }

    @Test
    void stopsAtTheFirstWetDayFromOneMillimetre() {
        assertEquals(new DryDays(3, false, "normal"),
                count(Map.of(d(9), 0.0, d(8), 0.9, d(7), 0.0, d(6), 1.0)));
        assertEquals(new DryDays(0, false, "normal"), count(Map.of(d(9), 5.0)));
    }

    @Test
    void unknownDayStopsTheCountAsAtLeast() {
        assertEquals(new DryDays(2, true, "normal"), count(Map.of(d(9), 0.0, d(8), 0.0)));
        assertEquals(new DryDays(0, true, "unknown"), count(Map.of()));
    }

    @Test
    void levelsStartAtSevenAndFourteen() {
        assertEquals("normal", count(dryRun(6)).level());
        assertEquals("watch", count(dryRun(7)).level());
        assertEquals("watch", count(dryRun(13)).level());
        assertEquals("high", count(dryRun(14)).level());
    }
}
