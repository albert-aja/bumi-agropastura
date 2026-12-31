package com.bumi.agropastura.lots;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Wire types for H2 Slice 1 production lots (D4). */
public final class LotDtos {
    private LotDtos() {}

    /** Backward-compatible harvest write response: keeps top-level {@code id} and adds lot metadata. */
    public record HarvestWriteDto(UUID id, UUID lotId, String lotCode, String lotStatus) {}

    public record ProductionLotDto(
            UUID id,
            String lotCode,
            String lotKind,
            String originDomain,
            UUID originEntityId,
            String productCode,
            BigDecimal quantity,
            String uomCode,
            BigDecimal rejectedQuantity,
            BigDecimal weightKg,
            String grade,
            String status,
            String quarantineReason,
            OffsetDateTime quarantineReleasedAt,
            String quarantineReleaseReason,
            LocalDate harvestedOn,
            UUID sourceBlockId,
            String sourceBlockCode,
            UUID sourceZoneId,
            String sourceZoneCode,
            UUID sourceBatchId,
            UUID sourceGroupId,
            String sourceGroupCode,
            UUID correctsLotId,
            OffsetDateTime voidedAt,
            OffsetDateTime createdAt,
            boolean invHeld) {}

    public record LotEdgeDto(
            UUID id,
            UUID parentLotId,
            String parentLotCode,
            UUID childLotId,
            String childLotCode,
            String relationType,
            String sourceDomain,
            UUID sourceEventId,
            BigDecimal quantity,
            String uomCode,
            OffsetDateTime createdAt) {}

    public record LotDetailDto(
            ProductionLotDto lot,
            List<LotEdgeDto> upstream,
            List<LotEdgeDto> downstream) {}

    public record LotReleaseRequest(@NotBlank @Size(max = 500) String reason) {}

    public record LotBackfillRequest(@NotNull LocalDate from, @NotNull LocalDate to) {}

    public record LotBackfillResultDto(int created, int skipped, int quarantined) {}
}
