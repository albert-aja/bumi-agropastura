package com.bumi.agropastura.engine.modules.flora;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.engine.trace.TraceValue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@code flora.npk@1}, subject = zone, daily: the soil balance of elemental N, P and K in kg/ha. Advisory only.
 *
 * <p>Each nutrient opens from the newer of the prior accepted closing and the latest soil test that measured it (a test
 * of the day itself always wins). Inputs come from the block fertilizer ledger, split across active zones by area:
 * homemade credits add P and K directly (no organic P/K pool in v1) and N after the ledger's nitrogen loss rate into
 * an organic pool that releases a fixed share a day; the pool is {@code null} (unknown) until a test measures organic N
 * or a credit arrives. Purchased inputs add directly. Rows with null {@code pkUnit} keep N but exclude P and K until
 * their unit is confirmed. Drainage leaches mineral N before the crop takes it up. Without drainage nothing is leached,
 * leach loss is not judged and a deficit is never closed by the run.
 *
 * <p>All rates and thresholds come from calc_config_versions (except nitrogen loss from fertilizer_policy_versions) and
 * are placeholders pending agronomist review.
 */
public class FloraNpkModule extends TelemetryModule {

    public static final String KEY = "flora.npk";
    public static final String DEFICIT = "NUTRIENT_DEFICIT";
    public static final String LEACH_LOSS = "FERTILIZER_LEACH_LOSS";
    public static final String DATA_INCOMPLETE = "DATA_INCOMPLETE";

    private static final String KG_HA = "kg/ha";

    /** Elemental kg/ha; {@code orgN} is only used by the prior closing and may be null (unknown). */
    public record Pools(Double n, Double p, Double k, Double orgN) {}

    /** The latest soil test that measured one nutrient. {@code raw}: what was typed in, before conversion. */
    public record Anchor(double kgHa, LocalDate date, String quality, Map<String, Object> raw) {}

    /** One homemade fertilizer credit allocated to the zone by block area share; N before ledger loss. */
    public record OrganicCredit(double blockNKg, double blockPKg, double blockKKg, double zoneShare, String form,
                                String pkUnit, double nLossFraction, double nKgHa, double pKgHa, double kKgHa) {}

    /** One purchased ledger entry allocated to the zone by block area share. */
    public record PurchasedInput(double blockNKg, double blockPKg, double blockKKg, double zoneShare, String pkUnit,
                                 double nKgHa, double pKgHa, double kKgHa) {}

    /**
     * @param prior      closing pools of the latest accepted result before {@code date}; null when there is none
     * @param credits    homemade fertilizer credits of the day allocated to this zone
     * @param purchased  purchased ledger inputs of the day allocated to this zone
     * @param cropCode   null with {@code stage} when the zone is fallow
     * @param drainageMm of the accepted water balance of the day; null when there is none
     */
    public record NpkInput(LocalDate date, Pools prior, LocalDate priorDate, Anchor n, Anchor p, Anchor k, Anchor orgN,
                           List<OrganicCredit> credits, List<PurchasedInput> purchased, String cropCode, String stage,
                           Double drainageMm, Double closingWaterMm, Map<String, Object> config) {}

    private final NpkInput in;

    public FloraNpkModule(NpkInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(step("opening_pools", this::opening), step("circular_credits", this::credits),
                step("mineral_inputs", this::mineralInputs), step("demand", this::demand),
                step("n_leaching", this::leaching), step("uptake", this::uptake),
                step("nutrient_status", this::status));
    }

    private void opening(CalculationContext c) {
        List<String> missing = new ArrayList<>();
        open(c, "n", in.n(), in.prior() == null ? null : in.prior().n(), missing);
        open(c, "p", in.p(), in.prior() == null ? null : in.prior().p(), missing);
        open(c, "k", in.k(), in.prior() == null ? null : in.prior().k(), missing);
        open(c, "org", in.orgN(), in.prior() == null ? null : in.prior().orgN(), null);
        if (!missing.isEmpty()) {
            c.flag("missingInputs", missing);
            c.flag("reason", DATA_INCOMPLETE);
            c.step("opening_pools", "open = newest of prior closing and soil test", Map.of(), List.of(), missing.size(),
                    "missing", "no baseline for " + String.join(", ", missing));
            c.halt("missing baseline for " + String.join(", ", missing));
        }
    }

    /** {@code missing} null: the nutrient may stay unknown (organic N). */
    private void open(CalculationContext c, String key, Anchor test, Double prior, List<String> missing) {
        boolean fromTest = test != null && (prior == null || test.date().isAfter(in.priorDate()));
        Double value = fromTest ? Double.valueOf(test.kgHa()) : prior;
        String label = "org".equals(key) ? "organicN" : key.toUpperCase();
        if (value == null) {
            if (missing != null) missing.add(label);
            return;
        }
        c.put(key + "Open", value);
        Map<String, TraceValue> t = new LinkedHashMap<>();
        if (fromTest) {
            if (test.raw() != null) test.raw().forEach((name, v) -> {
                if (v instanceof Number x) t.put("entered_" + name,
                        new TraceValue(x.doubleValue(), String.valueOf(test.raw().get("unit")), "soil_tests", test.quality()));
            });
            t.put("soil_test", new TraceValue(value, KG_HA, "soil_tests", test.quality()));
        } else {
            t.put("prior_close", new TraceValue(value, KG_HA, "calculation_results " + in.priorDate(), null));
        }
        c.step("open_" + label, fromTest ? "open = soil test of " + test.date() + " (elemental kg/ha)"
                : "open = prior accepted closing", t, List.of(), r(value), KG_HA);
    }

    private void credits(CalculationContext c) {
        double creditN = 0, creditP = 0, creditK = 0;
        double orgIn = 0, pIn = 0, kIn = 0;
        int unconfirmedPk = 0;
        double pAvail = num(in.config(), "organic_p_availability");
        double kAvail = num(in.config(), "organic_k_availability");
        int idx = 0;
        for (OrganicCredit cr : in.credits()) {
            creditN += cr.nKgHa();
            creditP += cr.pKgHa();
            creditK += cr.kKgHa();
            double rowOrgIn = cr.nKgHa() * (1.0 - cr.nLossFraction());
            orgIn += rowOrgIn;
            pIn += cr.pKgHa() * pAvail;
            kIn += cr.kKgHa() * kAvail;
            boolean missingUnit = cr.pkUnit() == null && (cr.blockPKg() > 0 || cr.blockKKg() > 0);
            if (missingUnit) unconfirmedPk++;

            Map<String, TraceValue> t = new LinkedHashMap<>();
            t.put("block_N", new TraceValue(r(cr.blockNKg()), "kg", "fertilizer_nutrient_credits", null));
            t.put("block_P", new TraceValue(r(cr.blockPKg()), "kg", "fertilizer_nutrient_credits", null));
            t.put("block_K", new TraceValue(r(cr.blockKKg()), "kg", "fertilizer_nutrient_credits", null));
            t.put("zone_share", new TraceValue(r(cr.zoneShare()), "-", "zones", null));
            t.put("n_loss_fraction", new TraceValue(r(cr.nLossFraction()), "-", "fertilizer_policy_versions", null));
            t.put("N_credit", value(cr.nKgHa(), "fertilizer_nutrient_credits"));
            t.put("P_credit", value(cr.pKgHa(), "fertilizer_nutrient_credits"));
            t.put("K_credit", value(cr.kKgHa(), "fertilizer_nutrient_credits"));
            String note = cr.form() + ", " + (cr.pkUnit() == null
                    ? "pk_unit unconfirmed (P/K excluded)"
                    : "pk_unit " + cr.pkUnit());
            c.step("circular_credit_" + ++idx,
                    "N_org_in = N * (1 - n_loss_fraction) ; P_in = P * availability ; K_in = K * availability",
                    t, List.of(), r(rowOrgIn), KG_HA, note);
        }
        c.put("creditN", creditN).put("creditP", creditP).put("creditK", creditK);
        c.put("orgIn", orgIn).put("pIn", pIn).put("kIn", kIn);
        c.put("unconfirmedPk", unconfirmedPk);

        double released = 0;
        if (c.has("orgOpen") || orgIn > 0) {
            double pool = (c.has("orgOpen") ? c.get("orgOpen") : 0) + orgIn;
            released = pool * num(in.config(), "organic_n_release_rate");
            c.put("orgClose", pool - released);
            Map<String, TraceValue> o = new LinkedHashMap<>();
            o.put("N_org_pool", value(pool, null));
            o.put("organic_n_release_rate", config("organic_n_release_rate"));
            c.step("organic_n_release", "released = pool * rate ; N_org_close = pool - released", o, List.of(),
                    r(released), KG_HA);
        } else {
            c.skipV2("organic_n_release", "organic N pool is unknown: no organic N test and no credit yet");
        }
        c.put("released", released);
    }

    private void mineralInputs(CalculationContext c) {
        double n = 0, p = 0, k = 0;
        int unconfirmedPk = (int) c.get("unconfirmedPk");
        int i = 0;
        for (PurchasedInput a : in.purchased()) {
            n += a.nKgHa();
            p += a.pKgHa();
            k += a.kKgHa();
            boolean missingUnit = a.pkUnit() == null && (a.blockPKg() > 0 || a.blockKKg() > 0);
            if (missingUnit) unconfirmedPk++;

            Map<String, TraceValue> t = new LinkedHashMap<>();
            t.put("block_N", new TraceValue(r(a.blockNKg()), "kg", "block_nutrient_entries", null));
            t.put("block_P", new TraceValue(r(a.blockPKg()), "kg", "block_nutrient_entries", null));
            t.put("block_K", new TraceValue(r(a.blockKKg()), "kg", "block_nutrient_entries", null));
            t.put("zone_share", new TraceValue(r(a.zoneShare()), "-", "zones", null));
            t.put("N", value(a.nKgHa(), "block_nutrient_entries"));
            t.put("P", value(a.pKgHa(), "block_nutrient_entries"));
            t.put("K", value(a.kKgHa(), "block_nutrient_entries"));
            String note = a.pkUnit() == null
                    ? "pk_unit unconfirmed (P/K excluded)"
                    : "pk_unit " + a.pkUnit();
            c.step("purchased_input_" + ++i,
                    "elemental kg/ha = block_kg * basis factor (P2O5 0.4364, K2O 0.8301) * zone_share / ha",
                    t, List.of(), r(a.nKgHa()), KG_HA, note);
        }
        if (unconfirmedPk > 0) c.flag("unconfirmedPkRows", unconfirmedPk);
        c.put("appN", n).put("appP", p).put("appK", k);
    }

    private void demand(CalculationContext c) {
        double n = 0, p = 0, k = 0;
        if (in.stage() != null) {
            Map<?, ?> d = stageDemand();
            n = rate(d, "n");
            p = rate(d, "p");
            k = rate(d, "k");
        }
        c.put("demandN", n).put("demandP", p).put("demandK", k);
        Map<String, TraceValue> t = new LinkedHashMap<>();
        t.put("demand_N", config(n));
        t.put("demand_P", config(p));
        t.put("demand_K", config(k));
        c.step("demand", "daily uptake demand of crop and stage (0 when fallow)", t, List.of(), r(n), KG_HA,
                in.stage() == null ? "fallow" : in.cropCode() + " / " + in.stage());
    }

    private Map<?, ?> stageDemand() {
        if (!(in.config().get("daily_uptake_kg_ha") instanceof Map<?, ?> crops))
            throw new IllegalStateException("calc_config_versions.config is missing 'daily_uptake_kg_ha'");
        if (crops.get(in.cropCode()) instanceof Map<?, ?> stages && stages.get(in.stage()) instanceof Map<?, ?> d) return d;
        if (crops.get("DEFAULT") instanceof Map<?, ?> d) return d;
        throw new IllegalStateException("daily_uptake_kg_ha has no DEFAULT");
    }

    private static double rate(Map<?, ?> d, String key) {
        if (d.get(key) instanceof Number x && x.doubleValue() >= 0 && Double.isFinite(x.doubleValue()))
            return x.doubleValue();
        throw new IllegalStateException("daily_uptake_kg_ha is missing '" + key + "'");
    }

    private void leaching(CalculationContext c) {
        double mineral = Math.max(0, c.get("nOpen") + c.get("appN") + c.get("released"));
        c.put("nAvail", mineral);
        if (in.drainageMm() == null || in.closingWaterMm() == null) {
            c.flag("optionalMissing", List.of("drainage"));
            c.skipV2("n_leaching", "no accepted water balance with drainage for the day: leaching unknown");
            return;
        }
        double water = in.closingWaterMm() + in.drainageMm();
        double fraction = water <= 0 ? 0
                : Math.min(1, Math.max(0, num(in.config(), "k_leach") * in.drainageMm() / water));
        double leached = mineral * fraction;
        c.put("leached", leached).put("leachFraction", fraction).put("nAvail", mineral - leached);
        Map<String, TraceValue> t = new LinkedHashMap<>();
        t.put("N_mineral_avail", value(mineral, null));
        t.put("drainage", new TraceValue(in.drainageMm(), "mm", "water_balance", null));
        t.put("closing_water", new TraceValue(in.closingWaterMm(), "mm", "water_balance", null));
        t.put("k_leach", config("k_leach"));
        c.step("n_leaching", "N_leached = N_mineral_avail * min(1, k_leach * D / (W_close + D))", t, List.of(), r(leached),
                KG_HA);
    }

    private void uptake(CalculationContext c) {
        take(c, "n", "N", c.get("nAvail"), c.get("appN"), c.get("demandN"));
        take(c, "p", "P", c.get("pOpen") + c.get("appP") + c.get("pIn"), c.get("appP"), c.get("demandP"));
        take(c, "k", "K", c.get("kOpen") + c.get("appK") + c.get("kIn"), c.get("appK"), c.get("demandK"));
    }

    private void take(CalculationContext c, String key, String label, double available, double mineral, double demand) {
        double actual = Math.min(Math.max(0, available), demand), shortfall = Math.max(0, demand - available);
        double close = Math.max(0, available - actual);
        c.put(key + "Uptake", actual).put(key + "Shortfall", shortfall).put(key + "Close", close);
        Map<String, TraceValue> t = new LinkedHashMap<>();
        t.put("available", value(available, null));
        t.put("applied_mineral", value(mineral, "block_nutrient_entries"));
        t.put("demand", value(demand, "calc_config_versions"));
        t.put("actual_uptake", value(actual, null));
        t.put("uptake_shortfall", value(shortfall, null));
        c.step("uptake_" + label, "uptake = min(available, demand) ; shortfall = max(0, demand - available) ; "
                + "close = available - uptake", t, List.of(), r(close), KG_HA);
    }

    private void status(CalculationContext c) {
        List<String> below = new ArrayList<>(), unmet = new ArrayList<>();
        for (String key : List.of("n", "p", "k")) {
            if (c.get(key + "Close") < num(in.config(), "min_" + key + "_kg_ha")) below.add(key.toUpperCase());
            if (r(c.get(key + "Shortfall")) > 0) unmet.add(key.toUpperCase());
        }
        boolean deficit = !below.isEmpty() || !unmet.isEmpty();
        double warn = num(in.config(), "leach_warn_kg_ha");
        boolean leachLoss = c.has("leached") && c.get("leached") > warn;
        Map<String, TraceValue> t = new LinkedHashMap<>();
        t.put("min_n", config("min_n_kg_ha"));
        t.put("min_p", config("min_p_kg_ha"));
        t.put("min_k", config("min_k_kg_ha"));
        t.put("leach_warn", config("leach_warn_kg_ha"));
        List<String> codes = new ArrayList<>();
        if (deficit) codes.add(DEFICIT);
        if (leachLoss) codes.add(LEACH_LOSS);
        c.step("nutrient_status", "deficit when a closing pool is below its minimum or a shortfall > 0 ; "
                + "leach loss when N_leached > leach_warn", t, codes, below.size() + unmet.size(), "count");
        if (deficit) {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("belowMinimum", below);
            d.put("unmetDemand", unmet);
            for (String key : List.of("n", "p", "k")) d.put(key + "CloseKgHa", r(c.get(key + "Close")));
            c.alert(new AlertDraft(DEFICIT, AlertDraft.WARNING, "Soil nutrient deficit: "
                    + String.join(", ", new LinkedHashSet<>(concat(below, unmet)))
                    + " below the minimum or short of crop demand.", d));
        }
        if (leachLoss) {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("nLeachedKgHa", r(c.get("leached")));
            d.put("leachWarnKgHa", warn);
            d.put("drainageMm", in.drainageMm());
            c.alert(new AlertDraft(LEACH_LOSS, AlertDraft.WARNING, "About " + r(c.get("leached"))
                    + " kg/ha of nitrogen was leached below the root zone.", d));
        }
    }

    private static List<String> concat(List<String> a, List<String> b) {
        List<String> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    private static TraceValue value(double v, String source) {
        return new TraceValue(r(v), KG_HA, source, null);
    }

    private TraceValue config(String key) {
        return new TraceValue(num(in.config(), key), "-", "calc_config_versions", "placeholder");
    }

    private static TraceValue config(double demand) {
        return new TraceValue(demand, "kg/ha/day", "calc_config_versions", "placeholder");
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        boolean ok = !c.isHalted();
        Map<String, Object> out = new LinkedHashMap<>();
        Set<String> evaluated = new LinkedHashSet<>();
        if (ok) {
            for (String key : List.of("n", "p", "k")) {
                String label = key.toUpperCase();
                out.put(key + "OpenKgHa", r(c.get(key + "Open")));
                out.put(key + "CloseKgHa", r(c.get(key + "Close")));
                out.put("demand" + label + "KgHa", r(c.get("demand" + label)));
                out.put("actualUptake" + label + "KgHa", r(c.get(key + "Uptake")));
                out.put("shortfall" + label + "KgHa", r(c.get(key + "Shortfall")));
            }
            out.put("nOrgOpenKgHa", c.has("orgOpen") ? r(c.get("orgOpen")) : null);
            out.put("nOrgCloseKgHa", c.has("orgClose") ? r(c.get("orgClose")) : null);
            out.put("nReleasedKgHa", r(c.get("released")));
            out.put("nLeachedKgHa", c.has("leached") ? r(c.get("leached")) : null);
            out.put("leachFraction", c.has("leachFraction") ? r(c.get("leachFraction")) : null);
            out.put("creditNKgHa", r(c.get("creditN")));
            out.put("creditPKgHa", r(c.get("creditP")));
            out.put("creditKKgHa", r(c.get("creditK")));
            out.put("appliedNKgHa", r(c.get("appN")));
            out.put("appliedPKgHa", r(c.get("appP")));
            out.put("appliedKKgHa", r(c.get("appK")));
            // without drainage N may be too high: a deficit may still be raised, never closed
            if (c.has("leached")) {
                evaluated.add(DEFICIT);
                evaluated.add(LEACH_LOSS);
            } else if (c.alerts().stream().anyMatch(a -> DEFICIT.equals(a.code()))) {
                evaluated.add(DEFICIT);
            }
        }
        Map<String, Object> flags = new LinkedHashMap<>(c.flags());
        flags.put("alertCodes", c.alerts().stream().map(AlertDraft::code).distinct().toList());
        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", ok);
        completeness.put("missing", c.flags().getOrDefault("missingInputs", List.of()));
        completeness.put("optionalMissing", c.flags().getOrDefault("optionalMissing", List.of()));
        return new TelemetryResult(ok ? TelemetryResult.ACCEPTED : TelemetryResult.INCOMPLETE, out, flags, completeness,
                evaluated);
    }
}
