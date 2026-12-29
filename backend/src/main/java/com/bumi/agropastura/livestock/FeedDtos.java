package com.bumi.agropastura.livestock;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Feed nutrient specs and feed-mill mixing runs. A null figure means "not measured", never zero. */
public final class FeedDtos {
    private FeedDtos() {}

    /** crudeProteinPct, meMjKg and tdnPct are on a dry-matter basis. */
    public record FeedNutrientSpecDto(
            UUID id,
            UUID itemId,
            String itemCode,
            String itemName,
            LocalDate effectiveFrom,
            BigDecimal dryMatterPct,
            BigDecimal moisturePct,
            BigDecimal crudeProteinPct,
            BigDecimal meMjKg,
            BigDecimal tdnPct,
            String source,
            String notes,
            OffsetDateTime createdAt
    ) {}

    public record FeedNutrientSpecRequest(
            @NotNull UUID itemId,
            @NotNull LocalDate effectiveFrom,
            @DecimalMin("0.1") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal dryMatterPct,
            @DecimalMin("0") @DecimalMax("99.9") @Digits(integer = 3, fraction = 2) BigDecimal moisturePct,
            @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal crudeProteinPct,
            @DecimalMin("0") @Digits(integer = 4, fraction = 2) BigDecimal meMjKg,
            @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal tdnPct,
            @Pattern(regexp = "manual|lab_assay|supplier_coa|reference") String source,
            @Size(max = 1000) String notes
    ) {}

    public record FeedMillInputLine(
            @NotNull UUID lotId,
            @NotNull @DecimalMin("0.001") @Digits(integer = 9, fraction = 3) BigDecimal quantityKg
    ) {}

    public record FeedMillMixRequest(
            @NotNull LocalDate mixedOn,
            @NotNull UUID outputItemId,
            @NotNull UUID outputBinId,
            @NotNull LocalDate expiresOn,
            @NotNull @Size(min = 2, max = 30) List<@NotNull @Valid FeedMillInputLine> inputs,
            boolean recordSpec,
            @Size(max = 1000) String notes
    ) {}

    public record FeedMillInputDto(
            UUID itemId,
            String itemCode,
            UUID lotId,
            String lotCode,
            BigDecimal quantityKg
    ) {}

    public record FeedMillRunDto(
            UUID id,
            String runCode,
            LocalDate mixedOn,
            UUID outputItemId,
            String outputItemCode,
            UUID outputLotId,
            String outputLotCode,
            BigDecimal totalKg,
            BigDecimal dryMatterPct,
            BigDecimal crudeProteinPct,
            BigDecimal meMjKg,
            BigDecimal unitCostIdrPerKg,
            LocalDate expiresOn,
            boolean specRecorded,
            List<FeedMillInputDto> inputs
    ) {}
}
