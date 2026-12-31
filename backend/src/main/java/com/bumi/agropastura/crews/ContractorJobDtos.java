package com.bumi.agropastura.crews;

import com.bumi.agropastura.dto.FieldOpsDtos.AttachmentRefDto;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Wire DTOs for contractor (borongan) job records, photo-backed progress logs, and sign-off. */
public final class ContractorJobDtos {
    private ContractorJobDtos() {}

    public static final String WORK_TYPE_RE = "clearing|pruning|weeding|dredging|other";
    public static final String TARGET_TYPE_RE = "farm|block|zone|water_unit";
    public static final String STATUS_RE = "open|in_progress|signed_off|cancelled";
    public static final String DECISION_RE = "approved|rejected";

    public record ContractorJobSignOffDto(
            UUID id,
            UUID jobId,
            String decision,
            String note,
            String noPhotoReason,
            int photoCount,
            boolean selfSigned,
            UUID decidedBy,
            OffsetDateTime decidedAt) {}

    public record ContractorJobProgressDto(
            UUID id,
            UUID jobId,
            LocalDate progressDate,
            BigDecimal progressPct,
            BigDecimal completedQuantity,
            String note,
            UUID recordedBy,
            OffsetDateTime createdAt,
            List<AttachmentRefDto> attachments) {}

    public record ContractorJobDto(
            UUID id,
            String jobCode,
            UUID contractorWorkerId,
            String contractorCode,
            String contractorName,
            String contractorCompany,
            String workType,
            String title,
            String description,
            String targetType,
            UUID blockId,
            UUID zoneId,
            UUID waterUnitId,
            String targetLabel,
            BigDecimal plannedQuantity,
            String uomCode,
            BigDecimal agreedAmountIdr,
            String currency,
            LocalDate startDate,
            LocalDate dueDate,
            String status,
            UUID workOrderId,
            BigDecimal latestProgressPct,
            BigDecimal latestCompletedQuantity,
            int progressCount,
            int photoCount,
            ContractorJobSignOffDto latestSignOff,
            UUID expenseId,
            BigDecimal expenseAmountIdr,
            String expenseReceiptRef,
            OffsetDateTime createdAt) {}

    public record ContractorJobDetailDto(
            ContractorJobDto job,
            List<ContractorJobProgressDto> progress,
            List<ContractorJobSignOffDto> signOffs) {}

    public record ContractorJobCreateRequest(
            @NotBlank @Size(max = 40) String jobCode,
            @NotNull UUID contractorWorkerId,
            @NotBlank @Pattern(regexp = WORK_TYPE_RE) String workType,
            @NotBlank @Size(max = 160) String title,
            @Size(max = 2000) String description,
            @Pattern(regexp = TARGET_TYPE_RE) String targetType,
            UUID blockId,
            UUID zoneId,
            UUID waterUnitId,
            @DecimalMin("0.001") BigDecimal plannedQuantity,
            @Size(max = 20) String uomCode,
            @DecimalMin("0") BigDecimal agreedAmountIdr,
            @NotNull LocalDate startDate,
            LocalDate dueDate,
            UUID workOrderId) {}

    public record ContractorJobUpdateRequest(
            @Size(max = 160) String title,
            @Size(max = 2000) String description,
            @DecimalMin("0.001") BigDecimal plannedQuantity,
            @Size(max = 20) String uomCode,
            @DecimalMin("0") BigDecimal agreedAmountIdr,
            LocalDate dueDate,
            @Pattern(regexp = "cancelled") String status) {}

    public record ContractorJobProgressRequest(
            UUID id,
            @NotNull LocalDate progressDate,
            @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal progressPct,
            @DecimalMin("0") BigDecimal completedQuantity,
            @NotBlank @Size(max = 1000) String note) {}

    public record ContractorJobSignOffRequest(
            @NotBlank @Pattern(regexp = DECISION_RE) String decision,
            @NotBlank @Size(max = 1000) String note,
            @Size(max = 500) String noPhotoReason) {}
}

