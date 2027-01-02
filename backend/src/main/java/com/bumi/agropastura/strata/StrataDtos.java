package com.bumi.agropastura.strata;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

public final class StrataDtos {

    private StrataDtos() {}

    public record LayerRequest(
            @NotBlank @Size(max = 20) String stratum,
            @NotNull UUID cropProfileVersionId,
            @NotNull LocalDate startDate,
            @Size(max = 80) String stage
    ) {}

    public record LayerDto(
            UUID batchId,
            String stratum,
            boolean mainCrop,
            String cropCode,
            LocalDate startDate,
            String status
    ) {}
}
