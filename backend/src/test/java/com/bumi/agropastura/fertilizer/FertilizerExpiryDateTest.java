package com.bumi.agropastura.fertilizer;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class FertilizerExpiryDateTest {

    static final Instant EVENING_UTC = Instant.parse("2026-12-28T20:00:00Z");

    @Test
    void todayIsTheFarmsDay() {
        assertEquals(LocalDate.of(2026, 12, 29), FertilizerExpiryAlerts.farmDate(EVENING_UTC, "Asia/Jakarta"));
        assertEquals(LocalDate.of(2026, 12, 28), FertilizerExpiryAlerts.farmDate(EVENING_UTC, "UTC"));
    }

    @Test
    void anUnusableTimezoneIsSkipped() {
        assertNull(FertilizerExpiryAlerts.farmDate(EVENING_UTC, "Mars/Olympus"));
        assertNull(FertilizerExpiryAlerts.farmDate(EVENING_UTC, ""));
        assertNull(FertilizerExpiryAlerts.farmDate(EVENING_UTC, null));
    }
}
