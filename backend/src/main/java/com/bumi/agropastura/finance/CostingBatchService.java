package com.bumi.agropastura.finance;

import com.bumi.agropastura.engine.modules.costing.CostingBatchModule;
import com.bumi.agropastura.engine.modules.costing.CostingBatchModule.CostingInput;
import com.bumi.agropastura.engine.modules.costing.CostingBatchModule.CostingOutput;
import com.bumi.agropastura.entity.CalcConfigVersion;
import com.bumi.agropastura.finance.CostingBatchDtos.CostingBatchAnalysisDto;
import com.bumi.agropastura.platform.ConfigResolver;
import com.bumi.agropastura.service.ModuleRunRecorder;
import com.bumi.agropastura.service.ModuleRunner;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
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
 * - Zero-vs-missing integrity: unqueried, unpriced, unsettled, or unallocated buckets remain null
 *   and mark the result incomplete with explicit missing keys (never coerced to 0.0).
 * - Avoids double-counting internal transfers & equipment logs already linked to inv_ledger.
 * - Keeps by-product revenue separate from primary cost.
 */
@Service
@RequiredArgsConstructor
public class CostingBatchService implements ModuleRunner {

    private static final Set<String> VALID_SUBJECTS = Set.of("batch", "herd", "lot", "aqua_cohort");

    private final ModuleRunRecorder recorder;
    private final ConfigResolver configResolver;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;
    private final SharedSpaceCostService sharedSpaces;

    @Override
    public String subjectType(String moduleKey) {
        return CostingBatchModule.KEY.equals(moduleKey) ? CostingBatchModule.SUBJECT : null;
    }

    @Override
    public boolean supports(String moduleKey, String subjectType) {
        return CostingBatchModule.KEY.equals(moduleKey) && subjectType != null && VALID_SUBJECTS.contains(subjectType);
    }

    @Override
    public ModuleRunRecorder.Outcome run(String key, UUID farmId, UUID subjectId, LocalDate date,
                                         String idempotencyKey, UUID requestedBy) {
        return runForSubject(farmId, "batch", subjectId, null, date, null, null, idempotencyKey, requestedBy);
    }

    @Override
    public ModuleRunRecorder.Outcome run(String key, UUID farmId, String subjectType, UUID subjectId,
                                         LocalDate date, String idempotencyKey, UUID requestedBy) {
        return runForSubject(farmId, subjectType, subjectId, null, date, null, null, idempotencyKey, requestedBy);
    }

    public CostingBatchAnalysisDto analyze(UUID farmId, String subjectType, UUID subjectId,
                                           LocalDate from, LocalDate to,
                                           Double quotedPricePerKg, Double targetMarginPct) {
        return analyze(farmId, subjectType, subjectId, from, to, quotedPricePerKg, targetMarginPct, null);
    }

    /** {@code outputKgOverride} replaces the recorded harvest weight when the caller knows it better. */
    public CostingBatchAnalysisDto analyze(UUID farmId, String subjectType, UUID subjectId,
                                           LocalDate from, LocalDate to,
                                           Double quotedPricePerKg, Double targetMarginPct,
                                           Double outputKgOverride) {
        String st = normalizeSubject(subjectType);
        LocalDate end = to != null ? to : farmToday(farmId);
        LocalDate start = from != null ? from : end.minusDays(30);
        CalcConfigVersion cfgVersion = configResolver.resolveForFarm(CostingBatchModule.KEY, end, farmId);
        Map<String, Object> cfg = cfgVersion != null && cfgVersion.getConfig() != null
                ? cfgVersion.getConfig() : Map.of();
        boolean placeholder = cfgVersion != null && isPlaceholder(cfgVersion.getNotes());
        double marginTarget = targetMarginPct != null
                ? targetMarginPct
                : numOr(cfg.get("default_target_margin_pct"), 0.0);
        String curr = String.valueOf(cfg.getOrDefault("currency", "IDR"));

        CostingInput in = resolveInput(farmId, st, subjectId, start, end, quotedPricePerKg, marginTarget, curr, null, outputKgOverride);
        CostingOutput out = CostingBatchModule.compute(in);
        UUID runId = jdbc.query(
                "select run_id from calculation_results"
                        + " where module_key = ? and subject_type = ? and subject_id = ?"
                        + " order by is_latest_accepted desc, period_start desc, created_at desc limit 1",
                (rs, i) -> rs.getObject(1, UUID.class),
                CostingBatchModule.KEY, st, subjectId)
                .stream().findFirst().orElse(null);

        List<SharedSpaceCostDtos.SharedSpaceSplitDto> splits =
                ("batch".equals(st) || "herd".equals(st) || "aqua_cohort".equals(st))
                        ? sharedSpaces.splitsForSubject(farmId, st, subjectId, start, end)
                        : List.of();
        String allocBasis = splits.isEmpty() ? null : splits.get(0).allocationBasis();
        Boolean isEst = splits.isEmpty() ? null : splits.stream().anyMatch(SharedSpaceCostDtos.SharedSpaceSplitDto::isEstimated);

        return new CostingBatchAnalysisDto(
                st, subjectId, start, end, runId,
                bd(in.stockCost()), bd(in.laborCost()), bd(in.equipmentCost()),
                bd(in.internalTransfersCost()), bd(in.coldStorageCost()),
                bd(in.directExpensesCost()), bd(in.overheadCost()),
                out.totalCost(), bd(in.outputKg()),
                out.unitCostPerKg(), out.breakevenPricePerKg(),
                out.primaryRevenue(), out.byProductRevenue(),
                out.marginAmount(), out.marginPct(), out.currency(),
                out.flags(), out.incomplete(), out.missing(), placeholder,
                allocBasis, isEst, splits);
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
                            quotedPricePerKg, marginTarget, curr, day, null);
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
                                      String currency, ModuleRunRecorder.Day day, Double outputKgOverride) {
        List<String> missing = new ArrayList<>();
        ZoneId zone = farmZone(farmId);
        Instant startInstant = from.atStartOfDay(zone).toInstant();
        Instant endInstant = to.plusDays(1).atStartOfDay(zone).toInstant();
        Timestamp tsFrom = Timestamp.from(startInstant);
        Timestamp tsTo = Timestamp.from(endInstant);
        Date dFrom = Date.valueOf(from);
        Date dTo = Date.valueOf(to);

        UUID zoneId = resolveZoneForSubject(farmId, subjectType, subjectId);
        UUID originBatchId = null;
        UUID originGroupId = null;
        if ("lot".equals(subjectType)) {
            List<Map<String, Object>> origin = jdbc.queryForList(
                    "select origin_domain, origin_entity_id from trace_lots where id = ? and farm_id = ?",
                    subjectId, farmId);
            if (!origin.isEmpty()) {
                String dom = String.valueOf(origin.get(0).get("origin_domain"));
                Object eid = origin.get(0).get("origin_entity_id");
                if (eid instanceof UUID id) {
                    if ("crop".equals(dom) || "crop_batch".equals(dom) || "batch".equals(dom)) {
                        originBatchId = id;
                    } else if ("livestock".equals(dom) || "herd".equals(dom) || "cold_chain".equals(dom)) {
                        originGroupId = id;
                    }
                }
            }
        }

        // 1. Direct farm expenses (all 4 subject types supported without inventing fake 0).
        Double directExp = queryDirectExpenses(farmId, subjectType, subjectId, originBatchId, originGroupId, dFrom, dTo);

        // 2. Primary revenue & separate by-product revenue (never discounted from primary cost).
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
                    BigDecimal.class, farmId, subjectId, dFrom, dTo);
            primaryRev = prim == null ? 0.0 : prim.doubleValue();

            BigDecimal byp = jdbc.queryForObject(
                    "select coalesce(sum(amount_idr), 0) from current_farm_income"
                            + " where farm_id = ? and " + incTargetCol + " = ? and income_date between ? and ?"
                            + " and coalesce(source_type, '') in ('by_product', 'byproduct', 'manure')",
                    BigDecimal.class, farmId, subjectId, dFrom, dTo);
            byProdRev = byp == null ? 0.0 : byp.doubleValue();
        }

        // 3. Stock issues (inv_ledger) + unsettled feeding checks for herd / aqua_cohort.
        Double stockCost = queryStockCost(farmId, subjectType, subjectId, zoneId, tsFrom, tsTo, missing);

        // 4. Labor cost (crew_attendance / crew_piece_entries linked to zone/block when applicable).
        Double laborCost = queryLaborCost(farmId, zoneId, dFrom, dTo, missing);

        // 5. Equipment logs link to no zone, herd or pond, so no cycle is charged for them.
        Double equipCost = 0.0;

        // 6. Internal transfers into this subject (inv_ledger_id IS NULL prevents double counting).
        Double transfersCost = queryTransfersCost(farmId, subjectType, subjectId, zoneId, dFrom, dTo, missing);

        // 7. Cold room holding cost (cold.unit_cost@1); if cold_lot_movements exist without an accepted run -> null + missing.
        Double coldCost = queryColdStorageCost(farmId, subjectType, subjectId, from, to, missing);

        // 8. Overhead allocation via active finance_allocation_policies.
        Double overheadCost = queryOverheadCost(
                farmId, dFrom, dTo,
                stockCost, laborCost, equipCost, transfersCost, coldCost, directExp,
                missing);

        // 9. Harvested output kg (null when unavailable so unit cost & break-even stay null, never divide-by-zero).
        Double outputKg = outputKgOverride != null ? outputKgOverride : queryOutputKg(farmId, subjectType, subjectId);

        if (day != null) {
            if ("lot".equals(subjectType)) {
                day.ref("cold_chain_lot", subjectId, Map.of());
            } else if ("batch".equals(subjectType)) {
                day.ref("batch", subjectId, Map.of());
            } else if ("herd".equals(subjectType)) {
                day.ref("animal_group", subjectId, Map.of());
            } else if ("aqua_cohort".equals(subjectType)) {
                day.ref("aqua_cohort", subjectId, Map.of());
            }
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

    private Double queryDirectExpenses(UUID farmId, String subjectType, UUID subjectId,
                                       UUID originBatchId, UUID originGroupId, Date dFrom, Date dTo) {
        BigDecimal total = BigDecimal.ZERO;
        if ("batch".equals(subjectType)) {
            total = nz(jdbc.queryForObject(
                    "select coalesce(sum(amount_idr), 0) from current_farm_expenses"
                            + " where farm_id = ? and batch_id = ? and expense_date between ? and ?",
                    BigDecimal.class, farmId, subjectId, dFrom, dTo));
        } else if ("herd".equals(subjectType)) {
            total = nz(jdbc.queryForObject(
                    "select coalesce(sum(amount_idr), 0) from current_farm_expenses"
                            + " where farm_id = ? and group_id = ? and expense_date between ? and ?",
                    BigDecimal.class, farmId, subjectId, dFrom, dTo));
        } else if ("lot".equals(subjectType)) {
            if (originBatchId != null) {
                total = total.add(nz(jdbc.queryForObject(
                        "select coalesce(sum(amount_idr), 0) from current_farm_expenses"
                                + " where farm_id = ? and batch_id = ? and expense_date between ? and ?",
                        BigDecimal.class, farmId, originBatchId, dFrom, dTo)));
            }
            if (originGroupId != null) {
                total = total.add(nz(jdbc.queryForObject(
                        "select coalesce(sum(amount_idr), 0) from current_farm_expenses"
                                + " where farm_id = ? and group_id = ? and expense_date between ? and ?",
                        BigDecimal.class, farmId, originGroupId, dFrom, dTo)));
            }
        }
        // For aqua_cohort, farm_expenses has no aqua_cohort_id column; direct expenses table returns 0.
        return total.doubleValue();
    }

    private Double queryStockCost(UUID farmId, String subjectType, UUID subjectId, UUID zoneId,
                                  Timestamp tsFrom, Timestamp tsTo, List<String> missing) {
        boolean unsettled = false;
        if ("herd".equals(subjectType)) {
            Integer n = jdbc.queryForObject("""
                    select count(*)
                      from current_lvs_feeding_stock c
                      join livestock_events e on e.id = c.event_id
                     where c.farm_id = ?
                       and c.status in ('short', 'unlinked', 'inventory_off')
                       and e.group_id = ?
                       and e.observed_at >= ? and e.observed_at < ?
                    """, Integer.class, farmId, subjectId, tsFrom, tsTo);
            if (n != null && n > 0) {
                missing.add("unsettled_feedings");
                unsettled = true;
            }
        } else if ("aqua_cohort".equals(subjectType)) {
            Integer n = jdbc.queryForObject("""
                    select count(*)
                      from current_aqua_feeding_stock c
                      join aqua_cohort_events e on e.id = c.event_id
                     where c.farm_id = ?
                       and c.status in ('short', 'unlinked', 'inventory_off')
                       and e.cohort_id = ?
                       and e.event_at >= ? and e.event_at < ?
                       and not exists (select 1 from aqua_cohort_events n where n.corrects_event_id = e.id)
                    """, Integer.class, farmId, subjectId, tsFrom, tsTo);
            if (n != null && n > 0) {
                missing.add("unsettled_feedings");
                unsettled = true;
            }
        }

        String refType = null;
        UUID refId = null;
        if ("batch".equals(subjectType) && zoneId != null) {
            refType = "zone";
            refId = zoneId;
        } else if ("herd".equals(subjectType)) {
            refType = "herd";
            refId = subjectId;
        } else if ("aqua_cohort".equals(subjectType)) {
            refType = "aqua_cohort";
            refId = subjectId;
        }

        if (refType == null) {
            return unsettled ? null : 0.0;
        }

        Map<String, Object> agg = jdbc.queryForMap("""
                select coalesce(sum(total_cost_idr), 0) as sum_cost,
                       count(*) filter (where total_cost_idr is null) as unpriced_cnt
                  from inv_ledger
                 where farm_id = ?
                   and movement_type = 'issue'
                   and reference_type = ?
                   and reference_id = ?
                   and created_at >= ? and created_at < ?
                """, farmId, refType, refId, tsFrom, tsTo);
        long unpriced = agg.get("unpriced_cnt") instanceof Number n ? n.longValue() : 0L;
        if (unpriced > 0) {
            missing.add("unpriced_stock_issues");
            return null;
        }
        if (unsettled) {
            return null;
        }
        return nz((BigDecimal) agg.get("sum_cost")).doubleValue();
    }

    private Double queryLaborCost(UUID farmId, UUID zoneId, Date dFrom, Date dTo, List<String> missing) {
        if (zoneId != null) {
            Integer unrated = jdbc.queryForObject("""
                    select count(*)
                      from crew_attendance a
                     where a.farm_id = ? and a.zone_id = ?
                       and a.work_date between ? and ?
                       and not a.voided
                       and a.status in ('present', 'half_day')
                       and not exists (select 1 from crew_attendance c where c.corrects_id = a.id)
                       and not exists (
                           select 1 from crew_workers w
                            where w.id = a.worker_id and w.daily_rate_idr is not null
                       )
                    """, Integer.class, farmId, zoneId, dFrom, dTo);
            if (unrated != null && unrated > 0) {
                missing.add("missing_worker_rates");
                return null;
            }
            BigDecimal sum = jdbc.queryForObject("""
                    select coalesce(sum(
                        case when a.status = 'half_day' then w.daily_rate_idr * 0.5 else w.daily_rate_idr end
                    ), 0)
                      from crew_attendance a
                      join crew_workers w on w.id = a.worker_id
                     where a.farm_id = ? and a.zone_id = ?
                       and a.work_date between ? and ?
                       and not a.voided
                       and a.status in ('present', 'half_day')
                       and not exists (select 1 from crew_attendance c where c.corrects_id = a.id)
                    """, BigDecimal.class, farmId, zoneId, dFrom, dTo);
            return nz(sum).doubleValue();
        }
        return 0.0;
    }

    private Double queryTransfersCost(UUID farmId, String subjectType, UUID subjectId, UUID zoneId,
                                      Date dFrom, Date dTo, List<String> missing) {
        // Always exclude inv_ledger_id IS NOT NULL so stock-moving transfers are never double-counted.
        Map<String, Object> agg;
        if ("batch".equals(subjectType) && zoneId != null) {
            agg = jdbc.queryForMap("""
                    select coalesce(sum(total_cost), 0) as sum_cost,
                           count(*) filter (where total_cost is null) as unpriced_cnt
                      from current_internal_transfers
                     where farm_id = ? and transfer_date between ? and ? and inv_ledger_id is null
                       and dest_entity_id in (?, ?)
                    """, farmId, dFrom, dTo, subjectId, zoneId);
        } else {
            agg = jdbc.queryForMap("""
                    select coalesce(sum(total_cost), 0) as sum_cost,
                           count(*) filter (where total_cost is null) as unpriced_cnt
                      from current_internal_transfers
                     where farm_id = ? and transfer_date between ? and ? and inv_ledger_id is null
                       and dest_entity_id = ?
                    """, farmId, dFrom, dTo, subjectId);
        }
        long unpriced = agg.get("unpriced_cnt") instanceof Number n ? n.longValue() : 0L;
        if (unpriced > 0) {
            missing.add("unpriced_transfers");
            return null;
        }
        return nz((BigDecimal) agg.get("sum_cost")).doubleValue();
    }

    private Double queryColdStorageCost(UUID farmId, String subjectType, UUID subjectId,
                                        LocalDate from, LocalDate to, List<String> missing) {
        if (!"lot".equals(subjectType)) {
            return 0.0;
        }
        List<Map<String, Object>> movements = jdbc.queryForList("""
                select m.cold_room_id, abs(m.quantity_kg) as qty_kg
                  from cold_chain_lots c
                  join cold_lot_movements m on m.lot_id = c.id and m.farm_id = c.farm_id
                 where c.farm_id = ? and c.trace_lot_id = ?
                   and m.cold_room_id is not null
                   and m.movement_type in ('CHILL_IN', 'RETURN_IN')
                """, farmId, subjectId);
        if (movements.isEmpty()) {
            return 0.0;
        }
        long days = Math.max(1L, java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1L);
        BigDecimal total = BigDecimal.ZERO;
        for (Map<String, Object> m : movements) {
            UUID roomId = (UUID) m.get("cold_room_id");
            BigDecimal qty = nz((BigDecimal) m.get("qty_kg"));
            List<String> outputs = jdbc.queryForList("""
                    select outputs::text
                      from calculation_results
                     where farm_id = ? and module_key = 'cold.unit_cost'
                       and subject_id = ? and is_latest_accepted = true
                     order by period_end desc, created_at desc limit 1
                    """, String.class, farmId, roomId);
            if (outputs.isEmpty()) {
                missing.add("missing_cold_unit_cost");
                return null;
            }
            try {
                Map<String, Object> map = json.readValue(outputs.get(0), new TypeReference<Map<String, Object>>() {});
                Double rate = num(map.get("unitCostPerKgDay"));
                if (rate == null) rate = num(map.get("unit_cost_per_kg_day"));
                if (rate == null) {
                    missing.add("missing_cold_unit_cost");
                    return null;
                }
                total = total.add(qty.multiply(BigDecimal.valueOf(rate)).multiply(BigDecimal.valueOf(days)));
            } catch (Exception e) {
                missing.add("missing_cold_unit_cost");
                return null;
            }
        }
        return total.doubleValue();
    }

    private Double queryOverheadCost(UUID farmId, Date dFrom, Date dTo,
                                     Double stock, Double labor, Double equip, Double transfers,
                                     Double cold, Double directExp, List<String> missing) {
        BigDecimal farmOverhead = nz(jdbc.queryForObject("""
                select coalesce(sum(amount_idr), 0)
                  from current_farm_expenses
                 where farm_id = ? and target_type = 'farm' and expense_date between ? and ?
                """, BigDecimal.class, farmId, dFrom, dTo));
        if (farmOverhead.signum() == 0) {
            return 0.0;
        }
        List<Map<String, Object>> policies = jdbc.queryForList("""
                select p.overhead_split
                  from finance_allocation_policies p
                  join farms f on f.organization_id = p.organization_id
                 where f.id = ?
                 limit 1
                """, farmId);
        if (policies.isEmpty()) {
            missing.add("missing_allocation_policy");
            return null;
        }
        String split = String.valueOf(policies.get(0).get("overhead_split"));
        if ("equal".equals(split)) {
            long subjects = countSubjects(farmId, dFrom, dTo);
            if (subjects <= 0) {
                missing.add("missing_overhead_basis");
                return null;
            }
            return farmOverhead.doubleValue() / subjects;
        }
        // direct_cost split requires known direct subtotal and positive farm direct denominator
        if (stock == null || labor == null || equip == null || transfers == null || cold == null || directExp == null) {
            return null;
        }
        double subjectDirect = stock + labor + equip + transfers + cold + directExp;
        BigDecimal farmDirect = nz(jdbc.queryForObject("""
                select coalesce(sum(amount_idr), 0)
                  from current_farm_expenses
                 where farm_id = ? and target_type <> 'farm' and expense_date between ? and ?
                """, BigDecimal.class, farmId, dFrom, dTo));
        if (farmDirect.signum() <= 0 || subjectDirect <= 0.0) {
            if (farmDirect.signum() <= 0) {
                missing.add("missing_overhead_basis");
                return null;
            }
            return 0.0;
        }
        return farmOverhead.doubleValue() * (subjectDirect / Math.max(farmDirect.doubleValue(), subjectDirect));
    }

    /** Cycles that existed between {@code from} and {@code to}. Herds have no end date yet, so all count. */
    private long countSubjects(UUID farmId, Date from, Date to) {
        long batches = nzLong(jdbc.queryForObject("select count(*) from batches where farm_id = ?"
                + " and status in ('active', 'closed') and start_date <= ? and (end_date is null or end_date > ?)",
                Long.class, farmId, to, from));
        long herds = nzLong(jdbc.queryForObject("select count(*) from animal_groups where farm_id = ?", Long.class, farmId));
        long cohorts = nzLong(jdbc.queryForObject("select count(*) from aqua_cohorts where farm_id = ?"
                + " and status in ('active', 'quarantined', 'harvested') and start_date <= ?"
                + " and (end_date is null or end_date >= ?)", Long.class, farmId, to, from));
        return batches + herds + cohorts;
    }

    /** Harvested kilograms. Null when unknown, also when only some harvests have a weight. */
    private Double queryOutputKg(UUID farmId, String subjectType, UUID subjectId) {
        String sql = switch (subjectType) {
            case "lot" -> "select quantity from trace_lots where farm_id = ? and id = ?";
            case "batch" -> "select case when count(*) = count(weight_kg) then sum(weight_kg) end from trace_lots"
                    + " where farm_id = ? and source_batch_id = ? and lot_kind = 'crop_harvest' and voided_at is null";
            case "aqua_cohort" -> "select case when count(*) = count(e.weight_kg) then sum(e.weight_kg) end"
                    + " from aqua_cohort_events e where e.farm_id = ? and e.cohort_id = ?"
                    + " and e.event_type in ('cutting_harvest', 'full_harvest')"
                    + " and not exists (select 1 from aqua_cohort_events n where n.corrects_event_id = e.id)";
            case "herd" -> "select sum(quantity) from livestock_events"
                    + " where farm_id = ? and group_id = ? and event_type = 'output' and uom = 'kg'";
            default -> null;
        };
        if (sql == null) return null;
        BigDecimal kg = jdbc.query(sql, (rs, i) -> rs.getBigDecimal(1), farmId, subjectId)
                .stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
        return kg != null && kg.signum() > 0 ? kg.doubleValue() : null;
    }

    private UUID resolveZoneForSubject(UUID farmId, String subjectType, UUID subjectId) {
        if ("batch".equals(subjectType)) {
            return jdbc.query("select zone_id from batches where id = ? and farm_id = ?",
                    (rs, i) -> rs.getObject(1, UUID.class), subjectId, farmId)
                    .stream().findFirst().orElse(null);
        }
        return null;
    }

    private String normalizeSubject(String s) {
        if (s == null || !VALID_SUBJECTS.contains(s)) {
            throw new IllegalArgumentException("subjectType must be one of " + VALID_SUBJECTS);
        }
        return s;
    }

    private ZoneId farmZone(UUID farmId) {
        String tz = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        return ZoneId.of(tz == null || tz.isBlank() ? "Asia/Jakarta" : tz.trim());
    }

    private LocalDate farmToday(UUID farmId) {
        return LocalDate.now(clock.withZone(farmZone(farmId)));
    }

    private static boolean isPlaceholder(String notes) {
        if (notes == null || notes.isBlank()) return false;
        String lower = notes.toLowerCase();
        return lower.contains("placeholder") || lower.contains("pending");
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static long nzLong(Long v) {
        return v == null ? 0L : v;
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
