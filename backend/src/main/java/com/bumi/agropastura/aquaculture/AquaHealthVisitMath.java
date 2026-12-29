package com.bumi.agropastura.aquaculture;

import java.time.LocalDate;

/** Pure withdrawal-lock math for aquaculture health visits. Zero DB or clock dependency. */
public final class AquaHealthVisitMath {

    private AquaHealthVisitMath() {
    }

    /**
     * Returns the first harvest-eligible date ({@code visitedDate + withdrawalDays}) when
     * {@code withdrawalDays > 0}; otherwise {@code null}.
     */
    public static LocalDate withdrawalUntil(LocalDate visitedDate, Integer withdrawalDays) {
        if (visitedDate == null || withdrawalDays == null || withdrawalDays <= 0) {
            return null;
        }
        return visitedDate.plusDays(withdrawalDays);
    }

    /**
     * A visit on day {@code D} with {@code N > 0} withdrawal days holds harvest on
     * {@code D <= harvestDate < D + N}.
     */
    public static boolean isWithdrawalActive(LocalDate harvestDate, LocalDate visitedDate, Integer withdrawalDays) {
        LocalDate until = withdrawalUntil(visitedDate, withdrawalDays);
        if (until == null || harvestDate == null) {
            return false;
        }
        return !harvestDate.isBefore(visitedDate) && harvestDate.isBefore(until);
    }

    /** Picks the later of an existing withdrawal hold date and a new visit's hold date. */
    public static LocalDate latestWithdrawalUntil(LocalDate existingUntil, LocalDate visitedDate, Integer withdrawalDays) {
        LocalDate candidate = withdrawalUntil(visitedDate, withdrawalDays);
        if (existingUntil == null) {
            return candidate;
        }
        if (candidate == null) {
            return existingUntil;
        }
        return candidate.isAfter(existingUntil) ? candidate : existingUntil;
    }
}
