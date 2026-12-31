package com.bumi.agropastura.milestones;

import java.time.LocalDate;
import java.util.UUID;

/** Read-only forward milestone date estimate DTOs (crop, oil palm, poultry, aquaculture). */
public final class MilestoneDtos {

    private MilestoneDtos() {
    }

    public record MilestoneEstimateDto(
            String domain,
            String milestoneCode,
            String subjectType,
            UUID subjectId,
            String subjectCode,
            String subjectName,
            String detailLabel,
            LocalDate estimatedDate,
            Integer daysRemaining,
            String status,
            String missingReason,
            boolean isPlaceholder,
            String basisSummary) {
    }
}
