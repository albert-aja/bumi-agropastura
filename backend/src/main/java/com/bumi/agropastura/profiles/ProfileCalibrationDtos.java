package com.bumi.agropastura.profiles;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** DTOs for manager-approved advisory self-calibrating profile diff proposals. */
public final class ProfileCalibrationDtos {

    private ProfileCalibrationDtos() {}

    public record ParamDiffItem(
            String param,
            Object current,
            Object proposed,
            BigDecimal delta,
            BigDecimal deltaPct,
            String unit
    ) {}

    public record CalibrationProposalDto(
            UUID id,
            UUID organizationId,
            UUID farmId,
            String domain,
            UUID profileId,
            String profileCode,
            String profileName,
            UUID baseVersionId,
            int baseVersionNo,
            String moduleKey,
            UUID sourceRunId,
            int sampleCount,
            int minSampleThreshold,
            BigDecimal meanError,
            BigDecimal meanErrorPct,
            BigDecimal divergenceThresholdPct,
            Map<String, Object> currentParams,
            Map<String, Object> proposedParams,
            List<ParamDiffItem> diffSummary,
            String confidenceNote,
            boolean isPlaceholder,
            String status,
            UUID mintedVersionId,
            Integer mintedVersionNo,
            String decisionNote,
            UUID decidedBy,
            OffsetDateTime decidedAt,
            OffsetDateTime createdAt
    ) {}

    public record CalibrationAuditDto(
            UUID id,
            UUID proposalId,
            String action,
            UUID actorId,
            String note,
            UUID mintedVersionId,
            Integer mintedVersionNo,
            OffsetDateTime createdAt
    ) {}

    public record ScanCalibrationRequest(
            UUID farmId,
            String domain,
            @Min(1) Integer minSamples,
            @DecimalMin("0.1") BigDecimal thresholdPct
    ) {}

    public record CalibrationDecisionRequest(
            @Size(max = 500) String note
    ) {}
}
