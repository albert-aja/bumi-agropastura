package com.bumi.agropastura.audit;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class AuditLogDtos {

    private AuditLogDtos() {
    }

    public record AuditLogEntryDto(
            UUID id,
            String entityType,
            UUID entityId,
            String action,
            String fromValue,
            String toValue,
            UUID actorUserId,
            String actorEmail,
            String actorType,
            String reason,
            String detail,
            OffsetDateTime occurredAt) {
    }

    public record AuditLogPageDto(
            List<AuditLogEntryDto> items,
            int total,
            int limit,
            int offset) {
    }

    public record DiagnosticRunDto(
            UUID runId,
            String moduleKey,
            String subjectType,
            UUID subjectId,
            String subjectLabel,
            String calcDate,
            String acceptanceStatus,
            boolean hasPlaceholders,
            String outputsJson,
            String flagsJson,
            String completenessJson) {
    }

    public record ZoneDiagnosticsDto(
            DiagnosticRunDto salinity,
            List<DiagnosticRunDto> lines,
            DiagnosticRunDto capacity) {
    }
}
