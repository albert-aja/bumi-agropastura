package com.bumi.agropastura.commerce.partnership;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Contract farming & livestock caretaking (kemitraan: inti-plasma & titip ternak / gaduhan).
 * Management settlement records ONLY — zero banking, zero payment execution.
 * Missing monetary values stay {@code null} (never coerced to 0).
 */
public final class PartnershipDtos {

    private PartnershipDtos() {}

    public record PartnershipSummaryDto(
            int activeAgreementCount,
            int partnerOperatedBlockCount,
            int partnerOperatedHerdCount,
            int partnerOperatedPondCount,
            int settlementCount,
            BigDecimal totalAdvancesIdr,
            BigDecimal totalGrossReturnsIdr,
            BigDecimal netPartnerEntitlementIdr,
            boolean pricesMasked
    ) {}

    public record PartnerAssetOptionDto(
            String assetType,
            UUID assetId,
            String code,
            String name,
            String ownershipMode,
            UUID partnerId,
            String partnerName
    ) {}

    public record AssetOwnershipUpdateRequest(
            @NotBlank @Pattern(regexp = "own|inti_plasma|gaduhan") String ownershipMode,
            UUID partnerId
    ) {}

    public record PartnershipDto(
            UUID id,
            UUID farmId,
            String agreementCode,
            String scheme,
            UUID partnerId,
            String partnerCode,
            String partnerName,
            String assetType,
            UUID assetId,
            String assetCode,
            String assetName,
            String commodityCode,
            LocalDate startDate,
            LocalDate endDate,
            BigDecimal buybackUnitPriceIdr,
            String buybackUomCode,
            BigDecimal partnerProfitSharePct,
            BigDecimal partnerOffspringSharePct,
            String offspringSplitRule,
            String status,
            String notes,
            Instant createdAt
    ) {}

    public record PartnershipCreateRequest(
            @NotBlank @Size(max = 40) String agreementCode,
            @NotBlank @Pattern(regexp = "inti_plasma|gaduhan") String scheme,
            @NotNull UUID partnerId,
            @NotBlank @Pattern(regexp = "block|herd|pond") String assetType,
            @NotNull UUID assetId,
            @NotBlank @Size(max = 80) String commodityCode,
            @NotNull LocalDate startDate,
            LocalDate endDate,
            @DecimalMin("0") BigDecimal buybackUnitPriceIdr,
            @Size(max = 20) String buybackUomCode,
            @DecimalMin("0") @DecimalMax("100") BigDecimal partnerProfitSharePct,
            @DecimalMin("0") @DecimalMax("100") BigDecimal partnerOffspringSharePct,
            @Pattern(regexp = "maro_50_50|mertelu_1_3|custom_pct|alternate_head") String offspringSplitRule,
            @Pattern(regexp = "draft|active") String status,
            @Size(max = 1000) String notes
    ) {}

    public record PartnershipStatusRequest(
            @NotBlank @Pattern(regexp = "draft|active|settled|terminated") String status
    ) {}

    public record PartnershipAdvanceDto(
            UUID id,
            UUID farmId,
            UUID partnershipId,
            String advanceCode,
            String category,
            String itemName,
            BigDecimal quantity,
            String uomCode,
            BigDecimal unitValueIdr,
            BigDecimal totalValueIdr,
            LocalDate issuedOn,
            UUID voidsAdvanceId,
            boolean voided,
            String notes,
            Instant createdAt
    ) {}

    public record PartnershipAdvanceCreateRequest(
            @NotBlank @Size(max = 40) String advanceCode,
            @NotBlank @Pattern(regexp = "saprodi|doc_seedling|feed|vet_supply|other") String category,
            @NotBlank @Size(max = 160) String itemName,
            @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal quantity,
            @NotBlank @Size(max = 20) String uomCode,
            @DecimalMin("0") BigDecimal unitValueIdr,
            @NotNull LocalDate issuedOn,
            UUID voidsAdvanceId,
            @Size(max = 1000) String notes
    ) {}

    public record PartnershipReturnDto(
            UUID id,
            UUID farmId,
            UUID partnershipId,
            String returnCode,
            String returnKind,
            LocalDate recordedOn,
            String productCode,
            BigDecimal quantity,
            String uomCode,
            BigDecimal unitPriceIdr,
            BigDecimal grossValueIdr,
            Integer offspringTotalHead,
            Integer offspringPartnerHead,
            Integer offspringOwnerHead,
            UUID voidsReturnId,
            boolean voided,
            String notes,
            Instant createdAt
    ) {}

    public record PartnershipReturnCreateRequest(
            @NotBlank @Size(max = 40) String returnCode,
            @NotBlank @Pattern(regexp = "harvest_buyback|offspring_split|profit_split") String returnKind,
            @NotNull LocalDate recordedOn,
            @Size(max = 80) String productCode,
            @DecimalMin(value = "0", inclusive = false) BigDecimal quantity,
            @Size(max = 20) String uomCode,
            @DecimalMin("0") BigDecimal unitPriceIdr,
            @DecimalMin("0") BigDecimal grossValueIdr,
            @Min(1) Integer offspringTotalHead,
            @Min(0) Integer offspringPartnerHead,
            @Min(0) Integer offspringOwnerHead,
            UUID voidsReturnId,
            @Size(max = 1000) String notes
    ) {}

    public record PartnershipSettlementDto(
            UUID id,
            UUID farmId,
            UUID partnershipId,
            String settlementCode,
            LocalDate periodStart,
            LocalDate periodEnd,
            String scheme,
            int advanceCount,
            int returnCount,
            int unpricedItemCount,
            BigDecimal totalAdvancesIdr,
            BigDecimal totalGrossReturnsIdr,
            BigDecimal netProfitIdr,
            BigDecimal partnerProfitSharePct,
            BigDecimal partnerShareIdr,
            BigDecimal ownerShareIdr,
            BigDecimal netPartnerEntitlementIdr,
            int offspringTotalHead,
            int offspringPartnerHead,
            int offspringOwnerHead,
            UUID supersedesSettlementId,
            String notes,
            Instant createdAt
    ) {}

    public record PartnershipSettlementCreateRequest(
            @NotBlank @Size(max = 40) String settlementCode,
            @NotNull LocalDate periodStart,
            @NotNull LocalDate periodEnd,
            UUID supersedesSettlementId,
            @Size(max = 1000) String notes
    ) {}
}
