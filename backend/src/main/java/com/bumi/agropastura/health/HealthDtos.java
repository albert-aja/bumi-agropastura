package com.bumi.agropastura.health;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Wire DTOs for H2 Slice 5 pest scouting, vet visits, and audit evidence pack (advisory only). */
public final class HealthDtos {
    private HealthDtos() {}

    public record PestScoutingRequest(
            @NotNull UUID id,
            UUID blockId,
            UUID zoneId,
            @NotNull OffsetDateTime scoutedAt,
            @NotBlank @Pattern(regexp = "pest|disease|weed|nutrient_sign|other") String category,
            @NotBlank @Size(max = 160) String agentName,
            @NotBlank @Pattern(regexp = "low|medium|high|critical") String severity,
            @DecimalMin("0") @DecimalMax("100") BigDecimal affectedPct,
            @Min(0) Integer sampleCount,
            @Size(max = 2000) String observedSigns,
            @Size(max = 1000) String advisoryAction,
            UUID correctsId,
            Boolean voided) {}

    public record PestScoutingDto(
            UUID id,
            UUID blockId,
            String blockCode,
            UUID zoneId,
            String zoneCode,
            LocalDate scoutedDate,
            OffsetDateTime scoutedAt,
            String category,
            String agentName,
            String severity,
            BigDecimal affectedPct,
            Integer sampleCount,
            String observedSigns,
            String advisoryAction,
            UUID correctsId,
            OffsetDateTime createdAt) {}

    public record VetVisitRequest(
            @NotNull UUID id,
            UUID groupId,
            UUID animalId,
            @NotNull OffsetDateTime observedAt,
            @NotBlank @Size(max = 160) String vetName,
            @Size(max = 80) String vetLicense,
            @NotBlank @Size(max = 200) String reason,
            @Size(max = 2000) String observedSigns,
            @Size(max = 2000) String advisoryNote,
            LocalDate followUpDate,
            @DecimalMin("0") BigDecimal visitCostIdr,
            UUID invLotId,
            UUID invLedgerId,
            @Min(0) @Max(3650) Integer withdrawalDays,
            UUID correctsId,
            Boolean voided) {}

    public record VetFollowUpDto(
            UUID visitId,
            UUID groupId,
            String groupCode,
            UUID animalId,
            String animalTag,
            LocalDate visitDate,
            LocalDate followUpDate,
            /** Negative before the due date. */
            int daysOverdue,
            String vetName,
            String reason,
            String advisoryNote) {}

    public record VetFollowUpCloseRequest(
            @NotNull UUID id,
            @NotBlank @Size(max = 500) String note) {}

    public record VetFollowUpClosureDto(UUID id, UUID visitId, String note, OffsetDateTime createdAt) {}

    public record VetVisitDto(
            UUID id,
            UUID groupId,
            String groupCode,
            UUID animalId,
            LocalDate visitDate,
            OffsetDateTime observedAt,
            String vetName,
            String vetLicense,
            String reason,
            String observedSigns,
            String advisoryNote,
            LocalDate followUpDate,
            BigDecimal visitCostIdr,
            String currency,
            UUID invLotId,
            String invLotCode,
            UUID invLedgerId,
            Integer withdrawalDays,
            UUID correctsId,
            OffsetDateTime createdAt) {}

    public record AuditTreatmentItemDto(
            UUID id,
            String domain,
            LocalDate appliedDate,
            String targetCode,
            String productName,
            String invLotCode,
            UUID invLedgerId,
            BigDecimal quantityUsed,
            String uomCode,
            Integer intervalDays,
            LocalDate safeAfterDate,
            String notes) {}

    public record AuditConflictItemDto(
            UUID id,
            UUID zoneId,
            String zoneCode,
            UUID harvestReportId,
            UUID treatmentId,
            String productName,
            String detectedOn,
            OffsetDateTime createdAt) {}

    public record AuditQuarantineItemDto(
            UUID id,
            String kind,
            String targetCode,
            String reason,
            OffsetDateTime startedAt,
            OffsetDateTime releasedAt,
            String releaseReason) {}

    public record AuditEvidencePackDto(
            LocalDate from,
            LocalDate to,
            String advisoryDisclaimer,
            String currency,
            int scoutingCount,
            int cropTreatmentCount,
            int livestockTreatmentCount,
            int phiConflictCount,
            int vetVisitCount,
            int quarantineCount,
            BigDecimal knownVetCostIdr,
            int unpricedVetVisitCount,
            boolean vetCostIncomplete,
            List<PestScoutingDto> scoutingRecords,
            List<AuditTreatmentItemDto> treatments,
            List<AuditConflictItemDto> complianceConflicts,
            List<VetVisitDto> vetVisits,
            List<AuditQuarantineItemDto> quarantineItems) {}
}
