package com.bumi.agropastura.simulator.farm;

import org.junit.jupiter.api.Test;

import java.time.*;

import static org.junit.jupiter.api.Assertions.*;

class WorldTest {
    static final ZoneId ZONE = ZoneId.of("Asia/Jakarta");
    static final LocalDate DAY = LocalDate.of(2026, 3, 1);

    static Instant at(int hour, int minute) {
        return DAY.atTime(hour, minute).atZone(ZONE).toInstant();
    }

    @Test
    void deterministic() {
        World a = new World(1, ZONE, 0.5), b = new World(1, ZONE, 0.5);
        var late = a.weather(at(17, 0));
        var early = a.weather(at(3, 0));
        assertEquals(early, b.weather(at(3, 0)));
        assertEquals(late, b.weather(at(17, 0)));
    }

    @Test
    void solarZeroAtNight() {
        World w = new World(1, ZONE, 0);
        assertEquals(0, w.weather(at(2, 0)).solarWm2());
        assertTrue(w.weather(at(12, 0)).solarWm2() > 500);
    }

    @Test
    void rainRaisesHumidity() {
        World w = new World(1, ZONE, 1.0);
        double wet = 0, dry = 0;
        int nWet = 0, nDry = 0;
        for (int i = 0; i < 30 * 288; i++) {
            var x = w.weather(at(0, 0).plusSeconds(300L * i));
            if (x.rainMm() > 0) { wet += x.rhPct(); nWet++; } else { dry += x.rhPct(); nDry++; }
        }
        assertTrue(nWet > 0 && nDry > 0);
        assertTrue(wet / nWet > dry / nDry);
    }

    @Test
    void noRainWhenProbabilityZero() {
        World w = new World(1, ZONE, 0);
        for (int i = 0; i < 10 * 288; i++) assertEquals(0, w.weather(at(0, 0).plusSeconds(300L * i)).rainMm());
    }

    @Test
    void pumpFollowsSchedule() {
        World w = new World(1, ZONE, 0);
        assertTrue(w.pumpOn(at(6, 30)));
        assertFalse(w.pumpOn(at(12, 0)));
        assertTrue(w.pumpOn(at(17, 30)));
        assertFalse(w.pumpOn(at(17, 50)));
    }
}
