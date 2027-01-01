package com.bumi.agropastura.finance;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** DTOs for shared-space / polyculture cost allocation rules and split breakdowns. */
public final class SharedSpaceCostDtos {

    private SharedSpaceCostDtos() {}

    public static final String SPACE_TYPE_RE = "silvopasture|mina_padi|polyculture_pond|other";
    public static final String SPACE_REF_TYPE_RE = "block|zone|water_unit|hierarchy_node";
    public static final String ALLOCATION_BASIS_RE = "area_share|biomass_share|head_share|weight_pct";
    public static final String LAYER_SUBJECT_TYPE_RE = "batch|herd|aqua_cohort";

    public record SharedSpaceLayerRequest(
            @NotBlank @Size(max = 80) String layerLabel,
            @NotBlank @Pattern(regexp = LAYER_SUBJECT_TYPE_RE) String subjectType,
            @NotNull UUID subjectId,
            @DecimalMin("0") @DecimalMax("100") BigDecimal weightPct
    ) {}

    public record SharedSpaceRuleRequest(
            @NotBlank @Pattern(regexp = SPACE_TYPE_RE) String spaceType,
            @NotBlank @Pattern(regexp = SPACE_REF_TYPE_RE) String spaceRefType,
            @NotNull UUID spaceRefId,
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Pattern(regexp = ALLOCATION_BASIS_RE) String allocationBasis,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            @Size(max = 500) String notes,
            @NotEmpty @Valid List<SharedSpaceLayerRequest> layers
    ) {}

    public record SharedSpaceLayerDto(
            UUID id,
            String layerLabel,
            String subjectType,
            UUID subjectId,
            String subjectLabel,
            BigDecimal weightPct,
            BigDecimal basisValue,
            String basisUnit,
            BigDecimal sharePct,
            BigDecimal allocatedCostIdr,
            boolean missingBasis
    ) {}

    public record SharedSpaceRuleDto(
            UUID id,
            UUID farmId,
            String spaceType,
            String spaceRefType,
            UUID spaceRefId,
            String name,
            String allocationBasis,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            String notes,
            boolean active,
            List<SharedSpaceLayerDto> layers
    ) {}

    public record SharedSpaceSplitDto(
            UUID ruleId,
            String ruleName,
            String spaceType,
            String spaceRefType,
            UUID spaceRefId,
            String allocationBasis,
            LocalDate from,
            LocalDate to,
            String currency,
            BigDecimal poolCostIdr,
            BigDecimal allocatedTotalIdr,
            boolean isEstimated,
            boolean incomplete,
            List<String> missing,
            List<SharedSpaceLayerDto> layers,
            UUID runId
    ) {}
}
