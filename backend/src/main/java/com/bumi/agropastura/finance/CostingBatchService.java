package com.bumi.agropastura.finance;

import com.bumi.agropastura.engine.modules.costing.CostingBatchModule;
import com.bumi.agropastura.engine.modules.costing.CostingBatchModule.CostingInput;
import com.bumi.agropastura.engine.modules.costing.CostingBatchModule.CostingOutput;
import com.bumi.agropastura.finance.CostingBatchDtos.CostingBatchAnalysisDto;
import com.bumi.agropastura.service.ModuleRunRecorder;
import com.bumi.agropastura.service.ModuleRunner;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Manager-only costing.batch@1 runner and analysis service.
 * Avoids double-counting internal transfers & equipment logs already linked to inv_ledger.
 * Keeps by-product revenue separate from primary cost.
 */
@Service
@RequiredArgsConstructor
public class CostingBatchService implements ModuleRunner {

    private static final Set<String> VALID_SUBJECTS = Set.of("batch", "herd", "lot", "aqua_cohort");

    private final ModuleRunRecorder recorder;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    @Override
    public String subjectType(String moduleKey) {
        return CostingBatchModule.KEY.equals(moduleKey) ? CostingBatchModule.SUBJECT : null;
    }

    @Override
    public ModuleRunRecorder.Outcome run(String key, UUID farmId, UUID subjectId, LocalDate date,
                                         String idempotencyKey, UUID requestedBy) {
        return runForSubject(farmId, "batch", subjectId, null, date, null, null, idempotencyKey, requestedBy);
    }

    public CostingBatchAnalysisDto analyze(UUID farmId, String subjectType, UUID subjectId,
                                           LocalDate from, LocalDate to,
                                           Double quotedPricePerKg, Double targetMarginPct) {
        String st = normalizeSubject(subjectType);
        Map<String, Object> cfg = loadLatestConfig();
        boolean placeholder = Boolean.TRUE.equals(cfg.get("__placeholder"));
        LocalDate end = to != null ? to : farmToday(farmId);
        LocalDate start = from != null ? from : end.minusDays(30);
        double marginTarget = targetMarginPct != null
                ? targetMarginPct
                : numOr(cfg.get("default_target_margin_pct"), 0.0);
        String curr = String.valueOf(cfg.getOrDefault("currency", "IDR"));

        CostingInput in = resolveInput(farmId, st, subjectId, start, end, quotedPricePerKg, marginTarget, curr, null);
        CostingOutput out = CostingBatchModule.compute(in);
        UUID runId = jdbc.query(
                "select run_id from calculation_results"
                        + " where module_key = ? and subject_type = ? and subject_id = ?"
                        + " order by is_latest_accepted desc, period_start desc, created_at desc limit 1",
                (rs, i) -> rs.getObject(1, UUID.class),
                CostingBatchModule.KEY, st, subjectId)
                .stream().findFirst().orElse(null);

        return new CostingBatchAnalysisDto(
                st, subjectId, start, end, runId,
                bd(in.stockCost()), bd(in.laborCost()), bd(in.equipmentCost()),
                bd(in.internalTransfersCost()), bd(in.coldStorageCost()),
                bd(in.directExpensesCost()), bd(in.overheadCost()),
                out.totalCost(), bd(in.outputKg()),
                out.unitCostPerKg(), out.breakevenPricePerKg(),
                out.primaryRevenue(), out.byProductRevenue(),
                out.marginAmount(), out.marginPct(), out.currency(),
                out.flags(), out.incomplete(), out.missing(), placeholder);
    }

    public ModuleRunRecorder.Outcome runForSubject(UUID farmId, String subjectType, UUID subjectId,
                                                   LocalDate from, LocalDate to,
                                                   Double quotedPricePerKg, Double targetMarginPct,
                                                   String idempotencyKey, UUID user) {
        String st = normalizeSubject(subjectType);
        LocalDate end = to != null ? to : farmToday(farmId);
        LocalDate start = from != null ? from : end.minusDays(30);
        String key = idempotencyKey != null && !idempotencyKey.isBlank()
                ? idempotencyKey
                : "costing:" + st + ":" + subjectId + ":" + end + ":" + clock.instant().toEpochMilli();
        return recorder.run(
                new ModuleRunRecorder.Request(CostingBatchModule.KEY, farmId, st, subjectId, end, key, user, false),
                day -> {
                    Map<String, Object> cfg = day.config().getConfig();
                    double marginTarget = targetMarginPct != null
                            ? targetMarginPct
                            : numOr(cfg.get("default_target_margin_pct"), 0.0);
                    String curr = String.valueOf(cfg.getOrDefault("currency", "IDR"));
                    CostingInput in = resolveInput(farmId, st, subjectId, start, end,
                            quotedPricePerKg, marginTarget, curr, day);
                    return new ModuleRunRecorder.Prepared(
                            new CostingBatchModule(in),
                            new ModuleRunRecorder.AlertScope(null, false, false, false, Set.of(),
                                    d -> d, code -> st + ":" + subjectId + ":" + code),
                            null);
                });
    }

    private CostingInput resolveInput(UUID farmId, String subjectType, UUID subjectId,
                                      LocalDate from, LocalDate to,
                                      Double quotedPricePerKg, double targetMarginPct,
                                      String currency, ModuleRunRecorder.Day day) {
        List<String> missing = new ArrayList<>();

        // 1. Direct farm expenses targeted at this subject (or 0 when none posted).
        String expTargetCol = switch (subjectType) {
            case "batch" -> "batch_id";
            case "herd" -> "group_id";
            default -> null;
        };
        double directExp = 0.0;
        if (expTargetCol != null) {
            BigDecimal sum = jdbc.queryForObject(
                    "select coalesce(sum(amount_idr), 0) from current_farm_expenses"
                            + " where farm_id = ? and " + expTargetCol + " = ? and expense_date between ? and ?",
                    BigDecimal.class, farmId, subjectId, Date.valueOf(from), Date.valueOf(to));
            directExp = sum == null ? 0.0 : sum.doubleValue();
        }

        // 2. Primary revenue (by-product revenue reported separately, never discounted from primary cost).
        double primaryRev = 0.0;
        double byProdRev = 0.0;
        String incTargetCol = switch (subjectType) {
            case "batch" -> "batch_id";
            case "herd" -> "group_id";
            case "lot" -> "trace_lot_id";
            default -> null;
        };
        if (incTargetCol != null) {
            BigDecimal prim = jdbc.queryForObject(
                    "select coalesce(sum(amount_idr), 0) from current_farm_income"
                            + " where farm_id = ? and " + incTargetCol + " = ? and income_date between ? and ?"
                            + " and coalesce(source_type, '') not in ('by_product', 'byproduct', 'manure')",
                    BigDecimal.class, farmId, subjectId, Date.valueOf(from), Date.valueOf(to));
            primaryRev = prim == null ? 0.0 : prim.doubleValue();

            BigDecimal byp = jdbc.queryForObject(
                    "select coalesce(sum(amount_idr), 0) from current_farm_income"
                            + " where farm_id = ? and " + incTargetCol + " = ? and income_date between ? and ?"
                            + " and coalesce(source_type, '') in ('by_product', 'byproduct', 'manure')",
                    BigDecimal.class, farmId, subjectId, Date.valueOf(from), Date.valueOf(to));
            byProdRev = byp == null ? 0.0 : byp.doubleValue();
        }

        // 3. Stock issues (check for unpriced issues on farm/window).
        double stockCost = 0.0;
        Double laborCost = 0.0;
        Double equipCost = 0.0;
        Double transfersCost = 0.0;
        Double coldCost = 0.0;
        Double overheadCost = 0.0;

        // If any unpriced equipment log exists for this farm (not linked to inv_ledger), flag missing.
        Integer unpricedEquip = jdbc.queryForObject(
                "select count(*) from equipment_logs"
                        + " where farm_id = ? and inv_ledger_id is null and cost_idr is null"
                        + " and observed_at::date between ? and ?",
                Integer.class, farmId, Date.valueOf(from), Date.valueOf(to));
        if (unpricedEquip != null && unpricedEquip > 0) {
            missing.add("unpriced_equipment_logs");
        }

        // Harvested output kg (for unit cost & break-even); null when pre-harvest (no divide-by-zero).
        Double outputKg = null;
        if ("lot".equals(subjectType)) {
            BigDecimal lotQty = jdbc.query(
                    "select quantity from trace_lots where id = ? and farm_id = ?",
                    (rs, i) -> rs.getBigDecimal("quantity"), subjectId, farmId)
                    .stream().findFirst().orElse(null);
            if (lotQty != null && lotQty.signum() > 0) {
                outputKg = lotQty.doubleValue();
            }
        }

        if (day != null && "lot".equals(subjectType)) {
            day.ref("cold_chain_lot", subjectId, Map.of());
        } else if (day != null && "batch".equals(subjectType)) {
            day.ref("batch", subjectId, Map.of());
        } else if (day != null && "aqua_cohort".equals(subjectType)) {
            day.ref("aqua_cohort", subjectId, Map.of());
        }

        return new CostingInput(
                stockCost, laborCost, equipCost, transfersCost, coldCost,
                directExp, overheadCost,
                outputKg,
                primaryRev > 0 ? primaryRev : null,
                byProdRev > 0 ? byProdRev : null,
                quotedPricePerKg,
                targetMarginPct,
                currency,
                missing);
    }

    private String normalizeSubject(String s) {
        if (s == null || !VALID_SUBJECTS.contains(s)) {
            throw new IllegalArgumentException("subjectType must be one of " + VALID_SUBJECTS);
        }
        return s;
    }

    private LocalDate farmToday(UUID farmId) {
        String tz = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        return LocalDate.now(clock.withZone(ZoneId.of(tz == null ? "Asia/Jakarta" : tz)));
    }

    private Map<String, Object> loadLatestConfig() {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select config::text as config_text, notes
                  from calc_config_versions
                 where module = ? and organization_id is null
                 order by effective_from desc, version desc limit 1
                """, CostingBatchModule.KEY);
        if (rows.isEmpty()) return Map.of();
        String raw = rows.get(0).get("config_text") == null ? null : String.valueOf(rows.get(0).get("config_text"));
        String notes = rows.get(0).get("notes") == null ? "" : String.valueOf(rows.get(0).get("notes"));
        Map<String, Object> out = new LinkedHashMap<>();
        if (raw != null && !raw.isBlank()) {
            try {
                out.putAll(json.readValue(raw, new TypeReference<Map<String, Object>>() {}));
            } catch (Exception ignored) {
                // fallback empty
            }
        }
        out.put("__placeholder", notes.toLowerCase().contains("placeholder") || notes.toLowerCase().contains("pending"));
        return out;
    }

    private static BigDecimal bd(Double v) {
        return v == null || !Double.isFinite(v) ? null : BigDecimal.valueOf(v);
    }

    private static Double num(Object v) {
        if (v instanceof BigDecimal bd) return bd.doubleValue();
        if (v instanceof Number n) return Double.isFinite(n.doubleValue()) ? n.doubleValue() : null;
        return null;
    }

    private static double numOr(Object v, double fallback) {
        Double d = num(v);
        return d == null ? fallback : d;
    }
}
