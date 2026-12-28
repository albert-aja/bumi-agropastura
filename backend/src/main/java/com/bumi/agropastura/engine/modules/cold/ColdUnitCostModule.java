package com.bumi.agropastura.engine.modules.cold;

import com.bumi.agropastura.engine.CalculationContext;
import com.bumi.agropastura.engine.FormulaStep;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryResult;
import com.bumi.agropastura.engine.trace.TraceValue;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * cold.unit_cost@1: daily mass-day cold-room cost allocation across active lots.
 * Empty room returns fixed cost with lotAllocations=[] (no divide-by-zero).
 * Missing kWh or tariff returns incomplete. Pure engine: zero DB/clock/network.
 */
public class ColdUnitCostModule extends TelemetryModule {

    public static final String KEY = "cold.unit_cost";
    public static final String SUBJECT = "cold_room";

    public static final String FLAG_ROOM_EMPTY = "COLD_ROOM_EMPTY";

    public record LotMass(String lotId, double openingMassKg) {}

    public record UnitCostInput(
            Double kwhDay,
            Double tariffPerKwh,
            double maintenancePerDay,
            double laborPerDay,
            String currency,
            List<LotMass> activeLots) {}

    public record LotAllocation(
            String lotId,
            BigDecimal openingMassKg,
            BigDecimal massSharePct,
            BigDecimal allocatedCost,
            BigDecimal costPerKgDay) {}

    public record UnitCostOutput(
            BigDecimal energyCost,
            BigDecimal maintenanceCost,
            BigDecimal laborCost,
            BigDecimal totalDailyCost,
            BigDecimal totalMassKg,
            BigDecimal avgCostPerKgDay,
            String currency,
            List<LotAllocation> lotAllocations,
            List<String> flags,
            List<String> missing,
            boolean incomplete) {}

    private final UnitCostInput in;
    private UnitCostOutput out;

    public ColdUnitCostModule(UnitCostInput in) {
        this.in = in;
    }

    @Override
    public String name() {
        return KEY;
    }

    public static UnitCostOutput compute(UnitCostInput in) {
        String curr = in.currency() == null || in.currency().isBlank() ? "IDR" : in.currency();
        List<String> missing = new ArrayList<>();
        if (in.kwhDay() == null) missing.add("kwh_day");
        if (in.tariffPerKwh() == null) missing.add("tariff_per_kwh");
        if (!missing.isEmpty()) {
            return new UnitCostOutput(null, bd(in.maintenancePerDay(), 2), bd(in.laborPerDay(), 2),
                    null, null, null, curr, List.of(), List.of(), List.copyOf(missing), true);
        }

        double energyCost = in.kwhDay() * in.tariffPerKwh();
        double maint = Math.max(0.0, in.maintenancePerDay());
        double labor = Math.max(0.0, in.laborPerDay());
        double totalDay = energyCost + maint + labor;

        double totalMass = 0.0;
        if (in.activeLots() != null) {
            for (LotMass l : in.activeLots()) {
                if (l.openingMassKg() > 0) totalMass += l.openingMassKg();
            }
        }

        if (totalMass <= 0.0) {
            return new UnitCostOutput(
                    bd(energyCost, 2), bd(maint, 2), bd(labor, 2), bd(totalDay, 2),
                    BigDecimal.ZERO.setScale(3, RoundingMode.HALF_UP), null, curr,
                    List.of(), List.of(FLAG_ROOM_EMPTY), List.of(), false);
        }

        List<LotAllocation> allocs = new ArrayList<>();
        double avgPerKg = totalDay / totalMass;
        for (LotMass l : in.activeLots()) {
            if (l.openingMassKg() <= 0) continue;
            double share = l.openingMassKg() / totalMass;
            double alloc = totalDay * share;
            allocs.add(new LotAllocation(
                    l.lotId(),
                    bd(l.openingMassKg(), 3),
                    bd(share * 100.0, 2),
                    bd(alloc, 2),
                    bd(avgPerKg, 4)));
        }

        return new UnitCostOutput(
                bd(energyCost, 2), bd(maint, 2), bd(labor, 2), bd(totalDay, 2),
                bd(totalMass, 3), bd(avgPerKg, 4), curr,
                List.copyOf(allocs), List.of(), List.of(), false);
    }

    @Override
    public List<FormulaStep> steps() {
        return List.of(
                step("daily_cost", this::stepDailyCost),
                step("mass_day_allocation", this::stepAllocation));
    }

    private void stepDailyCost(CalculationContext c) {
        out = compute(in);
        if (out.incomplete()) {
            c.skipV2("daily_cost", "missing: " + String.join(", ", out.missing()));
            return;
        }
        c.step("daily_cost", "C_day = kwh_day * tariff_per_kwh + maintenance_per_day + labor_per_day",
                Map.of("kwh_day", TraceValue.of(in.kwhDay(), "kWh"),
                        "tariff_per_kwh", TraceValue.of(in.tariffPerKwh(), out.currency() + "/kWh")),
                out.flags(), out.totalDailyCost().doubleValue(), out.currency());
    }

    private void stepAllocation(CalculationContext c) {
        if (out.incomplete()) {
            c.skipV2("mass_day_allocation", "incomplete cost inputs");
            return;
        }
        if (out.totalMassKg().signum() == 0) {
            c.skipV2("mass_day_allocation", "cold room empty; fixed cost retained with no lot allocations");
            return;
        }
        c.step("mass_day_allocation", "avg_cost_per_kg_day = total_daily_cost / total_opening_mass_kg",
                Map.of("total_mass_kg", TraceValue.of(out.totalMassKg().doubleValue(), "kg")),
                List.of(), out.avgCostPerKgDay().doubleValue(), out.currency() + "/kg/d");
    }

    @Override
    public TelemetryResult resultOf(CalculationContext c) {
        UnitCostOutput res = out != null ? out : compute(in);
        Map<String, Object> outputs = new LinkedHashMap<>();
        outputs.put("energyCost", res.energyCost());
        outputs.put("maintenanceCost", res.maintenanceCost());
        outputs.put("laborCost", res.laborCost());
        outputs.put("totalDailyCost", res.totalDailyCost());
        outputs.put("totalMassKg", res.totalMassKg());
        outputs.put("avgCostPerKgDay", res.avgCostPerKgDay());
        outputs.put("currency", res.currency());

        Map<String, Object> flags = new LinkedHashMap<>();
        flags.put("alertCodes", res.flags());

        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("complete", !res.incomplete());
        completeness.put("missing", res.missing());
        completeness.put("resultQuality", res.incomplete() ? "incomplete" : "measured");

        return new TelemetryResult(
                res.incomplete() ? TelemetryResult.INCOMPLETE : TelemetryResult.ACCEPTED,
                outputs, flags, completeness, Set.of());
    }

    private static BigDecimal bd(double v, int scale) {
        return BigDecimal.valueOf(v).setScale(scale, RoundingMode.HALF_UP);
    }
}
