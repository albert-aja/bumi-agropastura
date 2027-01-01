package com.bumi.agropastura.inventory;

import com.bumi.agropastura.milestones.MilestoneDtos.MilestoneEstimateDto;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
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
            List<String> sources,
            String nutrientCode,
            BigDecimal sackWeightKg,
            BigDecimal projectedSacks,
            BigDecimal availableSacks,
            BigDecimal shortfallSacks) {
        public MrpDemandLineDto(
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
            this(category, itemId, itemName, unit, projectedDemandQty, availableStockQty, heldStockQty,
                    shortfallQty, daysOfSupply, earliestNeedDate, estimatedShortfallCost, status, isPlaceholder,
                    sources, null, null, null, null, null);
        }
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

    /** Preferred fertilizer stock-item mapping for a single nutrient (N, P, or K). */
    public record NutrientItemMappingDto(
            String nutrientCode,
            UUID invItemId,
            String itemCode,
            String itemName,
            String uomCode,
            BigDecimal nutrientPct,
            String pkUnit,
            BigDecimal sackWeightKg,
            Instant updatedAt) {
    }

    /** Request body to set or update a preferred fertilizer mapping. */
    public record NutrientItemMappingRequest(
            @NotNull UUID invItemId,
            @DecimalMin(value = "0", inclusive = false) BigDecimal sackWeightKg) {
    }

    /** Inventory item eligible for N/P/K nutrient mapping (has at least one positive recorded percentage). */
    public record EligibleNutrientItemDto(
            UUID id,
            String code,
            String name,
            String uomCode,
            BigDecimal nPct,
            BigDecimal pPct,
            BigDecimal kPct,
            String pkUnit) {
    }

    /** Full mapping view returned by GET/PUT/DELETE nutrient-item-mappings. */
    public record NutrientItemMappingsResponseDto(
            List<NutrientItemMappingDto> mappings,
            List<EligibleNutrientItemDto> eligibleItems) {
    }
}
