package com.bumi.agropastura.passport;

import com.bumi.agropastura.livestock.LivestockDtos.MotherStateDto;
import com.bumi.agropastura.milestones.MilestoneDtos.MilestoneEstimateDto;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Read-only single-page Asset Passport DTOs (block, zone, animal, herd, water_unit). */
public final class PassportDtos {

    private PassportDtos() {}

    public record AssetPassportDto(
            String assetType,
            UUID assetId,
            UUID farmId,
            String code,
            String name,
            String status,
            String activeProfileName,
            boolean isPlaceholder,
            String farmLocalTime,
            List<PassportLineageNodeDto> lineage,
            List<PassportEventDto> recentEvents,
            List<PassportCurvePointDto> growthCurve,
            List<PassportHoldDto> activeHolds,
            PassportCostRollupDto costRollup,
            List<PassportLotDto> linkedLots,
            List<PassportCareCaseSummaryDto> activeCareCases,
            MotherStateDto motherState,
            List<NewbornDto> newborns,
            List<MilestoneEstimateDto> milestones) {
        public AssetPassportDto(
                String assetType,
                UUID assetId,
                UUID farmId,
                String code,
                String name,
                String status,
                String activeProfileName,
                boolean isPlaceholder,
                String farmLocalTime,
                List<PassportLineageNodeDto> lineage,
                List<PassportEventDto> recentEvents,
                List<PassportCurvePointDto> growthCurve,
                List<PassportHoldDto> activeHolds,
                PassportCostRollupDto costRollup,
                List<PassportLotDto> linkedLots,
                List<PassportCareCaseSummaryDto> activeCareCases) {
            this(assetType, assetId, farmId, code, name, status, activeProfileName, isPlaceholder,
                    farmLocalTime, lineage, recentEvents, growthCurve, activeHolds, costRollup,
                    linkedLots, activeCareCases, null, List.of(), List.of());
        }
    }

    /** A registered offspring still younger than the weaning age. */
    public record NewbornDto(UUID id, String tag, LocalDate bornOn, int ageDays) {}

    public record PassportLineageNodeDto(
            String nodeType,
            UUID id,
            String code,
            String name,
            String relation) {}

    public record PassportEventDto(
            String eventType,
            Instant occurredAt,
            String summary,
            String valueLabel) {}

    public record PassportCurvePointDto(
            LocalDate date,
            BigDecimal value,
            String unit,
            String metricLabel) {}

    public record PassportHoldDto(
            String reasonCode,
            String labelKey,
            String source,
            LocalDate holdUntil,
            String detail) {}

    public record PassportCostRollupDto(
            UUID runId,
            BigDecimal unitCostPerKg,
            BigDecimal totalCost,
            BigDecimal breakevenPricePerKg,
            String currency,
            LocalDate periodEnd) {}

    public record PassportLotDto(
            UUID id,
            String lotCode,
            String lotKind,
            String status,
            BigDecimal quantity,
            String uomCode,
            Instant createdAt) {}

    public record PassportCareCaseSummaryDto(
            UUID caseId,
            String conditionName,
            String severity,
            String status,
            boolean isolationRequired,
            String careInstructions,
            LocalDate openedOn,
            LocalDate withdrawalUntilDate,
            UUID workOrderId,
            String workOrderStatus) {}
}

