package com.bumi.agropastura.cycles;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.LocalDate;

public final class CycleDtos {

    private CycleDtos() {}

    /** An empty value means "no target set". The cost target is left out for callers without finance access. */
    public record CycleTargets(
            LocalDate endOn,
            @Positive @Digits(integer = 11, fraction = 3) BigDecimal yieldKg,
            @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal survivalPct,
            @Positive @Digits(integer = 5, fraction = 3) BigDecimal fcr,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Positive @Digits(integer = 14, fraction = 2) BigDecimal unitCostIdr) {

        static final CycleTargets NONE = new CycleTargets(null, null, null, null, null);

        CycleTargets withUnitCost(BigDecimal cost) {
            return new CycleTargets(endOn, yieldKg, survivalPct, fcr, cost);
        }
    }

    /**
     * {@code suggested} holds figures from the profile; they count only after they are saved.
     * {@code locked} is true once the cycle is closed.
     */
    public record CycleTargetsDto(CycleTargets current, CycleTargets suggested, boolean locked) {}
}
