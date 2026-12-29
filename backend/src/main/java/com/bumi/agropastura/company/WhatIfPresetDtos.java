package com.bumi.agropastura.company;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Saved what-if scenario preset DTOs (org-scoped, manager+ only). */
public final class WhatIfPresetDtos {

    private WhatIfPresetDtos() {}

    public record WhatIfParamsDto(
            @NotNull @DecimalMin("-80") @DecimalMax("300") BigDecimal waterCostDeltaPct,
            @NotNull @DecimalMin("-80") @DecimalMax("300") BigDecimal feedCostDeltaPct,
            @NotNull @DecimalMin("-80") @DecimalMax("300") BigDecimal priceDeltaPct,
            @NotNull @DecimalMin("-80") @DecimalMax("200") BigDecimal yieldDeltaPct,
            boolean includeOrgFarms
    ) {}

    public record CreateWhatIfPresetRequest(
            @NotBlank @Size(max = 120) String name,
            @NotNull @Valid WhatIfParamsDto params,
            @Size(max = 1000) String notes
    ) {}

    public record WhatIfPresetDto(
            UUID id,
            UUID organizationId,
            String name,
            WhatIfParamsDto params,
            String notes,
            UUID createdBy,
            OffsetDateTime createdAt
    ) {}
}
