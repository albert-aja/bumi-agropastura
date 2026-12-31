package com.bumi.agropastura.inventory;

import com.bumi.agropastura.milestones.MilestoneDtos.MilestoneEstimateDto;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Response DTOs for the read-only 90-day (30..180d) Pre-Season Input & Demand Forecaster (Agri-MRP Lite).
 * Unknown quantities and unlinked items remain {@code null} rather than being coerced to zero.
 */
public final class MrpForecastDtos {

    private MrpForecastDtos() {
    }

    /** Per-item or per-nutrient projected demand line. */
    public record MrpDemandLineDto(
            String category,
            UUID itemId,
            String itemName,
            String unit,
            BigDecimal projectedDemandQty,
            BigDecimal availableStockQty,
            BigDecimal heldStockQty,
            BigDecimal shortfallQty,
            Integer daysOfSupply,
            LocalDate earliestNeedDate,
            BigDecimal estimatedShortfallCost,
            String status,
            boolean isPlaceholder,
            List<String> sources) {
    }

    /** Top-level Agri-MRP Lite forecast payload. */
    public record MrpForecastDto(
            int horizonDays,
            LocalDate asOfDate,
            int totalItemsEvaluated,
            int shortfallCount,
            int unlinkedCount,
            BigDecimal estimatedTotalShortfallCost,
            List<MrpDemandLineDto> lines,
            List<MilestoneEstimateDto> milestones) {
        public MrpForecastDto(
                int horizonDays,
                LocalDate asOfDate,
                int totalItemsEvaluated,
                int shortfallCount,
                int unlinkedCount,
                BigDecimal estimatedTotalShortfallCost,
                List<MrpDemandLineDto> lines) {
            this(horizonDays, asOfDate, totalItemsEvaluated, shortfallCount, unlinkedCount,
                    estimatedTotalShortfallCost, lines, List.of());
        }
    }
}
