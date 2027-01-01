package com.bumi.agropastura.plantation;

import com.bumi.agropastura.plantation.PlantationDtos.*;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/**
 * Plantation stands & age groups, append-only palm counts, nursery seedling batches
 * with atomic transplant into stands, and replanting plans (D2a).
 */
@Service
@RequiredArgsConstructor
public class PlantationService {

    private final JdbcTemplate jdbc;

    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();

    /** Age-band upper bounds (inclusive) loaded from OIL_PALM crop_profile_versions.age_band_rules. */
    public record AgeBandRules(int immatureMaxYears, int youngMatureMaxYears, int primeMaxYears, int oldMaxYears) {
        public static final AgeBandRules DEFAULT = new AgeBandRules(3, 7, 18, 24);
    }

    public static String ageGroup(int ageYears) {
        return classifyAgeGroup(ageYears, AgeBandRules.DEFAULT);
    }

    public static String classifyAgeGroup(int ageYears, AgeBandRules rules) {
        AgeBandRules r = rules == null ? AgeBandRules.DEFAULT : rules;
        if (ageYears <= r.immatureMaxYears()) return "immature";
        if (ageYears <= r.youngMatureMaxYears()) return "young_mature";
        if (ageYears <= r.primeMaxYears()) return "prime";
        if (ageYears <= r.oldMaxYears()) return "old";
        return "replant_due";
    }

    /** Resolves org override first, then global OIL_PALM age_band_rules; falls back to DEFAULT if null. */
    public AgeBandRules resolveOilPalmAgeBands(UUID farmId) {
        return resolveAgeBands(farmId, "OIL_PALM").orElse(AgeBandRules.DEFAULT);
    }

    /** The age_band_rules of a crop, org override first; empty when the crop has none or they cannot be read. */
    public Optional<AgeBandRules> resolveAgeBands(UUID farmId, String cropCode) {
        List<String> rows = jdbc.queryForList(
                "select v.age_band_rules::text"
                        + " from farms f"
                        + " join crop_profiles p on p.code = ?"
                        + "  and (p.organization_id = f.organization_id or p.organization_id is null)"
                        + " join crop_profile_versions v on v.crop_profile_id = p.id"
                        + " where f.id = ? and v.age_band_rules is not null"
                        + " order by (p.organization_id is null), v.version desc"
                        + " limit 1",
                String.class, cropCode, farmId);
        if (rows.isEmpty() || rows.get(0) == null) return Optional.empty();
        try {
            var node = JSON.readTree(rows.get(0));
            return Optional.of(new AgeBandRules(
                    node.get("immature_max_years").asInt(),
                    node.get("young_mature_max_years").asInt(),
                    node.get("prime_max_years").asInt(),
                    node.get("old_max_years").asInt()));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    @Transactional
    public PlantationStandDto createStand(UUID farmId, StandCreateRequest r, UUID user) {
        if (!exists("select 1 from blocks where id = ? and farm_id = ?", r.blockId(), farmId)) {
            throw new AccessDeniedException("access denied");
        }
        String status = r.status() == null || r.status().isBlank() ? "immature" : r.status().trim();
        UUID id = jdbc.queryForObject(
                "insert into plantation_stands (farm_id, block_id, stand_code, planting_year, crop_variety,"
                        + " area_ha, initial_palm_count, status, notes, created_by)"
                        + " values (?,?,?,?,?,?,?,?,?,?) returning id",
                UUID.class, farmId, r.blockId(), r.standCode().trim(), r.plantingYear(),
                blankToNull(r.cropVariety()), r.areaHa(), r.initialPalmCount(), status, blankToNull(r.notes()), user);
        return fetchStand(farmId, id, farmYear(farmId));
    }

    public List<PlantationStandDto> listStands(UUID farmId) {
        int year = farmYear(farmId);
        AgeBandRules rules = resolveOilPalmAgeBands(farmId);
        return jdbc.query(
                "select s.*, b.code as block_code, b.name as block_name,"
                        + " coalesce((select sum(c.delta_count) from plantation_palm_counts c where c.stand_id = s.id), 0) as delta_sum"
                        + " from plantation_stands s join blocks b on b.id = s.block_id and b.farm_id = s.farm_id"
                        + " where s.farm_id = ? order by b.code, s.stand_code",
                (rs, i) -> mapStand(rs, year, rules), farmId);
    }

    @Transactional
    public PlantationStandDto recordPalmCount(UUID farmId, UUID standId, PalmCountRequest r, UUID user) {
        Integer initial = jdbc.queryForList(
                "select initial_palm_count from plantation_stands where id = ? and farm_id = ? for update",
                Integer.class, standId, farmId)
                .stream().findFirst().orElseThrow(() -> new AccessDeniedException("access denied"));
        int current = initial + jdbc.queryForObject(
                "select coalesce(sum(delta_count), 0) from plantation_palm_counts where stand_id = ?",
                Integer.class, standId);
        int delta = switch (r.eventType()) {
            case "census" -> r.count() - current;
            case "infill" -> {
                if (r.count() <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "infill count must be > 0");
                yield r.count();
            }
            case "mortality", "cull", "replant_clear" -> {
                if (r.count() <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "count must be > 0");
                if (current - r.count() < 0) throw new ConflictException("palm count cannot go below zero");
                yield -r.count();
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown eventType");
        };
        jdbc.update("insert into plantation_palm_counts (id, farm_id, stand_id, counted_on, event_type, delta_count, reason, recorded_by)"
                        + " values (?,?,?,?,?,?,?,?)",
                r.id(), farmId, standId, Date.valueOf(r.countedOn()), r.eventType(), delta, blankToNull(r.reason()), user);
        return fetchStand(farmId, standId, farmYear(farmId));
    }

    @Transactional
    public NurseryBatchDto createNurseryBatch(UUID farmId, NurseryBatchCreateRequest r, UUID user) {
        BigDecimal cost = r.unitCostIdr() == null ? null : r.unitCostIdr().setScale(2, RoundingMode.HALF_UP);
        UUID id = jdbc.queryForObject(
                "insert into nursery_batches (farm_id, batch_code, variety, seed_source, sown_on, expected_ready_on,"
                        + " initial_seedlings, unit_cost_idr, notes, created_by)"
                        + " values (?,?,?,?,?,?,?,?,?,?) returning id",
                UUID.class, farmId, r.batchCode().trim(), r.variety().trim(), blankToNull(r.seedSource()),
                Date.valueOf(r.sownOn()), r.expectedReadyOn() == null ? null : Date.valueOf(r.expectedReadyOn()),
                r.initialSeedlings(), cost, blankToNull(r.notes()), user);
        jdbc.update("insert into nursery_movements (id, farm_id, batch_id, moved_on, movement_type, quantity, recorded_by)"
                        + " values (?,?,?,?, 'sown', ?, ?)",
                UUID.randomUUID(), farmId, id, Date.valueOf(r.sownOn()), r.initialSeedlings(), user);
        return fetchBatch(farmId, id, true);
    }

    public List<NurseryBatchDto> listNurseryBatches(UUID farmId, boolean includeCost) {
        return jdbc.query(
                "select b.*,"
                        + " coalesce((select sum(m.quantity) from nursery_movements m where m.batch_id = b.id), 0) as live_cnt,"
                        + " coalesce((select sum(-m.quantity) from nursery_movements m where m.batch_id = b.id and m.movement_type in ('cull','mortality')), 0) as culled_cnt,"
                        + " coalesce((select sum(-m.quantity) from nursery_movements m where m.batch_id = b.id and m.movement_type = 'transplant_out'), 0) as tx_cnt"
                        + " from nursery_batches b where b.farm_id = ? order by b.sown_on desc, b.batch_code",
                (rs, i) -> mapBatch(rs, includeCost), farmId);
    }

    @Transactional
    public NurseryBatchDto recordNurseryMovement(UUID farmId, UUID batchId, NurseryMovementRequest r, UUID user) {
        String stage = jdbc.queryForList(
                "select stage from nursery_batches where id = ? and farm_id = ? for update",
                String.class, batchId, farmId)
                .stream().findFirst().orElseThrow(() -> new AccessDeniedException("access denied"));
        int live = jdbc.queryForObject(
                "select coalesce(sum(quantity), 0) from nursery_movements where batch_id = ?",
                Integer.class, batchId);

        if ("transfer_main".equals(r.movementType())) {
            jdbc.update("insert into nursery_movements (id, farm_id, batch_id, moved_on, movement_type, quantity, reason, recorded_by)"
                            + " values (?,?,?,?, 'transfer_main', 0, ?, ?)",
                    r.id(), farmId, batchId, Date.valueOf(r.movedOn()), blankToNull(r.reason()), user);
            if ("pre_nursery".equals(stage)) {
                jdbc.update("update nursery_batches set stage = 'main_nursery' where id = ?", batchId);
            }
            return fetchBatch(farmId, batchId, true);
        }

        if (r.quantity() == null || r.quantity() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "quantity must be > 0");
        }
        int take = r.quantity();
        if (live < take) {
            throw new ConflictException("not enough live seedlings in nursery batch");
        }
        if (r.destBlockId() != null && !exists("select 1 from blocks where id = ? and farm_id = ?", r.destBlockId(), farmId)) {
            throw new AccessDeniedException("access denied");
        }
        if ("transplant_out".equals(r.movementType()) && r.destStandId() != null) {
            List<UUID> standBlocks = jdbc.queryForList(
                    "select block_id from plantation_stands where id = ? and farm_id = ? for update",
                    UUID.class, r.destStandId(), farmId);
            if (standBlocks.isEmpty()) throw new AccessDeniedException("access denied");
            if (r.destBlockId() != null && !r.destBlockId().equals(standBlocks.get(0))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "destStandId does not match destBlockId");
            }
            jdbc.update("insert into plantation_palm_counts (id, farm_id, stand_id, counted_on, event_type, delta_count, reason, recorded_by)"
                            + " values (?,?,?,?, 'infill', ?, ?, ?)",
                    UUID.randomUUID(), farmId, r.destStandId(), Date.valueOf(r.movedOn()), take,
                    "Transplant from nursery batch", user);
        }
        jdbc.update("insert into nursery_movements (id, farm_id, batch_id, moved_on, movement_type, quantity,"
                        + " dest_block_id, dest_stand_id, reason, recorded_by) values (?,?,?,?,?,?,?,?,?,?)",
                r.id(), farmId, batchId, Date.valueOf(r.movedOn()), r.movementType(), -take,
                r.destBlockId(), r.destStandId(), blankToNull(r.reason()), user);
        if (live - take == 0) {
            jdbc.update("update nursery_batches set stage = 'depleted' where id = ?", batchId);
        }
        return fetchBatch(farmId, batchId, true);
    }

    @Transactional
    public ReplantingPlanDto createReplantingPlan(UUID farmId, ReplantingPlanCreateRequest r, UUID user) {
        if (!exists("select 1 from blocks where id = ? and farm_id = ?", r.blockId(), farmId)) {
            throw new AccessDeniedException("access denied");
        }
        if (r.standId() != null && !exists("select 1 from plantation_stands where id = ? and farm_id = ?", r.standId(), farmId)) {
            throw new AccessDeniedException("access denied");
        }
        if (r.nurseryBatchId() != null && !exists("select 1 from nursery_batches where id = ? and farm_id = ?", r.nurseryBatchId(), farmId)) {
            throw new AccessDeniedException("access denied");
        }
        BigDecimal est = r.estimatedCostIdr() == null ? null : r.estimatedCostIdr().setScale(2, RoundingMode.HALF_UP);
        UUID id = jdbc.queryForObject(
                "insert into replanting_plans (farm_id, block_id, stand_id, plan_code, planned_year, area_ha,"
                        + " target_seedlings, nursery_batch_id, estimated_cost_idr, notes, created_by)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?) returning id",
                UUID.class, farmId, r.blockId(), r.standId(), r.planCode().trim(), r.plannedYear(),
                r.areaHa(), r.targetSeedlings(), r.nurseryBatchId(), est, blankToNull(r.notes()), user);
        return fetchPlan(farmId, id, true);
    }

    @Transactional
    public ReplantingPlanDto updateReplantingPlan(UUID farmId, UUID planId, ReplantingPlanUpdateRequest r) {
        if (!exists("select 1 from replanting_plans where id = ? and farm_id = ?", planId, farmId)) {
            throw new AccessDeniedException("access denied");
        }
        if (r.nurseryBatchId() != null && !exists("select 1 from nursery_batches where id = ? and farm_id = ?", r.nurseryBatchId(), farmId)) {
            throw new AccessDeniedException("access denied");
        }
        if (r.status() != null) {
            jdbc.update("update replanting_plans set status = ?, updated_at = now() where id = ? and farm_id = ?",
                    r.status(), planId, farmId);
        }
        if (r.nurseryBatchId() != null) {
            jdbc.update("update replanting_plans set nursery_batch_id = ?, updated_at = now() where id = ? and farm_id = ?",
                    r.nurseryBatchId(), planId, farmId);
        }
        if (r.estimatedCostIdr() != null) {
            jdbc.update("update replanting_plans set estimated_cost_idr = ?, updated_at = now() where id = ? and farm_id = ?",
                    r.estimatedCostIdr().setScale(2, RoundingMode.HALF_UP), planId, farmId);
        }
        if (r.notes() != null) {
            jdbc.update("update replanting_plans set notes = ?, updated_at = now() where id = ? and farm_id = ?",
                    blankToNull(r.notes()), planId, farmId);
        }
        return fetchPlan(farmId, planId, true);
    }

    public List<ReplantingPlanDto> listReplantingPlans(UUID farmId, boolean includeCost) {
        return jdbc.query(PLAN_SELECT + " where p.farm_id = ? order by p.planned_year, p.plan_code",
                (rs, i) -> mapPlan(rs, includeCost), farmId);
    }

    public PlantationSummaryDto summary(UUID farmId, boolean includeCost) {
        List<PlantationStandDto> stands = listStands(farmId);
        List<NurseryBatchDto> batches = listNurseryBatches(farmId, false);
        List<ReplantingPlanDto> plans = listReplantingPlans(farmId, includeCost);

        BigDecimal totalArea = BigDecimal.ZERO;
        int totalPalms = 0;
        Map<String, AgeGroupBucketDto> buckets = new LinkedHashMap<>();
        for (String key : List.of("immature", "young_mature", "prime", "old", "replant_due")) {
            buckets.put(key, new AgeGroupBucketDto(key, 0, BigDecimal.ZERO, 0));
        }
        for (PlantationStandDto s : stands) {
            BigDecimal area = s.areaHa() == null ? BigDecimal.ZERO : s.areaHa();
            totalArea = totalArea.add(area);
            totalPalms += s.currentPalmCount();
            AgeGroupBucketDto b = buckets.get(s.ageGroup());
            buckets.put(s.ageGroup(), new AgeGroupBucketDto(
                    s.ageGroup(), b.standCount() + 1, b.totalAreaHa().add(area), b.totalPalms() + s.currentPalmCount()));
        }

        int activeBatches = 0;
        int liveSeedlings = 0;
        for (NurseryBatchDto nb : batches) {
            if (!"depleted".equals(nb.stage()) && !"closed".equals(nb.stage())) {
                activeBatches++;
                liveSeedlings += nb.liveSeedlings();
            }
        }

        int targetSeedlings = 0;
        BigDecimal knownCost = BigDecimal.ZERO;
        int unpriced = 0;
        for (ReplantingPlanDto p : plans) {
            if ("cancelled".equals(p.status())) continue;
            targetSeedlings += p.targetSeedlings();
            if (includeCost) {
                if (p.estimatedCostIdr() == null) unpriced++;
                else knownCost = knownCost.add(p.estimatedCostIdr());
            }
        }

        return new PlantationSummaryDto(
                stands.size(), totalArea, totalPalms, activeBatches, liveSeedlings,
                plans.size(), targetSeedlings,
                includeCost ? knownCost : null,
                includeCost ? unpriced : 0,
                includeCost && unpriced > 0,
                includeCost ? "IDR" : null,
                new ArrayList<>(buckets.values()));
    }

    private static final String PLAN_SELECT =
            "select p.*, b.code as block_code, s.stand_code, nb.batch_code as nursery_batch_code,"
                    + " case when nb.id is null then null"
                    + "   else coalesce((select sum(m.quantity) from nursery_movements m where m.batch_id = nb.id), 0) end as nursery_live"
                    + " from replanting_plans p"
                    + " join blocks b on b.id = p.block_id and b.farm_id = p.farm_id"
                    + " left join plantation_stands s on s.id = p.stand_id and s.farm_id = p.farm_id"
                    + " left join nursery_batches nb on nb.id = p.nursery_batch_id and nb.farm_id = p.farm_id";

    private PlantationStandDto fetchStand(UUID farmId, UUID id, int year) {
        AgeBandRules rules = resolveOilPalmAgeBands(farmId);
        return jdbc.queryForObject(
                "select s.*, b.code as block_code, b.name as block_name,"
                        + " coalesce((select sum(c.delta_count) from plantation_palm_counts c where c.stand_id = s.id), 0) as delta_sum"
                        + " from plantation_stands s join blocks b on b.id = s.block_id and b.farm_id = s.farm_id"
                        + " where s.farm_id = ? and s.id = ?",
                (rs, i) -> mapStand(rs, year, rules), farmId, id);
    }

    private NurseryBatchDto fetchBatch(UUID farmId, UUID id, boolean includeCost) {
        return jdbc.queryForObject(
                "select b.*,"
                        + " coalesce((select sum(m.quantity) from nursery_movements m where m.batch_id = b.id), 0) as live_cnt,"
                        + " coalesce((select sum(-m.quantity) from nursery_movements m where m.batch_id = b.id and m.movement_type in ('cull','mortality')), 0) as culled_cnt,"
                        + " coalesce((select sum(-m.quantity) from nursery_movements m where m.batch_id = b.id and m.movement_type = 'transplant_out'), 0) as tx_cnt"
                        + " from nursery_batches b where b.farm_id = ? and b.id = ?",
                (rs, i) -> mapBatch(rs, includeCost), farmId, id);
    }

    private ReplantingPlanDto fetchPlan(UUID farmId, UUID id, boolean includeCost) {
        return jdbc.queryForObject(PLAN_SELECT + " where p.farm_id = ? and p.id = ?",
                (rs, i) -> mapPlan(rs, includeCost), farmId, id);
    }

    private int farmYear(UUID farmId) {
        String tz = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        return LocalDate.now(ZoneId.of(tz)).getYear();
    }

    private boolean exists(String sql, Object... args) {
        return !jdbc.queryForList(sql, args).isEmpty();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static PlantationStandDto mapStand(java.sql.ResultSet rs, int year, AgeBandRules rules) throws java.sql.SQLException {
        int plantingYear = rs.getInt("planting_year");
        int age = Math.max(0, year - plantingYear);
        int initial = rs.getInt("initial_palm_count");
        int current = initial + rs.getInt("delta_sum");
        BigDecimal area = rs.getBigDecimal("area_ha");
        BigDecimal density = (area != null && area.signum() > 0)
                ? BigDecimal.valueOf(current).divide(area, 2, RoundingMode.HALF_UP) : null;
        return new PlantationStandDto(
                rs.getObject("id", UUID.class), rs.getObject("block_id", UUID.class),
                rs.getString("block_code"), rs.getString("block_name"),
                rs.getString("stand_code"), plantingYear, age, classifyAgeGroup(age, rules),
                rs.getString("crop_variety"), area, initial, current, density,
                rs.getString("status"), rs.getString("notes"));
    }

    private static NurseryBatchDto mapBatch(java.sql.ResultSet rs, boolean includeCost) throws java.sql.SQLException {
        int initial = rs.getInt("initial_seedlings");
        int live = rs.getInt("live_cnt");
        int culled = rs.getInt("culled_cnt");
        int tx = rs.getInt("tx_cnt");
        BigDecimal survival = initial > 0
                ? BigDecimal.valueOf(live + tx).multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(initial), 1, RoundingMode.HALF_UP) : null;
        return new NurseryBatchDto(
                rs.getObject("id", UUID.class), rs.getString("batch_code"), rs.getString("variety"),
                rs.getString("seed_source"), rs.getString("stage"),
                rs.getObject("sown_on", LocalDate.class), rs.getObject("expected_ready_on", LocalDate.class),
                initial, live, culled, tx, survival,
                includeCost ? rs.getBigDecimal("unit_cost_idr") : null,
                includeCost ? rs.getString("currency") : null,
                rs.getString("notes"));
    }

    private static ReplantingPlanDto mapPlan(java.sql.ResultSet rs, boolean includeCost) throws java.sql.SQLException {
        int target = rs.getInt("target_seedlings");
        Number live = (Number) rs.getObject("nursery_live"); // sum() comes back as bigint
        Integer nurseryLive = live == null ? null : live.intValue();
        Integer shortfall = nurseryLive == null ? null : Math.max(0, target - nurseryLive);
        return new ReplantingPlanDto(
                rs.getObject("id", UUID.class), rs.getObject("block_id", UUID.class), rs.getString("block_code"),
                rs.getObject("stand_id", UUID.class), rs.getString("stand_code"),
                rs.getString("plan_code"), rs.getInt("planned_year"), rs.getBigDecimal("area_ha"),
                target, rs.getObject("nursery_batch_id", UUID.class), rs.getString("nursery_batch_code"),
                nurseryLive, shortfall, rs.getString("status"),
                includeCost ? rs.getBigDecimal("estimated_cost_idr") : null,
                includeCost ? rs.getString("currency") : null,
                rs.getString("notes"));
    }
}
