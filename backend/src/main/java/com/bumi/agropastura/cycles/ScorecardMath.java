package com.bumi.agropastura.cycles;

import com.bumi.agropastura.cycles.CycleDtos.CycleTargets;
import com.bumi.agropastura.cycles.CycleDtos.Metric;
import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/** Plan against result, one row per measure. */
public final class ScorecardMath {

    private static final List<String> YIELD_REASONS = List.of("no_harvest", "no_harvest_weight",
            "no_sale", "no_sale_weight");
    private static final List<String> SURVIVAL_REASONS =
            List.of("no_harvest", "count_incomplete", "no_stocked_count");
    private static final List<String> FCR_REASONS = List.of("not_fed", "no_harvest",
            "no_stocked_weight", "no_harvest_weight", "no_gain", "no_weighing");

    /** Which direction is good; null when neither is. */
    private enum Better { HIGHER, LOWER }

    private ScorecardMath() {}

    public static List<Metric> metrics(CycleType type, CycleFacts facts, CycleTargets targets, BigDecimal unitCost,
                                       List<String> costMissing) {
        List<Metric> out = new ArrayList<>();
        BigDecimal planned = targets.endOn() == null ? null : days(facts, targets.endOn());
        out.add(metric("duration_days", planned, days(facts, facts.endedOn()), null, List.of()));
        out.add(metric("yield_kg", targets.yieldKg(), facts.yieldKg(), Better.HIGHER,
                reasons(facts, YIELD_REASONS)));
        if (type == CycleType.AQUA_COHORT || type == CycleType.HERD) {
            out.add(metric("survival_pct", targets.survivalPct(), facts.survivalPct(), Better.HIGHER,
                    reasons(facts, SURVIVAL_REASONS)));
            out.add(metric("fcr", targets.fcr(), facts.fcr(), Better.LOWER, reasons(facts, FCR_REASONS)));
        }
        out.add(metric("unit_cost_idr", targets.unitCostIdr(), unitCost, Better.LOWER, costMissing));
        return out;
    }

    /** First and last day both count. */
    private static BigDecimal days(CycleFacts facts, java.time.LocalDate lastDay) {
        return BigDecimal.valueOf(ChronoUnit.DAYS.between(facts.startedOn(), lastDay) + 1);
    }

    private static List<String> reasons(CycleFacts facts, List<String> relevant) {
        return relevant.stream().filter(facts.missing()::contains).toList();
    }

    private static Metric metric(String key, BigDecimal planned, BigDecimal actual, Better better,
                                 List<String> missing) {
        BigDecimal diff = planned == null || actual == null ? null : actual.subtract(planned);
        String verdict = null;
        if (diff != null && better != null) {
            int sign = better == Better.HIGHER ? diff.signum() : -diff.signum();
            verdict = sign == 0 ? "on_target" : sign > 0 ? "better" : "worse";
        }
        return new Metric(key, planned, actual, diff, verdict, actual == null ? missing : List.of());
    }
}
