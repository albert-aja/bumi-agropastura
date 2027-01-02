package com.bumi.agropastura.finance;

import com.bumi.agropastura.finance.SharedSpaceCostDtos.SharedSpaceLayerDto;
import com.bumi.agropastura.finance.SharedSpaceCostDtos.SharedSpaceLayerRequest;
import com.bumi.agropastura.finance.SharedSpaceCostDtos.SharedSpaceRuleDto;
import com.bumi.agropastura.finance.SharedSpaceCostDtos.SharedSpaceRuleRequest;
import com.bumi.agropastura.finance.SharedSpaceCostDtos.SharedSpaceSplitDto;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Shared-space / polyculture cost splitting for co-located operations:
 * silvopasture (cattle/poultry under oil palm), mina padi (rice + fish), and polyculture ponds.
 *
 * Zero-vs-missing integrity:
 * - Missing area, biomass, head count, or weight_pct leaves sharePct and allocatedCostIdr null
 *   and sets incomplete = true with explicit missing keys (never coerced to 0, NaN, or Infinity).
 * - Never mutates historical calculation_runs, calculation_results, or costing.batch@1 rows.
 */
@Service
@RequiredArgsConstructor
public class SharedSpaceCostService {

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal WEIGHT_SUM_TOLERANCE = new BigDecimal("0.01");
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    /** Input layer for pure deterministic pool allocation. */
    public record LayerInput(
            UUID id,
            String layerLabel,
            String subjectType,
            UUID subjectId,
            String subjectLabel,
            BigDecimal weightPct,
            BigDecimal basisValue,
            String basisUnit,
            boolean estimatedBasis
    ) {}

    /** Pure result of allocating a shared-space cost pool across layers. */
    public record AllocationResult(
            BigDecimal poolCostIdr,
            BigDecimal allocatedTotalIdr,
            boolean isEstimated,
            boolean incomplete,
            List<String> missing,
            List<SharedSpaceLayerDto> layers
    ) {}

    /**
     * Pure deterministic allocator for direct unit testing and runtime reuse.
     * Supports area_share, biomass_share, head_share, and weight_pct.
     * When any layer lacks required basis or denominator <= 0, all shares stay null (incomplete=true).
     */
    public static AllocationResult allocatePool(String basis, BigDecimal poolCostIdr, List<LayerInput> inputs) {
        Set<String> missing = new LinkedHashSet<>();
        if (inputs == null || inputs.isEmpty()) {
            missing.add("no_layers");
            return new AllocationResult(poolCostIdr, null, false, true, List.copyOf(missing), List.of());
        }
        if (poolCostIdr == null) {
            missing.add("missing_pool_cost");
        }
        boolean estimated = false;
        BigDecimal totalWeight = BigDecimal.ZERO;
        List<BigDecimal> weights = new ArrayList<>(inputs.size());

        if ("weight_pct".equals(basis)) {
            boolean allPresent = true;
            for (LayerInput li : inputs) {
                if (li.weightPct() == null) {
                    allPresent = false;
                    missing.add("weight_pct_incomplete");
                    weights.add(null);
                } else {
                    weights.add(li.weightPct());
                    totalWeight = totalWeight.add(li.weightPct());
                }
            }
            if (allPresent && totalWeight.subtract(HUNDRED).abs().compareTo(WEIGHT_SUM_TOLERANCE) > 0) {
                missing.add("weight_pct_sum_invalid");
            }
        } else {
            String missingCode = switch (basis) {
                case "area_share" -> "missing_area_basis";
                case "biomass_share" -> "missing_biomass_basis";
                case "head_share" -> "missing_head_basis";
                default -> "invalid_allocation_basis";
            };
            for (LayerInput li : inputs) {
                if (li.estimatedBasis()) {
                    estimated = true;
                }
                if (li.basisValue() == null || li.basisValue().signum() <= 0) {
                    missing.add(missingCode);
                    weights.add(null);
                } else {
                    weights.add(li.basisValue());
                    totalWeight = totalWeight.add(li.basisValue());
                }
            }
            if (totalWeight.signum() <= 0 && missing.isEmpty()) {
                missing.add(missingCode);
            }
        }

        boolean incomplete = !missing.isEmpty() || totalWeight.signum() <= 0;
        List<SharedSpaceLayerDto> outLayers = new ArrayList<>(inputs.size());

        if (incomplete) {
            for (int i = 0; i < inputs.size(); i++) {
                LayerInput li = inputs.get(i);
                boolean layerMissing = weights.get(i) == null
                        || (!"weight_pct".equals(basis) && (li.basisValue() == null || li.basisValue().signum() <= 0));
                outLayers.add(new SharedSpaceLayerDto(
                        li.id(), li.layerLabel(), li.subjectType(), li.subjectId(), li.subjectLabel(),
                        li.weightPct(), li.basisValue(), li.basisUnit(), null, null, layerMissing));
            }
            return new AllocationResult(poolCostIdr, null, estimated, true, List.copyOf(missing), outLayers);
        }

        BigDecimal poolScaled = poolCostIdr.setScale(2, RoundingMode.HALF_UP);
        BigDecimal allocatedSum = BigDecimal.ZERO;
        BigDecimal pctSum = BigDecimal.ZERO;
        for (int i = 0; i < inputs.size(); i++) {
            LayerInput li = inputs.get(i);
            boolean isLast = (i == inputs.size() - 1);
            BigDecimal sharePct;
            BigDecimal allocated;
            if (isLast) {
                sharePct = HUNDRED.subtract(pctSum).setScale(4, RoundingMode.HALF_UP);
                allocated = poolScaled.subtract(allocatedSum).setScale(2, RoundingMode.HALF_UP);
            } else {
                sharePct = weights.get(i).multiply(HUNDRED).divide(totalWeight, 4, RoundingMode.HALF_UP);
                allocated = poolScaled.multiply(weights.get(i)).divide(totalWeight, 2, RoundingMode.HALF_UP);
                pctSum = pctSum.add(sharePct);
                allocatedSum = allocatedSum.add(allocated);
            }
            outLayers.add(new SharedSpaceLayerDto(
                    li.id(), li.layerLabel(), li.subjectType(), li.subjectId(), li.subjectLabel(),
                    li.weightPct(), li.basisValue(), li.basisUnit(), sharePct, allocated, false));
        }

        BigDecimal finalAllocatedTotal = outLayers.stream()
                .map(SharedSpaceLayerDto::allocatedCostIdr)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return new AllocationResult(poolScaled, finalAllocatedTotal, estimated, false, List.of(), outLayers);
    }

    public List<SharedSpaceRuleDto> listRules(UUID farmId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, farm_id, space_type, space_ref_type, space_ref_id, name,
                       allocation_basis, effective_from, effective_to, notes, active
                  from shared_space_cost_rules
                 where farm_id = ?
                 order by active desc, effective_from desc, created_at desc
                """, farmId);
        List<SharedSpaceRuleDto> out = new ArrayList<>(rows.size());
        for (Map<String, Object> r : rows) {
            UUID ruleId = (UUID) r.get("id");
            List<SharedSpaceLayerDto> layers = loadLayerDtos(farmId, ruleId);
            out.add(new SharedSpaceRuleDto(
                    ruleId,
                    (UUID) r.get("farm_id"),
                    String.valueOf(r.get("space_type")),
                    String.valueOf(r.get("space_ref_type")),
                    (UUID) r.get("space_ref_id"),
                    String.valueOf(r.get("name")),
                    String.valueOf(r.get("allocation_basis")),
                    toLocalDate(r.get("effective_from")),
                    toLocalDate(r.get("effective_to")),
                    r.get("notes") == null ? null : String.valueOf(r.get("notes")),
                    Boolean.TRUE.equals(r.get("active")),
                    layers));
        }
        return out;
    }

    @Transactional
    public SharedSpaceRuleDto createRule(UUID farmId, SharedSpaceRuleRequest req, UUID userId) {
        if ("weight_pct".equals(req.allocationBasis())) {
            BigDecimal sum = BigDecimal.ZERO;
            for (SharedSpaceLayerRequest l : req.layers()) {
                if (l.weightPct() == null) {
                    throw new IllegalArgumentException("weightPct is required for every layer when allocationBasis is weight_pct");
                }
                sum = sum.add(l.weightPct());
            }
            if (sum.subtract(HUNDRED).abs().compareTo(WEIGHT_SUM_TOLERANCE) > 0) {
                throw new IllegalArgumentException("layer weightPct values must sum to 100 (got " + sum.toPlainString() + ")");
            }
        }
        LocalDate effectiveFrom = req.effectiveFrom() != null ? req.effectiveFrom() : farmToday(farmId);
        if (req.effectiveTo() != null && req.effectiveTo().isBefore(effectiveFrom)) {
            throw new IllegalArgumentException("effectiveTo must be on or after effectiveFrom");
        }
        String notes = (req.notes() == null || req.notes().isBlank()) ? null : req.notes().trim();
        UUID ruleId = jdbc.queryForObject("""
                insert into shared_space_cost_rules (
                    farm_id, space_type, space_ref_type, space_ref_id, name,
                    allocation_basis, effective_from, effective_to, notes, created_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                returning id
                """, UUID.class,
                farmId, req.spaceType(), req.spaceRefType(), req.spaceRefId(), req.name().trim(),
                req.allocationBasis(), Date.valueOf(effectiveFrom),
                req.effectiveTo() == null ? null : Date.valueOf(req.effectiveTo()),
                notes, userId);

        for (SharedSpaceLayerRequest l : req.layers()) {
            jdbc.update("""
                    insert into shared_space_cost_rule_layers (
                        farm_id, rule_id, layer_label, subject_type, subject_id, weight_pct)
                    values (?, ?, ?, ?, ?, ?)
                    """, farmId, ruleId, l.layerLabel().trim(), l.subjectType(), l.subjectId(), l.weightPct());
        }

        return listRules(farmId).stream()
                .filter(r -> ruleId.equals(r.id()))
                .findFirst()
                .orElseThrow();
    }

    public SharedSpaceSplitDto splitBreakdown(UUID farmId, UUID ruleId, LocalDate from, LocalDate to) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, space_type, space_ref_type, space_ref_id, name, allocation_basis
                  from shared_space_cost_rules
                 where farm_id = ? and id = ?
                """, farmId, ruleId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "shared-space cost rule not found");
        }
        Map<String, Object> r = rows.get(0);
        LocalDate end = to != null ? to : farmToday(farmId);
        LocalDate start = from != null ? from : end.minusDays(30);
        if (end.isBefore(start)) {
            throw new IllegalArgumentException("to date must be on or after from date");
        }
        return computeSplit(farmId, r, start, end);
    }

    public List<SharedSpaceSplitDto> splitsForSubject(UUID farmId, String subjectType, UUID subjectId,
                                                      LocalDate from, LocalDate to) {
        List<Map<String, Object>> rules = jdbc.queryForList("""
                select distinct r.id, r.space_type, r.space_ref_type, r.space_ref_id, r.name, r.allocation_basis
                  from shared_space_cost_rules r
                  join shared_space_cost_rule_layers l on l.rule_id = r.id and l.farm_id = r.farm_id
                 where r.farm_id = ?
                   and r.active = true
                   and l.subject_type = ?
                   and l.subject_id = ?
                   and r.effective_from <= ?
                   and (r.effective_to is null or r.effective_to >= ?)
                 order by r.name
                """, farmId, subjectType, subjectId, Date.valueOf(to), Date.valueOf(from));
        List<SharedSpaceSplitDto> out = new ArrayList<>(rules.size());
        for (Map<String, Object> r : rules) {
            out.add(computeSplit(farmId, r, from, to));
        }
        return out;
    }

    private SharedSpaceSplitDto computeSplit(UUID farmId, Map<String, Object> rule, LocalDate from, LocalDate to) {
        UUID ruleId = (UUID) rule.get("id");
        String basis = String.valueOf(rule.get("allocation_basis"));
        String spaceType = String.valueOf(rule.get("space_type"));
        String spaceRefType = String.valueOf(rule.get("space_ref_type"));
        UUID spaceRefId = (UUID) rule.get("space_ref_id");
        String ruleName = String.valueOf(rule.get("name"));

        BigDecimal poolCost = queryPoolCost(farmId, spaceRefType, spaceRefId, from, to);
        List<Map<String, Object>> layerRows = layerRows(farmId, ruleId);

        List<LayerInput> inputs = new ArrayList<>(layerRows.size());
        for (Map<String, Object> lr : layerRows) {
            String st = String.valueOf(lr.get("subject_type"));
            UUID sid = (UUID) lr.get("subject_id");
            String label = subjectLabel(lr);
            BasisMeasurement m = resolveBasis(farmId, basis, st, sid);
            inputs.add(new LayerInput(
                    (UUID) lr.get("id"),
                    String.valueOf(lr.get("layer_label")),
                    st, sid, label,
                    (BigDecimal) lr.get("weight_pct"),
                    m.value(), m.unit(), m.estimated()));
        }

        AllocationResult res = allocatePool(basis, poolCost, inputs);
        UUID runId = jdbc.query("""
                select run_id from calculation_results
                 where farm_id = ? and module_key = 'costing.batch'
                   and subject_id in (select subject_id from shared_space_cost_rule_layers where farm_id = ? and rule_id = ?)
                 order by is_latest_accepted desc, period_end desc, created_at desc
                 limit 1
                """, (rs, i) -> rs.getObject(1, UUID.class), farmId, farmId, ruleId)
                .stream().findFirst().orElse(null);

        return new SharedSpaceSplitDto(
                ruleId, ruleName, spaceType, spaceRefType, spaceRefId, basis,
                from, to, "IDR",
                res.poolCostIdr(), res.allocatedTotalIdr(),
                res.isEstimated(), res.incomplete(), res.missing(),
                res.layers(), runId);
    }

    private BigDecimal queryPoolCost(UUID farmId, String spaceRefType, UUID spaceRefId, LocalDate from, LocalDate to) {
        Date dFrom = Date.valueOf(from);
        Date dTo = Date.valueOf(to);
        if ("block".equals(spaceRefType)) {
            return nz(jdbc.queryForObject("""
                    select coalesce(sum(amount_idr), 0)
                      from current_farm_expenses
                     where farm_id = ? and block_id = ? and expense_date between ? and ?
                    """, BigDecimal.class, farmId, spaceRefId, dFrom, dTo));
        }
        if ("zone".equals(spaceRefType)) {
            return nz(jdbc.queryForObject("""
                    select coalesce(sum(amount_idr), 0)
                      from current_farm_expenses
                     where farm_id = ? and zone_id = ? and expense_date between ? and ?
                    """, BigDecimal.class, farmId, spaceRefId, dFrom, dTo));
        }
        if ("hierarchy_node".equals(spaceRefType)) {
            return nz(jdbc.queryForObject("""
                    select coalesce(sum(e.amount_idr), 0)
                      from current_farm_expenses e
                     where e.farm_id = ?
                       and e.expense_date between ? and ?
                       and (
                           e.block_id in (
                               select linked_id from spatial_hierarchy_nodes
                                where farm_id = ? and id = ? and linked_table = 'blocks'
                           )
                           or e.zone_id in (
                               select linked_id from spatial_hierarchy_nodes
                                where farm_id = ? and id = ? and linked_table = 'zones'
                           )
                       )
                    """, BigDecimal.class, farmId, dFrom, dTo, farmId, spaceRefId, farmId, spaceRefId));
        }
        // water_unit expenses are tracked through inv_ledger / direct farm expenses linked via rule layers
        return nz(jdbc.queryForObject("""
                select coalesce(sum(total_cost_idr), 0)
                  from inv_ledger
                 where farm_id = ? and movement_type = 'issue'
                   and reference_type = 'water_unit' and reference_id = ?
                   and created_at::date between ? and ?
                """, BigDecimal.class, farmId, spaceRefId, dFrom, dTo));
    }

    private record BasisMeasurement(BigDecimal value, String unit, boolean estimated) {}

    private BasisMeasurement resolveBasis(UUID farmId, String basis, String subjectType, UUID subjectId) {
        return switch (basis) {
            case "weight_pct" -> new BasisMeasurement(null, "%", false);
            case "area_share" -> resolveAreaBasis(farmId, subjectType, subjectId);
            case "biomass_share" -> resolveBiomassBasis(farmId, subjectType, subjectId);
            case "head_share" -> resolveHeadBasis(farmId, subjectType, subjectId);
            default -> new BasisMeasurement(null, null, false);
        };
    }

    private BasisMeasurement resolveAreaBasis(UUID farmId, String subjectType, UUID subjectId) {
        if ("batch".equals(subjectType)) {
            BigDecimal m2 = jdbc.query("""
                    select z.area_m2 from batches b
                      join zones z on z.id = b.zone_id and z.farm_id = b.farm_id
                     where b.farm_id = ? and b.id = ?
                    """, (rs, i) -> rs.getBigDecimal(1), farmId, subjectId)
                    .stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
            return new BasisMeasurement(m2, "m2", false);
        }
        if ("aqua_cohort".equals(subjectType)) {
            BigDecimal m2 = jdbc.query("""
                    select wu.area_m2 from aqua_cohorts c
                      join water_units wu on wu.id = c.water_unit_id and wu.farm_id = c.farm_id
                     where c.farm_id = ? and c.id = ?
                    """, (rs, i) -> rs.getBigDecimal(1), farmId, subjectId)
                    .stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
            return new BasisMeasurement(m2, "m2", false);
        }
        return new BasisMeasurement(null, "m2", false);
    }

    private BasisMeasurement resolveBiomassBasis(UUID farmId, String subjectType, UUID subjectId) {
        if ("aqua_cohort".equals(subjectType)) {
            List<String> outputs = jdbc.queryForList("""
                    select outputs::text from calculation_results
                     where farm_id = ? and module_key = 'aqua.growth'
                       and subject_type = 'aqua_cohort' and subject_id = ?
                       and is_latest_accepted = true
                     order by period_end desc, created_at desc limit 1
                    """, String.class, farmId, subjectId);
            if (!outputs.isEmpty()) {
                try {
                    Map<String, Object> m = json.readValue(outputs.get(0), MAP_TYPE);
                    BigDecimal bio = toBigDecimal(m.get("estimatedBiomassKg"));
                    if (bio == null) bio = toBigDecimal(m.get("estimated_biomass_kg"));
                    if (bio != null && bio.signum() > 0) {
                        return new BasisMeasurement(bio, "kg", true);
                    }
                } catch (Exception ignored) {
                    // fall through to null
                }
            }
            return new BasisMeasurement(null, "kg", true);
        }
        if ("batch".equals(subjectType)) {
            BigDecimal kg = jdbc.query("""
                    select sum(weight_kg) from trace_lots
                     where farm_id = ? and source_batch_id = ? and voided_at is null
                    """, (rs, i) -> rs.getBigDecimal(1), farmId, subjectId)
                    .stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
            return new BasisMeasurement(kg, "kg", false);
        }
        if ("herd".equals(subjectType)) {
            BigDecimal kg = jdbc.query("""
                    select avg(weight_kg) * (
                        select greatest(0, g.initial_head + coalesce(sum(
                            case when e.event_type in ('purchase', 'birth', 'transfer_in') then coalesce(e.head_delta, 0)
                                 when e.event_type in ('death', 'sale', 'transfer_out', 'cull') then -abs(coalesce(e.head_delta, 0))
                                 else 0 end
                        ), 0))
                          from animal_groups g
                          left join livestock_events e on e.group_id = g.id and e.farm_id = g.farm_id
                         where g.farm_id = ? and g.id = ?
                         group by g.initial_head
                    )
                      from livestock_events
                     where farm_id = ? and group_id = ? and event_type = 'weigh' and weight_kg is not null
                    """, (rs, i) -> rs.getBigDecimal(1), farmId, subjectId, farmId, subjectId)
                    .stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
            return new BasisMeasurement(kg, "kg", true);
        }
        return new BasisMeasurement(null, "kg", false);
    }

    private BasisMeasurement resolveHeadBasis(UUID farmId, String subjectType, UUID subjectId) {
        if ("herd".equals(subjectType)) {
            BigDecimal head = jdbc.query("""
                    select g.initial_head + coalesce(sum(
                        case when e.event_type in ('purchase', 'birth', 'transfer_in') then coalesce(e.head_delta, 0)
                             when e.event_type in ('death', 'sale', 'transfer_out', 'cull') then -abs(coalesce(e.head_delta, 0))
                             else 0 end
                    ), 0)
                      from animal_groups g
                      left join livestock_events e on e.group_id = g.id and e.farm_id = g.farm_id
                     where g.farm_id = ? and g.id = ?
                     group by g.initial_head
                    """, (rs, i) -> rs.getBigDecimal(1), farmId, subjectId)
                    .stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
            return new BasisMeasurement(head, "head", false);
        }
        if ("aqua_cohort".equals(subjectType)) {
            BigDecimal count = jdbc.query("""
                    select coalesce(sum(
                        case when e.event_type = 'stocking' then coalesce(e.head_count, 0)
                             when e.event_type in ('mortality', 'cutting_harvest', 'full_harvest') then -abs(coalesce(e.head_count, 0))
                             else 0 end
                    ), 0)
                      from aqua_cohort_events e
                     where e.farm_id = ? and e.cohort_id = ?
                       and not exists (select 1 from aqua_cohort_events n where n.corrects_event_id = e.id)
                    """, (rs, i) -> rs.getBigDecimal(1), farmId, subjectId)
                    .stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
            return new BasisMeasurement(count != null && count.signum() > 0 ? count : null, "head", false);
        }
        return new BasisMeasurement(null, "head", false);
    }

    private List<SharedSpaceLayerDto> loadLayerDtos(UUID farmId, UUID ruleId) {
        List<Map<String, Object>> rows = layerRows(farmId, ruleId);

        List<SharedSpaceLayerDto> out = new ArrayList<>(rows.size());
        for (Map<String, Object> r : rows) {
            String st = String.valueOf(r.get("subject_type"));
            UUID sid = (UUID) r.get("subject_id");
            out.add(new SharedSpaceLayerDto(
                    (UUID) r.get("id"),
                    String.valueOf(r.get("layer_label")),
                    st, sid, subjectLabel(r),
                    (BigDecimal) r.get("weight_pct"),
                    null, null, null, null, false));
        }
        return out;
    }

    /** The layers of a rule with their subject labels, in one query. */
    private List<Map<String, Object>> layerRows(UUID farmId, UUID ruleId) {
        return jdbc.queryForList("""
                select l.id, l.layer_label, l.subject_type, l.subject_id, l.weight_pct,
                       case l.subject_type
                            when 'batch' then z.code || ' · ' || left(b.id::text, 8)
                            when 'herd' then g.code || ' · ' || g.name
                            when 'aqua_cohort' then c.code
                       end as subject_label
                  from shared_space_cost_rule_layers l
                  left join batches b on l.subject_type = 'batch' and b.farm_id = l.farm_id and b.id = l.subject_id
                  left join zones z on z.id = b.zone_id
                  left join animal_groups g on l.subject_type = 'herd' and g.farm_id = l.farm_id
                                           and g.id = l.subject_id
                  left join aqua_cohorts c on l.subject_type = 'aqua_cohort' and c.farm_id = l.farm_id
                                          and c.id = l.subject_id
                 where l.farm_id = ? and l.rule_id = ?
                 order by l.layer_label, l.subject_type, l.subject_id
                """, farmId, ruleId);
    }

    private static String subjectLabel(Map<String, Object> layerRow) {
        Object label = layerRow.get("subject_label");
        if (label != null) return label.toString();
        return layerRow.get("subject_type") + ":" + String.valueOf(layerRow.get("subject_id")).substring(0, 8);
    }

    private LocalDate farmToday(UUID farmId) {
        String tz = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        return LocalDate.now(clock.withZone(ZoneId.of(tz == null || tz.isBlank() ? "Asia/Jakarta" : tz.trim())));
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static BigDecimal toBigDecimal(Object v) {
        if (v instanceof BigDecimal bd) return bd;
        if (v instanceof Number n && Double.isFinite(n.doubleValue())) return BigDecimal.valueOf(n.doubleValue());
        return null;
    }

    private static LocalDate toLocalDate(Object v) {
        if (v == null) return null;
        if (v instanceof LocalDate ld) return ld;
        if (v instanceof Date d) return d.toLocalDate();
        return LocalDate.parse(String.valueOf(v));
    }
}
