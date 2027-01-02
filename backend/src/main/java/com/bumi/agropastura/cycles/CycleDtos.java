package com.bumi.agropastura.cycles;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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

    /**
     * One plan-against-result row. {@code verdict} is {@code better}, {@code worse}, {@code on_target} or null;
     * {@code missing} says why there is no result.
     */
    public record Metric(String key, BigDecimal planned, BigDecimal actual, BigDecimal diff, String verdict,
                         List<String> missing) {}

    public record TopAlert(String code, String severity, int occurrences, LocalDate firstSeen, LocalDate lastSeen) {}

    /** {@code automatic} is true for the revision made when the cycle closed. */
    public record ScorecardDto(UUID id, String subjectType, UUID subjectId, String label, int revision, String reason,
                               LocalDate startedOn, LocalDate endedOn, List<Metric> metrics, List<TopAlert> alerts,
                               List<String> notes,
                               @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, Object> costBreakdown,
                               boolean automatic, OffsetDateTime createdAt) {}

    /** {@code lastDay} is empty while the crop is still growing. */
    public record CropBatch(UUID id, String cropCode, LocalDate startedOn, LocalDate lastDay, String status,
                            String stratum) {
        public CropBatch(UUID id, String cropCode, LocalDate startedOn, LocalDate lastDay, String status) {
            this(id, cropCode, startedOn, lastDay, status, null);
        }
    }

    /** One past cycle of a profile, as its latest scorecard has it. */
    public record HistoryRow(UUID subjectId, String subjectType, String label, UUID profileVersionId,
                             Integer profileVersion, LocalDate startedOn, LocalDate endedOn, List<Metric> metrics,
                             List<String> notes) {}

    public record CloseRequest(@NotNull LocalDate lastDay) {}

    public record CloseResult(UUID batchId, LocalDate lastDay) {}

    /** {@code placedOn} is needed only for a flock without a placement date. */
    public record CloseHerdRequest(@NotNull LocalDate closedOn, LocalDate placedOn,
                                   @Positive @Digits(integer = 11, fraction = 3) BigDecimal soldWeightKg) {}

    public record CloseHerdResult(UUID groupId, LocalDate closedOn) {}

    public record ReviseRequest(@Size(max = 1000) String reason) {}
}
