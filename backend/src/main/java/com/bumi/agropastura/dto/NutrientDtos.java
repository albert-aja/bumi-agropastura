package com.bumi.agropastura.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class NutrientDtos {

    private NutrientDtos() {}

    /**
     * The latest accepted flora.npk@1 day. Before the first one {@code date}, {@code runId} and every number are null.
     * {@code nOrgCloseKgHa} null: unknown. {@code nLeachedKgHa} null: no drainage for that day.
     * {@code activeFlags}: codes of the zone's live flora.npk alerts.
     */
    public record NutrientBalanceDto(UUID zoneId, LocalDate date, UUID runId,
                                     Double nCloseKgHa, Double pCloseKgHa, Double kCloseKgHa, Double nOrgCloseKgHa,
                                     Double actualUptakeNKgHa, Double actualUptakePKgHa, Double actualUptakeKKgHa,
                                     Double shortfallNKgHa, Double shortfallPKgHa, Double shortfallKKgHa,
                                     Double nLeachedKgHa,
                                     Double creditNKgHa, Double creditPKgHa, Double creditKKgHa,
                                     Double appliedNKgHa, Double appliedPKgHa, Double appliedKKgHa,
                                     List<String> activeFlags) {}
}
