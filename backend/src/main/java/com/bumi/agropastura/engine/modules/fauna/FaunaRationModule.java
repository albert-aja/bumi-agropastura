package com.bumi.agropastura.engine.modules.fauna;

import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.engine.trace.TraceValue;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * fauna.ration@1: one herd and one farm-local day. Heat-adjusted expected feed against logged feed, days of feed left
 * in stock, and feed conversion. A day without a logged feeding is missing, never 0 kg. Advisory only: nothing here
 * feeds animals, controls equipment or diagnoses them.
 */
public class FaunaRationModule extends TelemetryModule {

    public static final String KEY = "fauna.ration";
    public static final String APPETITE = "APPETITE_DROP_ALERT";
    public static final String STOCK = "FEED_INVENTORY_LOW";
    public static final String FCR = "FCR_DEGRADED";

    /** Pen heat of a day, from fauna.thi@1. UNMEASURED counts like NORMAL but is named in the trace. */
    public enum Heat { CRITICAL, MILD, NORMAL, UNMEASURED }

    /** One farm-local day of the window. {@code actualKg} null = not logged or not readable ({@code note}). */
    public record DayInput(LocalDate date, long headCount, double kgPerHead, Heat heat, Double actualKg, String note,
                           double stageFactor) {
        /** A day of fauna.ration@1 and @2: no pregnancy or lactation feed factor. */
        public DayInput(LocalDate date, long headCount, double kgPerHead, Heat heat, Double actualKg, String note) {
            this(date, headCount, kgPerHead, heat, actualKg, note, 1.0);
        }
    }

    public record Item(String itemId, String itemCode, double kgPerHeadDay) {}

    /** Usable stock of a ration item and what all herds of the farm need of it a day. */
    public record Stock(String itemId, String itemCode, double availableKg, double dailyNeedKg) {}

    /** First and last group weighing day of the FCR window and the feed logged between them. */
    public record Gain(LocalDate firstDay, LocalDate lastDay, Double firstAvgKg, Double lastAvgKg, Double meanHeads,
                       Double feedKg, boolean everyDayLogged) {}

    public record RationConfig(int windowDays, int consecutiveDays, double dropRatio, double mildFactor,
                               double criticalFactor, double runwayWarnDays, double runwayCriticalDays,
                               int fcrWindowDays, int fcrMinSpanDays, Map<String, Double> maxFcr) {
        public static RationConfig from(Map<String, Object> c) {
            if (!(c.get("species_max_fcr") instanceof Map<?, ?> m)) {
                throw new IllegalStateException("calc_config_versions.config is missing 'species_max_fcr'");
            }
            Map<String, Double> max = new TreeMap<>();
            @SuppressWarnings("unchecked")
            Map<String, Object> limits = (Map<String, Object>) m;
            limits.keySet().forEach(species -> max.put(species, num(limits, species)));
            int window = whole(c, "appetite_window_days"), consecutive = whole(c, "appetite_consecutive_days");
            if (consecutive < 1 || window < consecutive) {
                throw new IllegalStateException("need 1 <= appetite_consecutive_days <= appetite_window_days");
            }
            return new RationConfig(window, consecutive, num(c, "appetite_drop_ratio"),
                    num(c, "thi_mild_intake_factor"), num(c, "thi_critical_intake_factor"),
                    num(c, "feed_runway_warn_days"), num(c, "feed_runway_critical_days"),
                    whole(c, "fcr_window_days"), whole(c, "fcr_min_span_days"), max);
        }
    }

    /**
     * @param headCount  head on the calculated day
     * @param window     days up to and including the calculated day, oldest first
     * @param items      ration plan in force on the calculated day
     * @param stock      null when this run may not judge stock ({@code stockSkipReason} says why)
     * @param gain       null when the window has no two weighing days
     */
    public record RationInput(String species, long headCount, boolean dayClosed, List<DayInput> window,
                              List<Item> items, List<Stock> stock, String stockSkipReason, Gain gain,
                              RationConfig config, String thresholdKey, String harvestMode, String noFeedReason) {
        public RationInput(String species, long headCount, boolean dayClosed, List<DayInput> window,
                           List<Item> items, List<Stock> stock, String stockSkipReason, Gain gain,
                           RationConfig config, String thresholdKey, String harvestMode) {
            this(species, headCount, dayClosed, window, items, stock, stockSkipReason, gain, config,
                    thresholdKey, harvestMode, null);
        }

        public RationInput(String species, long headCount, boolean dayClosed, List<DayInput> window,
                           List<Item> items, List<Stock> stock, String stockSkipReason, Gain gain,
                           RationConfig config) {
            this(species, headCount, dayClosed, window, items, stock, stockSkipReason, gain, config, null, null, null);
        }

        public RationInput {
            window = List.copyOf(window);
            items = List.copyOf(items);
        }

        DayInput today() {
            return window.get(window.size() - 1);
        }

        String limitKey() {
            return thresholdKey != null ? thresholdKey : species;
        }
    }

    private final RationInput in;
    private final Set<String> evaluated = new LinkedHashSet<>();
    private final List<Map<String, Object>> days = new ArrayList<>();
    private final List<Map<String, Object>> stockRows = new ArrayList<>();
    private Double baseKg, factor, expectedKg, fcr, runwayDays;

    public FaunaRationModule(RationInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(intake(), appetite(), runway(), conversion());
    }

    private double factorOf(Heat heat) {
        return switch (heat) {
            case CRITICAL -> in.config().criticalFactor();
            case MILD -> in.config().mildFactor();
            default -> 1.0;
        };
    }

    /** Null when the day had no animals or no plan: nothing to compare the log against. */
    private Double expectedOf(DayInput d) {
        double kg = d.headCount() * d.kgPerHead() * factorOf(d.heat()) * d.stageFactor();
        return kg > 0 ? kg : null;
    }

    private FormulaStep intake() {
        return step("expected_intake", ctx -> {
            evaluated.clear();
            if (in.noFeedReason() != null) {
                // colony / filter-feeder herds have no ration: never emit appetite, runway or FCR alerts
                baseKg = 0.0;
                expectedKg = 0.0;
                evaluated.addAll(List.of(APPETITE, STOCK, FCR));
                ctx.halt(in.noFeedReason());
                return;
            }
            if (in.headCount() <= 0) {
                baseKg = 0.0;
                expectedKg = 0.0;
                evaluated.addAll(List.of(APPETITE, STOCK, FCR));
                ctx.step("head_count", "head on the day", Map.of(), List.of(), 0, "head");
                ctx.halt("herd is empty");
                return;
            }
            if (!in.config().maxFcr().containsKey(in.limitKey())) {
                incomplete(ctx, "no ration thresholds for species " + in.limitKey());
                return;
            }
            if (in.items().isEmpty()) {
                incomplete(ctx, "no active ration plan");
                return;
            }
            DayInput today = in.today();
            double perHead = in.items().stream().mapToDouble(Item::kgPerHeadDay).sum();
            baseKg = in.headCount() * perHead;
            factor = factorOf(today.heat());
            expectedKg = baseKg * factor * today.stageFactor();
            ctx.step("base_feed", "headCount · Σ kg_per_head_per_day", Map.of(
                    "headCount", value(in.headCount(), "head", "livestock_events"),
                    "kgPerHead", value(perHead, "kg/head/day", "lvs_ration_plans")), List.of(), r(baseKg), "kg");
            if (today.heat() == Heat.UNMEASURED) ctx.skipV2("pen_heat", "no fauna.thi result for the pen: factor 1.0");
            boolean staged = today.stageFactor() != 1.0;
            ctx.step("expected_feed", staged ? "baseFeed · f_temp · f_stage" : "baseFeed · f_temp",
                    staged ? Map.of("f_temp", value(factor, "-", "calc_config"),
                            "f_stage", value(today.stageFactor(), "-", "calc_config"))
                            : Map.of("f_temp", value(factor, "-", "calc_config")),
                    today.heat() == Heat.NORMAL ? List.of() : List.of("HEAT_" + today.heat()), r(expectedKg), "kg");
        });
    }

    private FormulaStep appetite() {
        return step("appetite", ctx -> {
            days.clear();
            List<DayInput> logged = new ArrayList<>();
            for (DayInput d : in.window()) {
                Double expected = expectedOf(d);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("date", d.date().toString());
                row.put("expectedKg", expected == null ? null : r(expected));
                row.put("actualKg", d.actualKg() == null ? null : r(d.actualKg()));
                if (d.actualKg() == null) {
                    String why = d.note() == null ? "no feeding logged" : d.note();
                    row.put("missing", why);
                    ctx.skipV2("feed[" + d.date() + "]", why);
                } else if (expected != null) {
                    logged.add(d);
                }
                days.add(row);
            }
            if (!in.dayClosed()) {
                ctx.skipV2("appetite", "the day is not over");
                return;
            }
            DayInput today = in.today();
            if (today.actualKg() == null || expectedOf(today) == null) {
                ctx.skipV2("appetite", "no comparable feeding on " + today.date());
                return;
            }
            int need = in.config().consecutiveDays();
            if (logged.size() < need) {
                ctx.skipV2("appetite", "fewer than " + need + " logged days in the window");
                return;
            }
            List<DayInput> latest = logged.subList(logged.size() - need, logged.size());
            boolean low = latest.stream().allMatch(this::isLow);
            if (low) {
                evaluated.add(APPETITE);
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("days", latest.stream().map(x -> x.date().toString()).toList());
                d.put("actualKg", r(today.actualKg()));
                d.put("expectedKg", r(expectedOf(today)));
                d.put("dropRatio", in.config().dropRatio());
                ctx.alert(new AlertDraft(APPETITE, AlertDraft.WARNING, "Feed intake below "
                        + Math.round(in.config().dropRatio() * 100) + "% of the plan on " + need
                        + " logged days in a row: check the animals, feed and water. Advisory only, not a diagnosis.", d));
            } else if (!isLow(today)) {
                evaluated.add(APPETITE);
            }
            ctx.step("low_days", "actual < drop_ratio · expected on each of the latest logged days",
                    Map.of("drop_ratio", value(in.config().dropRatio(), "-", "calc_config")),
                    low ? List.of(APPETITE) : List.of(), latest.stream().filter(this::isLow).count(), "days");
        });
    }

    private boolean isLow(DayInput d) {
        return d.actualKg() < in.config().dropRatio() * expectedOf(d);
    }

    private FormulaStep runway() {
        return step("feed_runway", ctx -> {
            stockRows.clear();
            runwayDays = null;
            if (in.stock() == null) {
                ctx.skipV2("feed_runway", in.stockSkipReason());
                return;
            }
            evaluated.add(STOCK);
            List<Map<String, Object>> low = new ArrayList<>();
            for (Stock s : in.stock()) {
                if (!(s.dailyNeedKg() > 0)) continue;
                double available = Math.max(0, s.availableKg());
                double days = available / s.dailyNeedKg();
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("itemId", s.itemId());
                row.put("itemCode", s.itemCode());
                row.put("availableKg", r(available));
                row.put("dailyNeedKg", r(s.dailyNeedKg()));
                row.put("runwayDays", r(days));
                stockRows.add(row);
                if (days < in.config().runwayWarnDays()) low.add(row);
                if (runwayDays == null || days < runwayDays) runwayDays = days;
                ctx.step("runway[" + s.itemCode() + "]", "available_kg / farm_daily_need_kg", Map.of(
                        "availableKg", value(available, "kg", "inv_ledger"),
                        "dailyNeedKg", value(s.dailyNeedKg(), "kg/day", "lvs_ration_plans")),
                        days < in.config().runwayWarnDays() ? List.of(STOCK) : List.of(), r(days), "days");
            }
            if (low.isEmpty()) return;
            low.sort(Comparator.comparingDouble(row -> (Double) row.get("runwayDays")));
            Map<String, Object> worst = low.get(0);
            double days = (Double) worst.get("runwayDays");
            Map<String, Object> details = new LinkedHashMap<>(worst);
            details.put("items", List.copyOf(low));
            ctx.alert(new AlertDraft(STOCK,
                    days < in.config().runwayCriticalDays() ? AlertDraft.CRITICAL : AlertDraft.WARNING,
                    "Feed " + worst.get("itemCode") + " covers about " + days + " days: plan a delivery.", details));
        });
    }

    private FormulaStep conversion() {
        return step("feed_conversion", ctx -> {
            fcr = null;
            String why = fcrBlocker();
            if (why != null) {
                ctx.skipV2("fcr", why);
                return;
            }
            Gain g = in.gain();
            double gainKg = (g.lastAvgKg() - g.firstAvgKg()) * g.meanHeads();
            fcr = g.feedKg() / gainKg;
            double max = in.config().maxFcr().get(in.limitKey());
            boolean over = fcr > max;
            // missing feed days only make the ratio look better: enough to raise, never enough to clear
            if (over || g.everyDayLogged()) evaluated.add(FCR);
            ctx.step("fcr", "feed_kg / ((last_avg_kg - first_avg_kg) · mean_heads)", Map.of(
                    "feedKg", value(g.feedKg(), "kg", "livestock_events"),
                    "gainKg", value(gainKg, "kg", "livestock_events"),
                    "maxFcr", value(max, "-", "calc_config")),
                    over ? List.of(FCR) : g.everyDayLogged() ? List.of() : List.of("FEED_DAYS_MISSING"), r(fcr), "-");
            if (!over) return;
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("fcr", r(fcr));
            d.put("maxFcr", max);
            d.put("from", g.firstDay().toString());
            d.put("to", g.lastDay().toString());
            d.put("everyDayLogged", g.everyDayLogged());
            ctx.alert(new AlertDraft(FCR, AlertDraft.WARNING, "Feed conversion " + r(fcr) + " is above the limit "
                    + max + ": review the ration and the weighings. Advisory only, not a diagnosis.", d));
        });
    }

    private String fcrBlocker() {
        Gain g = in.gain();
        if (in.harvestMode() != null && !"terminal".equals(in.harvestMode())) {
            return "weight-gain feed conversion does not fit this herd's purpose";
        }
        if (!in.dayClosed()) return "the day is not over";
        if (g == null || g.firstAvgKg() == null || g.lastAvgKg() == null) return "fewer than two weighing days";
        if (ChronoUnit.DAYS.between(g.firstDay(), g.lastDay()) < in.config().fcrMinSpanDays()) {
            return "weighings span less than " + in.config().fcrMinSpanDays() + " days";
        }
        if (g.meanHeads() == null || !(g.meanHeads() > 0)) return "no animals on the weighing days";
        if (!(g.lastAvgKg() > g.firstAvgKg())) return "no weight gain";
        if (g.feedKg() == null || !(g.feedKg() > 0)) return "no feed logged between the weighings";
        return null;
    }

    private static TraceValue value(double v, String unit, String source) {
        return new TraceValue(v, unit, source, null);
    }

    private static void incomplete(CalculationContext ctx, String why) {
        ctx.flag("status", "DATA_INCOMPLETE");
        ctx.flag("missingInputs", List.of(why));
        ctx.halt(why);
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        boolean ok = !c.flags().containsKey("status");
        DayInput today = in.today();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("headCount", in.headCount());
        out.put("species", in.species());
        if (in.thresholdKey() != null) out.put("thresholdKey", in.thresholdKey());
        out.put("baseFeedKg", baseKg == null ? null : r(baseKg));
        out.put("heatStatus", today.heat().name());
        out.put("heatFactor", factor);
        out.put("expectedFeedKg", expectedKg == null ? null : r(expectedKg));
        out.put("actualFeedKg", today.actualKg() == null ? null : r(today.actualKg()));
        out.put("fcr", fcr == null ? null : r(fcr));
        out.put("runwayDays", runwayDays == null ? null : r(runwayDays));
        out.put("stock", List.copyOf(stockRows));
        out.put("days", List.copyOf(days));

        List<String> fired = c.alerts().stream().map(AlertDraft::code).toList();
        out.put("activeCodes", fired);
        Map<String, Object> flags = new LinkedHashMap<>(c.flags());
        flags.put("alertCodes", fired);
        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", ok);
        completeness.put("missing", c.flags().getOrDefault("missingInputs", List.of()));
        return new TelemetryResult(ok ? TelemetryResult.ACCEPTED : TelemetryResult.INCOMPLETE, out, flags,
                completeness, ok ? evaluated : Set.of());
    }
}
