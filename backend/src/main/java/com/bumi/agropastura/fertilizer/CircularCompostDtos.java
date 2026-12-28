package com.bumi.agropastura.fertilizer;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** DTOs for circular.compost@1 advisory balance on an existing fertilizer_batch (Slice 5A). */
public final class CircularCompostDtos {

    private CircularCompostDtos() {}

    public record CircularCompostAnalysisDto(
            UUID batchId,
            UUID runId,
            BigDecimal totalMassKg,
            BigDecimal inputNKg,
            BigDecimal inputPKg,
            BigDecimal inputKKg,
            BigDecimal curedNKg,
            BigDecimal curedPKg,
            BigDecimal curedKKg,
            BigDecimal estNPct,
            BigDecimal estPPct,
            BigDecimal estKPct,
            BigDecimal nOrgAfterFieldLossKg,
            BigDecimal blendedCnRatio,
            BigDecimal meanMoisturePct,
            int thermophilicDays,
            boolean thermophilicOk,
            boolean estimated,
            List<String> flags,
            boolean incomplete,
            List<String> missing,
            boolean placeholder) {}
}
