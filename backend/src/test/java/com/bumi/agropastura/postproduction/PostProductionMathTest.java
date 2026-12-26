package com.bumi.agropastura.postproduction;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/** Pure offline unit tests for H4 mass balance, grading balance, and advisory sensor alerts. */
class PostProductionMathTest {

    @Test
    void massBalanceAcceptsExactAndTinyTolerance() {
        assertDoesNotThrow(() -> PostProductionService.validateMassBalance(
                new BigDecimal("1000.000"), new BigDecimal("820.500"), new BigDecimal("179.500")));
        assertDoesNotThrow(() -> PostProductionService.validateMassBalance(
                new BigDecimal("1000.000"), new BigDecimal("820.500"), new BigDecimal("179.501")));
    }

    @Test
    void massBalanceRejectsMismatch() {
        assertThrows(IllegalArgumentException.class, () -> PostProductionService.validateMassBalance(
                new BigDecimal("1000.000"), new BigDecimal("800.000"), new BigDecimal("150.000")));
        assertThrows(IllegalArgumentException.class, () -> PostProductionService.validateMassBalance(
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> PostProductionService.validateGradingBalance(
                new BigDecimal("500.0"), new BigDecimal("400.0"), new BigDecimal("50.0")));
    }

    @Test
    void sensorAlertsFlagOutOfRangeOnly() {
        assertFalse(PostProductionService.isSensorAlert(
                new BigDecimal("4.0"), new BigDecimal("70"), new BigDecimal("2.0"), new BigDecimal("6.0"), new BigDecimal("85")));
        assertTrue(PostProductionService.isSensorAlert(
                new BigDecimal("9.5"), new BigDecimal("70"), new BigDecimal("2.0"), new BigDecimal("6.0"), new BigDecimal("85")));
        assertTrue(PostProductionService.isSensorAlert(
                new BigDecimal("4.0"), new BigDecimal("92"), new BigDecimal("2.0"), new BigDecimal("6.0"), new BigDecimal("85")));
        assertFalse(PostProductionService.isSensorAlert(null, null, new BigDecimal("2.0"), new BigDecimal("6.0"), new BigDecimal("85")));
    }
}
