package com.bumi.agropastura.coldchain;

import com.bumi.agropastura.coldchain.ColdChainDtos.*;
import com.bumi.agropastura.engine.modules.meat.MeatCarcassModule;
import com.bumi.agropastura.engine.modules.meat.MeatCarcassModule.CarcassInput;
import com.bumi.agropastura.engine.modules.meat.MeatCarcassModule.CarcassOutput;
import com.bumi.agropastura.service.ModuleRunRecorder;
import com.bumi.agropastura.service.ModuleRunner;
import com.bumi.agropastura.service.ConflictException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import com.bumi.agropastura.loss.LossDtos.LossType;
import com.bumi.agropastura.loss.LossReviewService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Simple carcass/cold-lot entry, append-only movement ledger, and meat.carcass@1 evaluation.
 * Open without post_production or water_iot. Costs masked to null below MANAGER.
 */
@Service
@RequiredArgsConstructor
public class ColdChainService implements ModuleRunner {

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final ModuleRunRecorder recorder;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;
    private final LossReviewService losses;

    @Override
    public String subjectType(String moduleKey) {
        return MeatCarcassModule.KEY.equals(moduleKey) ? MeatCarcassModule.SUBJECT : null;
    }

    @Override
    public ModuleRunRecorder.Outcome run(String key, UUID farmId, UUID lotId, LocalDate date,
                                         String idempotencyKey, UUID requestedBy) {
        return recorder.run(
                new ModuleRunRecorder.Request(key, farmId, MeatCarcassModule.SUBJECT, lotId, date,
                        idempotencyKey, requestedBy, false),
                day -> prepare(farmId, lotId, day));
    }

    public List<ProductProfileDto> productProfiles(UUID organizationId) {
        return jdbc.query("""
                select p.id as profile_id, v.id as version_id, p.code, p.name, p.category,
                       v.version, v.effective_from, v.is_placeholder, v.params::text as params_text, v.notes
                  from product_profiles p
                  join lateral (
                      select id, version, effective_from, is_placeholder, params, notes
                        from product_profile_versions v2
                       where v2.product_profile_id = p.id
                       order by v2.version desc limit 1
                  ) v on true
                 where p.organization_id is null or p.organization_id = ?
                 order by p.code
                """, (rs, i) -> new ProductProfileDto(
                rs.getObject("profile_id", UUID.class),
                rs.getObject("version_id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("category"),
                rs.getInt("version"),
                rs.getDate("effective_from").toLocalDate(),
                rs.getBoolean("is_placeholder"),
                parseMap(rs.getString("params_text")),
                rs.getString("notes")), organizationId);
    }

    public List<ColdChainLotDto> listLots(UUID farmId) {
        return jdbc.query("""
                select l.id, l.trace_lot_id, t.lot_code, l.product_profile_version_id,
                       p.code as product_code, p.name as product_name,
                       l.source_group_id, l.source_animal_id, l.slaughtered_or_packed_on,
                       l.head_count, l.live_weight_kg, l.entry_temp_c, l.notes,
                       coalesce((select sum(m.quantity_kg) from cold_lot_movements m where m.lot_id = l.id), 0) as balance_kg
                  from cold_chain_lots l
                  join trace_lots t on t.id = l.trace_lot_id
                  join product_profile_versions v on v.id = l.product_profile_version_id
                  join product_profiles p on p.id = v.product_profile_id
                 where l.farm_id = ?
                 order by l.slaughtered_or_packed_on desc, l.created_at desc
                """, (rs, i) -> new ColdChainLotDto(
                rs.getObject("id", UUID.class),
                rs.getObject("trace_lot_id", UUID.class),
                rs.getString("lot_code"),
                rs.getObject("product_profile_version_id", UUID.class),
                rs.getString("product_code"),
                rs.getString("product_name"),
                rs.getObject("source_group_id", UUID.class),
                rs.getObject("source_animal_id", UUID.class),
                rs.getDate("slaughtered_or_packed_on").toLocalDate(),
                (Integer) rs.getObject("head_count"),
                rs.getBigDecimal("live_weight_kg"),
                rs.getBigDecimal("entry_temp_c"),
                rs.getBigDecimal("balance_kg"),
                rs.getString("notes")), farmId);
    }

    @Transactional
    public ColdChainLotDto createLot(UUID farmId, UUID orgId, ColdChainLotCreateRequest r, UUID user) {
        guardHalalFoodLot(farmId, r.sourceGroupId(), r.sourceAnimalId());
        UUID traceLotId = UUID.randomUUID();
        String code = r.lotCode() != null && !r.lotCode().isBlank()
                ? r.lotCode().trim()
                : "COLD-" + r.id().toString().substring(0, 8).toUpperCase();
        BigDecimal qty = r.liveWeightKg() != null ? r.liveWeightKg() : BigDecimal.ONE;
        jdbc.update("""
                insert into trace_lots (id, organization_id, farm_id, lot_code, lot_kind,
                    origin_domain, origin_entity_id, quantity, uom_code, status, created_by)
                values (?, ?, ?, ?, 'livestock_output', 'cold_chain', ?, ?, 'kg', 'active', ?)
                """, traceLotId, orgId, farmId, code, r.id(), qty, user);
        jdbc.update("""
                insert into cold_chain_lots (id, farm_id, trace_lot_id, product_profile_version_id,
                    source_group_id, source_animal_id, slaughtered_or_packed_on,
                    head_count, live_weight_kg, entry_temp_c, notes, created_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, r.id(), farmId, traceLotId, r.productProfileVersionId(),
                r.sourceGroupId(), r.sourceAnimalId(), Date.valueOf(r.slaughteredOrPackedOn()),
                r.headCount(), r.liveWeightKg(), r.entryTempC(), r.notes(), user);
        return listLots(farmId).stream().filter(l -> r.id().equals(l.id())).findFirst().orElseThrow();
    }

    private void guardHalalFoodLot(UUID farmId, UUID sourceGroupId, UUID sourceAnimalId) {
        Boolean halal = jdbc.queryForObject("select halal_designated from farms where id = ?", Boolean.class, farmId);
        if (!Boolean.TRUE.equals(halal)) return;
        UUID groupId = sourceGroupId;
        if (groupId == null && sourceAnimalId != null) {
            List<UUID> gids = jdbc.queryForList(
                    "select group_id from lvs_animals where id = ? and farm_id = ?", UUID.class, sourceAnimalId, farmId);
            if (!gids.isEmpty()) groupId = gids.get(0);
        }
        if (groupId == null) return;
        List<String> species = jdbc.queryForList(
                "select species from animal_groups where id = ?", String.class, groupId);
        boolean isPorcine = !species.isEmpty() && "pig".equalsIgnoreCase(species.get(0));
        if (!isPorcine) {
            Integer pigProfile = jdbc.queryForObject("""
                    select count(*) from herd_profile_assignments a
                      join species_profile_versions v on v.id = a.species_profile_version_id
                      join species_profiles p on p.id = v.species_profile_id
                     where a.group_id = ? and (lower(p.species_key) = 'pig' or upper(p.code) = 'PIG')
                    """, Integer.class, groupId);
            isPorcine = pigProfile != null && pigProfile > 0;
        }
        if (isPorcine) {
            throw new ConflictException("HALAL_ESTATE_PORCINE_FORBIDDEN: porcine livestock outputs cannot enter Halal-designated food lots");
        }
    }

    public List<ColdLotMovementDto> listMovements(UUID farmId, UUID lotId) {
        requireLot(farmId, lotId);
        return jdbc.query("""
                select id, lot_id, cold_room_id, movement_type, moved_at, calc_date,
                       quantity_kg, cut_breakdown::text as cut_text, entry_temp_c,
                       reverses_movement_id, source_run_id, reason
                  from cold_lot_movements
                 where farm_id = ? and lot_id = ?
                 order by moved_at desc, created_at desc
                """, (rs, i) -> {
            Timestamp ts = rs.getTimestamp("moved_at");
            Date cd = rs.getDate("calc_date");
            return new ColdLotMovementDto(
                    rs.getObject("id", UUID.class),
                    rs.getObject("lot_id", UUID.class),
                    rs.getObject("cold_room_id", UUID.class),
                    rs.getString("movement_type"),
                    ts == null ? null : OffsetDateTime.ofInstant(ts.toInstant(), ZoneOffset.UTC),
                    cd == null ? null : cd.toLocalDate(),
                    rs.getBigDecimal("quantity_kg"),
                    parseMap(rs.getString("cut_text")),
                    rs.getBigDecimal("entry_temp_c"),
                    rs.getObject("reverses_movement_id", UUID.class),
                    rs.getObject("source_run_id", UUID.class),
                    rs.getString("reason"));
        }, farmId, lotId);
    }

    @Transactional
    public ColdLotMovementDto addMovement(UUID farmId, UUID lotId, ColdLotMovementCreateRequest r, UUID user) {
        requireLot(farmId, lotId);
        if (r.quantityKg().signum() == 0) {
            throw new IllegalArgumentException("quantityKg must be non-zero");
        }
        boolean spoilage = "SPOILAGE_OUT".equals(r.movementType());
        if (spoilage && (r.quantityKg().signum() > 0 || r.reason() == null || r.reason().isBlank())) {
            throw new IllegalArgumentException("spoilage needs a negative quantityKg and a reason");
        }
        if ("REVERSAL".equals(r.movementType())) {
            // locked as a rejected loss review locks it, since a rejection writes a reversal too
            jdbc.queryForList("select id from cold_chain_lots where id = ? and farm_id = ? for update", lotId, farmId);
            if (r.reversesMovementId() != null) {
                requireReversible(farmId, lotId, r.reversesMovementId(), r.quantityKg());
            }
            if (r.quantityKg().signum() > 0) ColdLotBalance.requireGiveBack(jdbc, lotId, r.quantityKg());
        }
        String cutJson = writeJson(r.cutBreakdown());
        jdbc.update("""
                insert into cold_lot_movements (id, farm_id, lot_id, cold_room_id, movement_type,
                    moved_at, calc_date, quantity_kg, cut_breakdown, entry_temp_c,
                    reverses_movement_id, recorded_by, reason)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?)
                """, r.id(), farmId, lotId, r.coldRoomId(), r.movementType(),
                Timestamp.from(r.movedAt().toInstant()),
                r.calcDate() == null ? null : Date.valueOf(r.calcDate()),
                r.quantityKg(), cutJson, r.entryTempC(), r.reversesMovementId(), user, r.reason());
        if (spoilage) {
            Timestamp movedAt = Timestamp.from(r.movedAt().toInstant());
            losses.onRecorded(farmId, LossType.COLD_SPOILAGE, r.id(), lotId, losses.farmDay(farmId, movedAt),
                    null, r.quantityKg().negate(), user);
        }
        return listMovements(farmId, lotId).stream().filter(m -> r.id().equals(m.id())).findFirst().orElseThrow();
    }

    /** A movement is reversed on its own lot, and a spoilage never gives back more than it took. */
    private void requireReversible(UUID farmId, UUID lotId, UUID movementId, BigDecimal quantityKg) {
        String type = jdbc.queryForList("select movement_type from cold_lot_movements"
                        + " where id = ? and farm_id = ? and lot_id = ?", String.class, movementId, farmId, lotId)
                .stream().findFirst()
                .orElseThrow(() -> new IllegalArgumentException("reversesMovementId is not a movement of this lot"));
        if (!"SPOILAGE_OUT".equals(type)) return;
        BigDecimal left = jdbc.queryForObject("select sum(quantity_kg) from cold_lot_movements where lot_id = ?"
                        + " and (id = ? or (reverses_movement_id = ? and movement_type = 'REVERSAL'))",
                BigDecimal.class, lotId, movementId, movementId);
        if (left.add(quantityKg).signum() > 0) {
            throw new ConflictException("this spoilage was already reversed, or the reversal is larger than what is left");
        }
    }

    public CarcassAnalysisDto carcassAnalysis(UUID farmId, UUID lotId, boolean showCosts) {
        Map<String, Object> lot = loadLot(farmId, lotId);
        CarcassInput in = buildCarcassInput(farmId, lotId, lot, 0.5, null);
        CarcassOutput out = MeatCarcassModule.compute(in);
        UUID latestRunId = jdbc.query(
                "select run_id from calculation_results where module_key = ? and subject_type = ? and subject_id = ?"
                        + " order by is_latest_accepted desc, period_start desc, created_at desc limit 1",
                (rs, i) -> rs.getObject(1, UUID.class),
                MeatCarcassModule.KEY, MeatCarcassModule.SUBJECT, lotId)
                .stream().findFirst().orElse(null);

        return new CarcassAnalysisDto(
                lotId, latestRunId, out.shrunkLwKg(),
                out.predictedHcwKg(), out.predictedCcwKg(),
                out.predictedSaleableKg(), out.predictedBoneKg(), out.predictedTrimKg(), out.predictedOffalKg(),
                out.massBalanceDeltaKg(),
                bd(in.actualHcwKg()), bd(in.actualCcwKg()), bd(in.acceptedBuyerKg()),
                showCosts ? out.costPerKgHcw() : null,
                showCosts ? out.costPerKgCcw() : null,
                out.flags(), out.incomplete(), out.missing(),
                Boolean.TRUE.equals(lot.get("is_placeholder")));
    }

    public ModuleRunRecorder.Outcome runCarcassToday(UUID farmId, UUID lotId, UUID user) {
        loadLot(farmId, lotId);
        String tz = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(tz)));
        return run(MeatCarcassModule.KEY, farmId, lotId, today,
                "carcass:" + lotId + ":" + today + ":" + clock.instant().toEpochMilli(), user);
    }

    private ModuleRunRecorder.Prepared prepare(UUID farmId, UUID lotId, ModuleRunRecorder.Day day) {
        Map<String, Object> lot = loadLot(farmId, lotId);
        double tol = day.config().getConfig().get("mass_tolerance_kg") instanceof Number n ? n.doubleValue() : 0.5;
        CarcassInput in = buildCarcassInput(farmId, lotId, lot, tol, day);
        day.ref("cold_chain_lot", lotId, Map.of());
        day.ref("product_profile_version", (UUID) lot.get("product_profile_version_id"), Map.of());
        return new ModuleRunRecorder.Prepared(
                new MeatCarcassModule(in),
                new ModuleRunRecorder.AlertScope(null, false, false, false, Set.of(),
                        d -> d, code -> MeatCarcassModule.SUBJECT + ":" + lotId + ":" + code),
                null);
    }

    private CarcassInput buildCarcassInput(UUID farmId, UUID lotId, Map<String, Object> lot,
                                           double massTolKg, ModuleRunRecorder.Day day) {
        Map<String, Object> p = parseMap((String) lot.get("params_text"));
        List<ColdLotMovementDto> movs = listMovements(farmId, lotId);

        Double actualHcw = null, actualCcw = null, actualSale = null, actualBone = null, actualTrim = null, accepted = null;
        for (ColdLotMovementDto m : movs) {
            if (day != null) day.ref("cold_lot_movement", m.id(), Map.of("type", m.movementType()));
            Map<String, Object> cb = m.cutBreakdown();
            if (cb == null) continue;
            if ("PROCESS_OUT".equals(m.movementType())) {
                if (actualHcw == null) actualHcw = num(cb.get("hcw_kg"));
                if (actualCcw == null) actualCcw = num(cb.get("ccw_kg"));
                if (actualSale == null) actualSale = num(cb.get("saleable_kg"));
                if (actualBone == null) actualBone = num(cb.get("bone_kg"));
                if (actualTrim == null) actualTrim = num(cb.get("trim_kg"));
            } else if ("DISPATCH_OUT".equals(m.movementType()) && accepted == null) {
                accepted = num(cb.get("buyer_accepted_kg"));
            }
        }

        return new CarcassInput(
                num(lot.get("live_weight_kg")),
                num(p.get("live_shrink_pct")),
                num(p.get("dressing_pct_of_shrunk_lw")),
                num(p.get("cooler_shrink_pct")),
                num(p.get("saleable_yield_pct")),
                num(p.get("bone_pct")),
                num(p.get("trim_pct")),
                num(p.get("offal_pct_of_shrunk_lw")),
                numOr(p.get("mass_tolerance_kg"), massTolKg),
                actualHcw, actualCcw, actualSale, actualBone, actualTrim, accepted,
                null, false);
    }

    private void requireLot(UUID farmId, UUID lotId) {
        if (jdbc.queryForList("select 1 from cold_chain_lots where id = ? and farm_id = ?", lotId, farmId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
    }

    private Map<String, Object> loadLot(UUID farmId, UUID lotId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select l.id, l.product_profile_version_id, l.live_weight_kg,
                       v.params::text as params_text, v.is_placeholder
                  from cold_chain_lots l
                  join product_profile_versions v on v.id = l.product_profile_version_id
                 where l.id = ? and l.farm_id = ?
                """, lotId, farmId);
        if (rows.isEmpty()) throw new AccessDeniedException("access denied");
        return rows.get(0);
    }

    private Map<String, Object> parseMap(String raw) {
        if (raw == null || raw.isBlank()) return Map.of();
        try {
            return json.readValue(raw, MAP);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String writeJson(Map<String, Object> map) {
        if (map == null || map.isEmpty()) return null;
        try {
            return json.writeValueAsString(map);
        } catch (Exception e) {
            throw new IllegalArgumentException("invalid cutBreakdown JSON");
        }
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

    private static BigDecimal bd(Double v) {
        return v == null || !Double.isFinite(v) ? null : BigDecimal.valueOf(v);
    }
}
