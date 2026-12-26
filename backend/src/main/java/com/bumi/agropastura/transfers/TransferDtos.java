package com.bumi.agropastura.transfers;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Wire DTOs for H2 Slice 4 circular internal transfers. */
public final class TransferDtos {
    private TransferDtos() {}

    public record TransferCreateRequest(
            @NotNull LocalDate transferDate,
            @NotBlank @Pattern(regexp = "crop|horticulture_hydroponics|livestock|post_production|inventory")
            String originDomain,
            UUID originEntityId,
            @NotBlank @Pattern(regexp = "crop|horticulture_hydroponics|livestock|post_production|inventory")
            String destDomain,
            UUID destEntityId,
            @NotBlank @Pattern(regexp = "residue_to_feed|manure_to_soil|byproduct_to_feed|shared_resource|other")
            String transferKind,
            @NotBlank @Size(max = 160) String itemLabel,
            @NotNull @Positive BigDecimal quantity,
            @NotBlank @Size(max = 20) String uomCode,
            @DecimalMin("0") BigDecimal unitCost,
            @DecimalMin("0") BigDecimal totalCost,
            UUID sourceTraceLotId,
            UUID manureLotId,
            @Pattern(regexp = "receive|issue") String stockAction,
            UUID invItemId,
            UUID invBinId,
            LocalDate expiresOn,
            @Pattern(regexp = "work_order|zone|herd|equipment") String issueReferenceType,
            UUID issueReferenceId,
            @Size(max = 1000) String notes) {}

    public record TransferDto(
            UUID id,
            LocalDate transferDate,
            String originDomain,
            UUID originEntityId,
            String destDomain,
            UUID destEntityId,
            String transferKind,
            String itemLabel,
            BigDecimal quantity,
            String uomCode,
            BigDecimal unitCost,
            BigDecimal totalCost,
            String currency,
            UUID traceLotId,
            String traceLotCode,
            UUID sourceTraceLotId,
            String sourceTraceLotCode,
            UUID manureLotId,
            String stockAction,
            UUID invItemId,
            UUID invBinId,
            UUID invLedgerId,
            String notes,
            OffsetDateTime createdAt) {}

    public record TransferKindSummaryDto(
            String transferKind,
            int transferCount,
            BigDecimal knownTotalCostIdr,
            int unpricedCount,
            BigDecimal totalCostIdr,
            boolean incomplete) {}

    public record TransferSummaryDto(
            LocalDate from,
            LocalDate to,
            String currency,
            int transferCount,
            int unpricedCount,
            boolean incomplete,
            BigDecimal knownTotalCostIdr,
            BigDecimal totalCostIdr,
            List<TransferKindSummaryDto> byKind) {}
}
