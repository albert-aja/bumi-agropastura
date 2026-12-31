package com.bumi.agropastura.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Read-only DTOs for F4 agronomy calculations (flora.gdd@1, flora.vpd@1, flora.disease@1, flora.yield@1). */
public final class FloraAgronomyDtos {

    private FloraAgronomyDtos() {}

    public record GddSummaryDto(UUID runId, LocalDate date, boolean skipped, boolean incomplete,
                                BigDecimal gddDay, BigDecimal gddCum, Double targetGdd,
                                BigDecimal remainingGdd, LocalDate estimatedHarvestDate,
                                List<String> flags, List<String> missing) {
        public GddSummaryDto(UUID runId, LocalDate date, boolean skipped, boolean incomplete,
                             BigDecimal gddDay, BigDecimal gddCum, Double targetGdd,
                             List<String> flags, List<String> missing) {
            this(runId, date, skipped, incomplete, gddDay, gddCum, targetGdd, null, null, flags, missing);
        }
    }

    public record VpdSummaryDto(UUID runId, LocalDate date, boolean incomplete,
                                BigDecimal esKpa, BigDecimal eaKpa, BigDecimal vpdKpa,
                                String resultQuality, List<String> flags, List<String> missing) {}

    public record DiseaseSummaryDto(UUID runId, LocalDate date, boolean skipped, boolean incomplete,
                                    String profileCode, BigDecimal riskIndex, Integer wetHours, Integer validHours,
                                    List<String> flags, List<String> missing) {}

    public record YieldSummaryDto(UUID runId, LocalDate date, boolean incomplete,
                                  BigDecimal relativeYieldRatio, BigDecimal forecastYieldKgHa,
                                  BigDecimal forecastTotalYieldKg, BigDecimal heatPenaltyFraction,
                                  List<String> flags, List<String> missing) {}

    public record ZoneAgronomyDto(UUID zoneId, UUID batchId, boolean placeholder,
                                  GddSummaryDto gdd, VpdSummaryDto vpd,
                                  DiseaseSummaryDto disease, YieldSummaryDto yield) {}
}
