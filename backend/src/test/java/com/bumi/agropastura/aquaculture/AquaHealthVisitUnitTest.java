package com.bumi.agropastura.aquaculture;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class AquaHealthVisitUnitTest {

    private static final LocalDate VISIT = LocalDate.of(2026, 12, 10);

    @Test
    void withdrawalActive_coversVisitDayThroughDayBeforeRelease() {
        assertTrue(AquaHealthVisitMath.isWithdrawalActive(VISIT, VISIT, 7));
        assertTrue(AquaHealthVisitMath.isWithdrawalActive(VISIT.plusDays(6), VISIT, 7));
        assertFalse(AquaHealthVisitMath.isWithdrawalActive(VISIT.plusDays(7), VISIT, 7));
        assertFalse(AquaHealthVisitMath.isWithdrawalActive(VISIT.minusDays(1), VISIT, 7));
    }

    @Test
    void nullOrZeroWithdrawal_neverLocksHarvest() {
        assertNull(AquaHealthVisitMath.withdrawalUntil(VISIT, null));
        assertNull(AquaHealthVisitMath.withdrawalUntil(VISIT, 0));
        assertFalse(AquaHealthVisitMath.isWithdrawalActive(VISIT, VISIT, null));
        assertFalse(AquaHealthVisitMath.isWithdrawalActive(VISIT, VISIT, 0));
    }

    @Test
    void latestWithdrawalUntil_picksLaterHoldDate() {
        LocalDate existing = VISIT.plusDays(5);
        assertEquals(VISIT.plusDays(10), AquaHealthVisitMath.latestWithdrawalUntil(existing, VISIT, 10));
        assertEquals(existing, AquaHealthVisitMath.latestWithdrawalUntil(existing, VISIT, 3));
        assertEquals(existing, AquaHealthVisitMath.latestWithdrawalUntil(existing, VISIT, null));
        assertEquals(VISIT.plusDays(7), AquaHealthVisitMath.latestWithdrawalUntil(null, VISIT, 7));
    }
}
