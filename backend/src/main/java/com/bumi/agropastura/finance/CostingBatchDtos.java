package com.bumi.agropastura.finance;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** DTOs for manager-only costing.batch@1 unit cost, break-even floor price, and margin analysis (Slice 5B). */
public final class CostingBatchDtos {

    private CostingBatchDtos() {}

    public record CostingBatchAnalysisDto(
            String subjectType,
            UUID subjectId,
            LocalDate from,
            LocalDate to,
            UUID runId,
            BigDecimal stockCost,
            BigDecimal laborCost,
            BigDecimal equipmentCost,
            BigDecimal internalTransfersCost,
            BigDecimal coldStorageCost,
            BigDecimal directExpensesCost,
            BigDecimal overheadCost,
            BigDecimal totalCost,
            BigDecimal outputKg,
            BigDecimal unitCostPerKg,
            BigDecimal breakevenPricePerKg,
            BigDecimal primaryRevenue,
            BigDecimal byProductRevenue,
            BigDecimal marginAmount,
            BigDecimal marginPct,
            String currency,
            List<String> flags,
            boolean incomplete,
            List<String> missing,
            boolean placeholder,
            String allocationBasis,
            Boolean isEstimated,
            List<SharedSpaceCostDtos.SharedSpaceSplitDto> sharedSpaceSplits) {}
}
