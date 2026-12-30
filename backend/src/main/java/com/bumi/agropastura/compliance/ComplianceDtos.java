package com.bumi.agropastura.compliance;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Read-only unified compliance conflict and hold register DTOs. */
public final class ComplianceDtos {

    private ComplianceDtos() {}

    public record ComplianceConflictDto(
            UUID id,
            String conflictType,
            String sourceTable,
            String domain,
            String status,
            String targetType,
            UUID targetId,
            String targetCode,
            String reasonCode,
            String reasonDetail,
            LocalDate detectedOn,
            LocalDate holdUntilDate,
            OffsetDateTime resolvedAt,
            String linkedTraceLotCode,
            String linkedInvLotCode,
            OffsetDateTime recordedAt
    ) {}

    public record ComplianceConflictsResponseDto(
            List<ComplianceConflictDto> items,
            int total,
            int limit,
            int offset
    ) {}
}
