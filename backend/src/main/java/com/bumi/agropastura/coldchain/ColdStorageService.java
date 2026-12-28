package com.bumi.agropastura.coldchain;

import com.bumi.agropastura.coldchain.ColdStorageDtos.*;
import com.bumi.agropastura.engine.modules.cold.ColdHeatLoadModule;
import com.bumi.agropastura.engine.modules.cold.ColdHeatLoadModule.*;
import com.bumi.agropastura.engine.modules.cold.ColdStorageModule;
import com.bumi.agropastura.engine.modules.cold.ColdStorageModule.*;
import com.bumi.agropastura.engine.modules.cold.ColdUnitCostModule;
import com.bumi.agropastura.engine.modules.cold.ColdUnitCostModule.*;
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
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cold-room physics specs, rates, energy logs, and cold.{heat_load,storage,unit_cost}@1 evaluation.
 * Open without post_production or water_iot. Cost fields masked to null below MANAGER.
 * Posts at most one idempotent SHRINK_ADJ per (lot_id, calc_date) strictly after entry date.
 */
@Service
@RequiredArgsConstructor
public class ColdStorageService implements ModuleRunner {

    private static final TypeReference<List<Map<String, Object>>> LIST_MAP = new TypeReference<>() {};
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final ModuleRunRecorder recorder;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    @Override
    public String subjectType(String moduleKey) {
        return switch (moduleKey) {
            case ColdHeatLoadModule.KEY, ColdStorageModule.KEY, ColdUnitCostModule.KEY -> ColdHeatLoadModule.SUBJECT;
            default -> null;
        };
    }

    @Override
    public ModuleRunRecorder.Outcome run(String key, UUID farmId, UUID coldRoomId, LocalDate date,
                                         String idempotencyKey, UUID requestedBy) {
        return recorder.run(
                new ModuleRunRecorder.Request(key, farmId, ColdHeatLoadModule.SUBJECT, coldRoomId, date,
                        idempotencyKey, requestedBy, false),
                day -> switch (key) {
                    case ColdHeatLoadModule.KEY -> prepareHeatLoad(farmId, coldRoomId, day);
                    case ColdStorageModule.KEY -> prepareStorage(farmId, coldRoomId, day);
                    case ColdUnitCostModule.KEY -> prepareUnitCost(farmId, coldRoomId, day);
                    default -> throw new IllegalArgumentException("unsupported cold module: " + key);
                });
    }

    public List<ColdRoomSummaryDto> listRooms(UUID farmId) {
        return jdbc.query("""
                select r.id, r.code, r.name,
                       coalesce(b.lot_count, 0) as active_lot_count,
                       coalesce(b.total_kg, 0) as total_balance_kg,
                       (s.id is not null) as has_spec,
                       coalesce(s.is_placeholder, false) as has_placeholder_spec
                  from cold_rooms r
                  left join lateral (
                      select count(*)::int as lot_count, sum(bal) as total_kg
                        from (
                            select m.lot_id, sum(m.quantity_kg) as bal
                              from cold_lot_movements m
                             where m.farm_id = r.farm_id and m.cold_room_id = r.id
                             group by m.lot_id
                            having sum(m.quantity_kg) > 0
                        ) active
                  ) b on true
                  left join lateral (
                      select id, is_placeholder
                        from cold_room_spec_versions sv
                       where sv.cold_room_id = r.id and sv.farm_id = r.farm_id
                       order by sv.effective_from desc, sv.version desc limit 1
                  ) s on true
                 where r.farm_id = ?
                 order by r.code
                """, (rs, i) -> new ColdRoomSummaryDto(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getInt("active_lot_count"),
                rs.getBigDecimal("total_balance_kg"),
                rs.getBoolean("has_spec"),
                rs.getBoolean("has_placeholder_spec")), farmId);
    }

    public List<ColdRoomSpecDto> listSpecs(UUID farmId, UUID coldRoomId) {
        requireRoom(farmId, coldRoomId);
        return jdbc.query("""
                select id, cold_room_id, version, effective_from, volume_m3, surfaces::text as surfaces_text,
                       design_temp_c, design_rh_pct, installed_capacity_w, compressor_run_time_h,
                       ach_per_day, equip_load_w, pulldown_hours, defrost_windows::text as defrost_text,
                       defrost_heat_kwh_day, is_placeholder, notes
                  from cold_room_spec_versions
                 where farm_id = ? and cold_room_id = ?
                 order by effective_from desc, version desc
                """, (rs, i) -> mapSpec(rs), farmId, coldRoomId);
    }

    @Transactional
    public ColdRoomSpecDto createSpec(UUID farmId, UUID coldRoomId, ColdRoomSpecCreateRequest r, UUID user) {
        requireRoom(farmId, coldRoomId);
        Integer nextVer = jdbc.queryForObject(
                "select coalesce(max(version), 0) + 1 from cold_room_spec_versions where cold_room_id = ?",
                Integer.class, coldRoomId);
        String surfacesJson = writeJson(r.surfaces() == null ? List.of() : r.surfaces());
        String defrostJson = writeJson(r.defrostWindows() == null ? List.of() : r.defrostWindows());
        UUID id = jdbc.queryForObject("""
                insert into cold_room_spec_versions (
                    cold_room_id, farm_id, version, effective_from, volume_m3, surfaces,
                    design_temp_c, design_rh_pct, installed_capacity_w, compressor_run_time_h,
                    ach_per_day, equip_load_w, pulldown_hours, defrost_windows,
                    defrost_heat_kwh_day, notes, created_by)
                values (?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?)
                returning id
                """, UUID.class,
                coldRoomId, farmId, nextVer, Date.valueOf(r.effectiveFrom()), r.volumeM3(), surfacesJson,
                r.designTempC(), r.designRhPct(), r.installedCapacityW(),
                r.compressorRunTimeH() == null ? BigDecimal.valueOf(18.0) : r.compressorRunTimeH(),
                r.achPerDay() == null ? BigDecimal.ZERO : r.achPerDay(),
                r.equipLoadW() == null ? BigDecimal.ZERO : r.equipLoadW(),
                r.pulldownHours() == null ? BigDecimal.valueOf(18.0) : r.pulldownHours(),
                defrostJson,
                r.defrostHeatKwhDay() == null ? BigDecimal.ZERO : r.defrostHeatKwhDay(),
                r.notes(), user);
        return listSpecs(farmId, coldRoomId).stream().filter(s -> id.equals(s.id())).findFirst().orElseThrow();
    }

    public List<ColdRoomRateDto> listRates(UUID farmId, UUID coldRoomId) {
        requireRoom(farmId, coldRoomId);
        return jdbc.query("""
                select id, cold_room_id, version, effective_from, tariff_per_kwh,
                       maintenance_per_day, labor_per_day, currency, is_placeholder, notes
                  from cold_room_rate_versions
                 where farm_id = ? and cold_room_id = ?
                 order by effective_from desc, version desc
                """, (rs, i) -> new ColdRoomRateDto(
                rs.getObject("id", UUID.class),
                rs.getObject("cold_room_id", UUID.class),
                rs.getInt("version"),
                rs.getDate("effective_from").toLocalDate(),
                rs.getBigDecimal("tariff_per_kwh"),
                rs.getBigDecimal("maintenance_per_day"),
                rs.getBigDecimal("labor_per_day"),
                rs.getString("currency"),
                rs.getBoolean("is_placeholder"),
                rs.getString("notes")), farmId, coldRoomId);
    }

    @Transactional
    public ColdRoomRateDto createRate(UUID farmId, UUID coldRoomId, ColdRoomRateCreateRequest r, UUID user) {
        requireRoom(farmId, coldRoomId);
        Integer nextVer = jdbc.queryForObject(
                "select coalesce(max(version), 0) + 1 from cold_room_rate_versions where cold_room_id = ?",
                Integer.class, coldRoomId);
        String curr = r.currency() == null || r.currency().isBlank() ? "IDR" : r.currency().toUpperCase();
        UUID id = jdbc.queryForObject("""
                insert into cold_room_rate_versions (
                    cold_room_id, farm_id, version, effective_from, tariff_per_kwh,
                    maintenance_per_day, labor_per_day, currency, notes, created_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                returning id
                """, UUID.class,
                coldRoomId, farmId, nextVer, Date.valueOf(r.effectiveFrom()), r.tariffPerKwh(),
                r.maintenancePerDay() == null ? BigDecimal.ZERO : r.maintenancePerDay(),
                r.laborPerDay() == null ? BigDecimal.ZERO : r.laborPerDay(),
                curr, r.notes(), user);
        return listRates(farmId, coldRoomId).stream().filter(s -> id.equals(s.id())).findFirst().orElseThrow();
    }

    public List<ColdRoomEnergyLogDto> listEnergyLogs(UUID farmId, UUID coldRoomId) {
        requireRoom(farmId, coldRoomId);
        return jdbc.query("""
                select id, cold_room_id, log_date, kwh, source, notes
                  from cold_room_energy_logs
                 where farm_id = ? and cold_room_id = ?
                 order by log_date desc, created_at desc
                """, (rs, i) -> new ColdRoomEnergyLogDto(
                rs.getObject("id", UUID.class),
                rs.getObject("cold_room_id", UUID.class),
                rs.getDate("log_date").toLocalDate(),
                rs.getBigDecimal("kwh"),
                rs.getString("source"),
                rs.getString("notes")), farmId, coldRoomId);
    }

    @Transactional
    public ColdRoomEnergyLogDto createEnergyLog(UUID farmId, UUID coldRoomId, ColdRoomEnergyLogCreateRequest r, UUID user) {
        requireRoom(farmId, coldRoomId);
        String source = r.source() == null || r.source().isBlank() ? "manual" : r.source();
        jdbc.update("""
                insert into cold_room_energy_logs (id, farm_id, cold_room_id, log_date, kwh, source, notes, recorded_by)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """, r.id(), farmId, coldRoomId, Date.valueOf(r.logDate()), r.kwh(), source, r.notes(), user);
        return listEnergyLogs(farmId, coldRoomId).stream().filter(l -> r.id().equals(l.id())).findFirst().orElseThrow();
    }

    public HeatLoadAnalysisDto heatLoadAnalysis(UUID farmId, UUID coldRoomId, LocalDate date) {
        requireRoom(farmId, coldRoomId);
        LocalDate d = date != null ? date : farmToday(farmId);
        ColdRoomSpecDto spec = specOn(farmId, coldRoomId, d);
        HeatLoadInput in = buildHeatLoadInput(farmId, coldRoomId, d, spec, Map.of());
        HeatLoadOutput out = ColdHeatLoadModule.compute(in);
        UUID runId = latestRunId(ColdHeatLoadModule.KEY, coldRoomId, d);
        return new HeatLoadAnalysisDto(
                coldRoomId, d, runId,
                out.qTransW(), out.qInfW(), out.qEquipW(),
                out.qProductDayKwh(), out.qProductPeakW(), out.qDefrostKwh(), out.qDailyKwh(),
                out.requiredCapacityW(), out.peakPulldownW(), out.installedCapacityW(),
                out.dailyUtilizationPct(), out.peakUtilizationPct(),
                out.ambientEnthalpyKjKg(), out.roomEnthalpyKjKg(),
                out.flags(), out.incomplete(), out.missing(),
                spec != null && spec.placeholder());
    }

    public ColdStorageAnalysisDto storageAnalysis(UUID farmId, UUID coldRoomId, LocalDate date) {
        requireRoom(farmId, coldRoomId);
        LocalDate d = date != null ? date : farmToday(farmId);
        ColdRoomSpecDto spec = specOn(farmId, coldRoomId, d);
        ZoneId tz = farmZone(farmId);
        StorageInput in = buildStorageInput(farmId, coldRoomId, d, tz, spec, Map.of());
        StorageOutput out = ColdStorageModule.compute(in);
        UUID runId = latestRunId(ColdStorageModule.KEY, coldRoomId, d);
        List<LotShrinkPostingDto> postings = out.shrinkPostings().stream()
                .map(p -> new LotShrinkPostingDto(UUID.fromString(p.lotId()), p.shrinkKg(), p.holdDays(), p.agingWarn()))
                .toList();
        return new ColdStorageAnalysisDto(
                coldRoomId, d, runId,
                out.mktC(), out.tempMinObservedC(), out.tempMaxObservedC(), out.rhMeanPct(),
                out.doorOpenTotalMin(), out.defrostExcursionHours(), out.nonDefrostExcursionHours(),
                out.totalShrinkKg(), postings, out.flags(), out.incomplete(), out.missing());
    }

    public ColdUnitCostAnalysisDto unitCostAnalysis(UUID farmId, UUID coldRoomId, LocalDate date, boolean showCosts) {
        requireRoom(farmId, coldRoomId);
        LocalDate d = date != null ? date : farmToday(farmId);
        ColdRoomRateDto rate = rateOn(farmId, coldRoomId, d);
        UnitCostInput in = buildUnitCostInput(farmId, coldRoomId, d, rate, Map.of());
        UnitCostOutput out = ColdUnitCostModule.compute(in);
        UUID runId = latestRunId(ColdUnitCostModule.KEY, coldRoomId, d);
        if (!showCosts) {
            return new ColdUnitCostAnalysisDto(
                    coldRoomId, d, runId, null, null, null, null,
                    out.totalMassKg(), null, out.currency(), List.of(),
                    out.flags(), out.incomplete(), out.missing());
        }
        List<LotCostAllocationDto> allocs = out.lotAllocations().stream()
                .map(a -> new LotCostAllocationDto(UUID.fromString(a.lotId()), a.openingMassKg(),
                        a.massSharePct(), a.allocatedCost(), a.costPerKgDay()))
                .toList();
        return new ColdUnitCostAnalysisDto(
                coldRoomId, d, runId,
                out.energyCost(), out.maintenanceCost(), out.laborCost(), out.totalDailyCost(),
                out.totalMassKg(), out.avgCostPerKgDay(), out.currency(),
                allocs, out.flags(), out.incomplete(), out.missing());
    }

    public ModuleRunRecorder.Outcome runToday(String moduleKey, UUID farmId, UUID coldRoomId, LocalDate date, UUID user) {
        requireRoom(farmId, coldRoomId);
        LocalDate d = date != null ? date : farmToday(farmId);
        return run(moduleKey, farmId, coldRoomId, d,
                moduleKey + ":" + coldRoomId + ":" + d + ":" + clock.instant().toEpochMilli(), user);
    }

    private ModuleRunRecorder.Prepared prepareHeatLoad(UUID farmId, UUID coldRoomId, ModuleRunRecorder.Day day) {
        ColdRoomSpecDto spec = specOn(farmId, coldRoomId, day.date());
        if (spec != null) day.ref("cold_room_spec_version", spec.id(), Map.of());
        HeatLoadInput in = buildHeatLoadInput(farmId, coldRoomId, day.date(), spec, day.config().getConfig());
        return new ModuleRunRecorder.Prepared(
                new ColdHeatLoadModule(in),
                new ModuleRunRecorder.AlertScope(null, false, false, false, Set.of(),
                        d -> d, code -> ColdHeatLoadModule.SUBJECT + ":" + coldRoomId + ":" + code),
                null);
    }

    private ModuleRunRecorder.Prepared prepareStorage(UUID farmId, UUID coldRoomId, ModuleRunRecorder.Day day) {
        ColdRoomSpecDto spec = specOn(farmId, coldRoomId, day.date());
        if (spec != null) day.ref("cold_room_spec_version", spec.id(), Map.of());
        StorageInput in = buildStorageInput(farmId, coldRoomId, day.date(), day.tz(), spec, day.config().getConfig());
        StorageOutput preview = ColdStorageModule.compute(in);
        return new ModuleRunRecorder.Prepared(
                new ColdStorageModule(in),
                new ModuleRunRecorder.AlertScope(null, false, false, false, Set.of(),
                        d -> d, code -> ColdStorageModule.SUBJECT + ":" + coldRoomId + ":" + code),
                stored -> postDailyShrink(farmId, coldRoomId, day.date(), day.tz(), stored.runId(), preview));
    }

    private ModuleRunRecorder.Prepared prepareUnitCost(UUID farmId, UUID coldRoomId, ModuleRunRecorder.Day day) {
        ColdRoomRateDto rate = rateOn(farmId, coldRoomId, day.date());
        if (rate != null) day.ref("cold_room_rate_version", rate.id(), Map.of());
        List<Map<String, Object>> energy = jdbc.queryForList(
                "select id, kwh from cold_room_energy_logs where farm_id = ? and cold_room_id = ? and log_date = ?"
                        + " order by created_at desc limit 1", farmId, coldRoomId, Date.valueOf(day.date()));
        if (!energy.isEmpty()) {
            day.ref("cold_room_energy_log", (UUID) energy.get(0).get("id"), Map.of());
        }
        UnitCostInput in = buildUnitCostInput(farmId, coldRoomId, day.date(), rate, day.config().getConfig());
        return new ModuleRunRecorder.Prepared(
                new ColdUnitCostModule(in),
                new ModuleRunRecorder.AlertScope(null, false, false, false, Set.of(),
                        d -> d, code -> ColdUnitCostModule.SUBJECT + ":" + coldRoomId + ":" + code),
                null);
    }

    private void postDailyShrink(UUID farmId, UUID coldRoomId, LocalDate calcDate, ZoneId tz,
                                 UUID runId, StorageOutput out) {
        if (out.shrinkPostings().isEmpty()) return;
        Instant movedAt = calcDate.atStartOfDay(tz).toInstant();
        for (LotShrinkPosting p : out.shrinkPostings()) {
            if (p.shrinkKg() == null || p.shrinkKg().signum() <= 0) continue;
            UUID lotId = UUID.fromString(p.lotId());
            jdbc.update("""
                    insert into cold_lot_movements (
                        id, farm_id, lot_id, cold_room_id, movement_type, moved_at, calc_date,
                        quantity_kg, source_run_id, recorded_by, reason)
                    values (?, ?, ?, ?, 'SHRINK_ADJ', ?, ?, ?, ?, null, 'daily storage shrink')
                    on conflict (lot_id, calc_date)
                    where movement_type = 'SHRINK_ADJ' and reverses_movement_id is null
                    do nothing
                    """,
                    UUID.randomUUID(), farmId, lotId, coldRoomId,
                    Timestamp.from(movedAt), Date.valueOf(calcDate),
                    p.shrinkKg().negate(), runId);
        }
    }

    private HeatLoadInput buildHeatLoadInput(UUID farmId, UUID coldRoomId, LocalDate date,
                                             ColdRoomSpecDto spec, Map<String, Object> cfg) {
        double airDensity = numOr(cfg.get("air_density_kg_m3"), ColdHeatLoadModule.DEFAULT_AIR_DENSITY);
        double atmKpa = numOr(cfg.get("atm_pressure_kpa"), ColdHeatLoadModule.DEFAULT_ATM_KPA);
        double ambientTemp = numOr(cfg.get("default_ambient_temp_c"), 30.0);
        double ambientRh = numOr(cfg.get("default_ambient_rh_pct"), 75.0);

        List<SurfaceSpec> surfaces = spec == null ? List.of() : spec.surfaces().stream()
                .map(s -> new SurfaceSpec(s.surface(), s.uWM2K(), s.areaM2()))
                .toList();

        List<ProductEntry> entries = jdbc.query("""
                select m.lot_id, m.quantity_kg, coalesce(m.entry_temp_c, l.entry_temp_c) as entry_temp_c,
                       v.params::text as params_text
                  from cold_lot_movements m
                  join cold_chain_lots l on l.id = m.lot_id
                  join product_profile_versions v on v.id = l.product_profile_version_id
                 where m.farm_id = ? and m.cold_room_id = ?
                   and m.movement_type in ('CHILL_IN', 'PROCESS_OUT')
                   and m.quantity_kg > 0
                   and (m.calc_date = ? or m.moved_at::date = ?)
                """, (rs, i) -> {
            Map<String, Object> p = parseMap(rs.getString("params_text"));
            return new ProductEntry(
                    rs.getObject("lot_id", UUID.class).toString(),
                    rs.getBigDecimal("quantity_kg").doubleValue(),
                    num(rs.getObject("entry_temp_c")),
                    numOr(p.get("cp_above_freezing_kj_kg_k"), 3.5),
                    num(p.get("cp_below_freezing_kj_kg_k")),
                    num(p.get("latent_heat_kj_kg")),
                    num(p.get("freezing_point_c")));
        }, farmId, coldRoomId, Date.valueOf(date), Date.valueOf(date));

        return new HeatLoadInput(
                spec == null || spec.volumeM3() == null ? null : spec.volumeM3().doubleValue(),
                surfaces,
                spec == null || spec.designTempC() == null ? null : spec.designTempC().doubleValue(),
                spec == null || spec.designRhPct() == null ? null : spec.designRhPct().doubleValue(),
                ambientTemp, ambientRh, true,
                spec == null || spec.installedCapacityW() == null ? null : spec.installedCapacityW().doubleValue(),
                spec == null || spec.compressorRunTimeH() == null ? null : spec.compressorRunTimeH().doubleValue(),
                spec == null || spec.achPerDay() == null ? 0.0 : spec.achPerDay().doubleValue(),
                spec == null || spec.equipLoadW() == null ? 0.0 : spec.equipLoadW().doubleValue(),
                spec == null || spec.pulldownHours() == null ? 18.0 : spec.pulldownHours().doubleValue(),
                spec == null || spec.defrostHeatKwhDay() == null ? 0.0 : spec.defrostHeatKwhDay().doubleValue(),
                airDensity, atmKpa, entries);
    }

    private StorageInput buildStorageInput(UUID farmId, UUID coldRoomId, LocalDate date, ZoneId tz,
                                           ColdRoomSpecDto spec, Map<String, Object> cfg) {
        double deltaH = numOr(cfg.get("mkt_delta_h_kj_mol"), ColdStorageModule.DEFAULT_DELTA_H_KJ_MOL);
        double doorLimit = numOr(cfg.get("door_open_spike_min"), 30.0);
        double agingRatio = numOr(cfg.get("hold_aging_warn_ratio"), 0.8);

        List<DefrostWindow> defrosts = spec == null ? List.of() : spec.defrostWindows().stream()
                .map(w -> new DefrostWindow(LocalTime.parse(w.startTime()), w.durationMin()))
                .toList();

        Instant dayStart = date.atStartOfDay(tz).toInstant();
        Instant dayEnd = date.plusDays(1).atStartOfDay(tz).toInstant();
        List<HourlyReading> readings = loadHourlyReadings(farmId, coldRoomId, dayStart, dayEnd, tz);
        boolean stale = readings.isEmpty();

        List<ActiveLot> lots = jdbc.query("""
                select l.id,
                       min(coalesce(m.calc_date, m.moved_at::date)) filter (where m.movement_type in ('CHILL_IN', 'PROCESS_OUT')) as entry_date,
                       sum(m.quantity_kg) filter (where coalesce(m.calc_date, m.moved_at::date) < ? or m.movement_type in ('CHILL_IN', 'PROCESS_OUT')) as open_kg,
                       v.params::text as params_text
                  from cold_lot_movements m
                  join cold_chain_lots l on l.id = m.lot_id
                  join product_profile_versions v on v.id = l.product_profile_version_id
                 where m.farm_id = ? and m.cold_room_id = ?
                   and coalesce(m.calc_date, m.moved_at::date) <= ?
                   and m.movement_type <> 'SHRINK_ADJ'
                 group by l.id, v.params
                having sum(m.quantity_kg) > 0
                """, (rs, i) -> {
            Date ed = rs.getDate("entry_date");
            Map<String, Object> p = parseMap(rs.getString("params_text"));
            Integer maxHold = p.get("max_hold_days") instanceof Number n ? n.intValue() : null;
            BigDecimal openBd = rs.getBigDecimal("open_kg");
            return new ActiveLot(
                    rs.getObject("id", UUID.class).toString(),
                    ed == null ? date : ed.toLocalDate(),
                    openBd == null ? 0.0 : openBd.doubleValue(),
                    numOr(p.get("daily_storage_shrink_pct"), 0.0),
                    maxHold,
                    num(p.get("temp_min_c")),
                    num(p.get("temp_max_c")),
                    num(p.get("rh_min_pct")));
        }, Date.valueOf(date), farmId, coldRoomId, Date.valueOf(date));

        Double designMin = spec != null && spec.designTempC() != null ? spec.designTempC().doubleValue() - 2.0 : 0.0;
        Double designMax = spec != null && spec.designTempC() != null ? spec.designTempC().doubleValue() + 2.0 : 4.0;
        Double designRhMin = spec != null && spec.designRhPct() != null ? spec.designRhPct().doubleValue() - 5.0 : null;

        return new StorageInput(date, designMin, designMax, designRhMin,
                deltaH, doorLimit, agingRatio, stale, defrosts, readings, lots);
    }

    private UnitCostInput buildUnitCostInput(UUID farmId, UUID coldRoomId, LocalDate date,
                                             ColdRoomRateDto rate, Map<String, Object> cfg) {
        Double kwh = jdbc.query(
                "select kwh from cold_room_energy_logs where farm_id = ? and cold_room_id = ? and log_date = ?"
                        + " order by created_at desc limit 1",
                (rs, i) -> rs.getBigDecimal("kwh").doubleValue(),
                farmId, coldRoomId, Date.valueOf(date))
                .stream().findFirst().orElse(null);

        List<LotMass> lots = jdbc.query("""
                select m.lot_id, sum(m.quantity_kg) as open_kg
                  from cold_lot_movements m
                 where m.farm_id = ? and m.cold_room_id = ?
                   and coalesce(m.calc_date, m.moved_at::date) <= ?
                 group by m.lot_id
                having sum(m.quantity_kg) > 0
                """, (rs, i) -> new LotMass(
                rs.getObject("lot_id", UUID.class).toString(),
                rs.getBigDecimal("open_kg").doubleValue()),
                farmId, coldRoomId, Date.valueOf(date));

        String curr = rate != null ? rate.currency() : String.valueOf(cfg.getOrDefault("currency", "IDR"));
        return new UnitCostInput(
                kwh,
                rate == null || rate.tariffPerKwh() == null ? null : rate.tariffPerKwh().doubleValue(),
                rate == null || rate.maintenancePerDay() == null ? 0.0 : rate.maintenancePerDay().doubleValue(),
                rate == null || rate.laborPerDay() == null ? 0.0 : rate.laborPerDay().doubleValue(),
                curr, lots);
    }

    private List<HourlyReading> loadHourlyReadings(UUID farmId, UUID coldRoomId,
                                                   Instant start, Instant end, ZoneId tz) {
        return jdbc.query("""
                select period_start,
                       max(case when channel = 'temp_c' then mean_value end) as temp_c,
                       max(case when channel = 'rh_pct' then mean_value end) as rh_pct,
                       max(case when channel = 'door_open' then time_above_min end) as door_min
                  from telemetry_features
                 where farm_id = ? and subject_type = 'cold_room' and subject_id = ?
                   and period_type = 'hour' and is_current = true
                   and period_start >= ? and period_start < ?
                 group by period_start
                 order by period_start
                """, (rs, i) -> {
            ZonedDateTime zdt = rs.getTimestamp("period_start").toInstant().atZone(tz);
            return new HourlyReading(
                    zdt.toLocalTime(),
                    num(rs.getObject("temp_c")),
                    num(rs.getObject("rh_pct")),
                    num(rs.getObject("door_min")));
        }, farmId, coldRoomId, Timestamp.from(start), Timestamp.from(end));
    }

    private ColdRoomSpecDto specOn(UUID farmId, UUID coldRoomId, LocalDate date) {
        List<ColdRoomSpecDto> rows = jdbc.query("""
                select id, cold_room_id, version, effective_from, volume_m3, surfaces::text as surfaces_text,
                       design_temp_c, design_rh_pct, installed_capacity_w, compressor_run_time_h,
                       ach_per_day, equip_load_w, pulldown_hours, defrost_windows::text as defrost_text,
                       defrost_heat_kwh_day, is_placeholder, notes
                  from cold_room_spec_versions
                 where farm_id = ? and cold_room_id = ? and effective_from <= ?
                 order by effective_from desc, version desc limit 1
                """, (rs, i) -> mapSpec(rs), farmId, coldRoomId, Date.valueOf(date));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private ColdRoomRateDto rateOn(UUID farmId, UUID coldRoomId, LocalDate date) {
        List<ColdRoomRateDto> rows = jdbc.query("""
                select id, cold_room_id, version, effective_from, tariff_per_kwh,
                       maintenance_per_day, labor_per_day, currency, is_placeholder, notes
                  from cold_room_rate_versions
                 where farm_id = ? and cold_room_id = ? and effective_from <= ?
                 order by effective_from desc, version desc limit 1
                """, (rs, i) -> new ColdRoomRateDto(
                rs.getObject("id", UUID.class),
                rs.getObject("cold_room_id", UUID.class),
                rs.getInt("version"),
                rs.getDate("effective_from").toLocalDate(),
                rs.getBigDecimal("tariff_per_kwh"),
                rs.getBigDecimal("maintenance_per_day"),
                rs.getBigDecimal("labor_per_day"),
                rs.getString("currency"),
                rs.getBoolean("is_placeholder"),
                rs.getString("notes")), farmId, coldRoomId, Date.valueOf(date));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private ColdRoomSpecDto mapSpec(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ColdRoomSpecDto(
                rs.getObject("id", UUID.class),
                rs.getObject("cold_room_id", UUID.class),
                rs.getInt("version"),
                rs.getDate("effective_from").toLocalDate(),
                rs.getBigDecimal("volume_m3"),
                parseSurfaces(rs.getString("surfaces_text")),
                rs.getBigDecimal("design_temp_c"),
                rs.getBigDecimal("design_rh_pct"),
                rs.getBigDecimal("installed_capacity_w"),
                rs.getBigDecimal("compressor_run_time_h"),
                rs.getBigDecimal("ach_per_day"),
                rs.getBigDecimal("equip_load_w"),
                rs.getBigDecimal("pulldown_hours"),
                parseDefrosts(rs.getString("defrost_text")),
                rs.getBigDecimal("defrost_heat_kwh_day"),
                rs.getBoolean("is_placeholder"),
                rs.getString("notes"));
    }

    private UUID latestRunId(String moduleKey, UUID coldRoomId, LocalDate date) {
        return jdbc.query(
                "select run_id from calculation_results"
                        + " where module_key = ? and subject_type = ? and subject_id = ? and period_start = ?"
                        + " order by is_latest_accepted desc, created_at desc limit 1",
                (rs, i) -> rs.getObject(1, UUID.class),
                moduleKey, ColdHeatLoadModule.SUBJECT, coldRoomId, Date.valueOf(date))
                .stream().findFirst().orElse(null);
    }

    private void requireRoom(UUID farmId, UUID coldRoomId) {
        if (jdbc.queryForList("select 1 from cold_rooms where id = ? and farm_id = ?", coldRoomId, farmId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
    }

    private ZoneId farmZone(UUID farmId) {
        String tz = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        return ZoneId.of(tz == null ? "Asia/Jakarta" : tz);
    }

    private LocalDate farmToday(UUID farmId) {
        return LocalDate.now(clock.withZone(farmZone(farmId)));
    }

    private List<SurfaceSpecDto> parseSurfaces(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        try {
            List<Map<String, Object>> list = json.readValue(raw, LIST_MAP);
            List<SurfaceSpecDto> out = new ArrayList<>();
            for (Map<String, Object> m : list) {
                out.add(new SurfaceSpecDto(
                        String.valueOf(m.getOrDefault("surface", "wall")),
                        numOr(m.get("uWM2K"), numOr(m.get("u_w_m2_k"), 0.0)),
                        numOr(m.get("areaM2"), numOr(m.get("area_m2"), 0.0))));
            }
            return out;
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<DefrostWindowDto> parseDefrosts(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        try {
            List<Map<String, Object>> list = json.readValue(raw, LIST_MAP);
            List<DefrostWindowDto> out = new ArrayList<>();
            for (Map<String, Object> m : list) {
                String start = String.valueOf(m.getOrDefault("startTime", m.getOrDefault("start_time", "00:00")));
                int dur = (int) numOr(m.get("durationMin"), numOr(m.get("duration_min"), 0));
                if (dur > 0) out.add(new DefrostWindowDto(start, dur));
            }
            return out;
        } catch (Exception e) {
            return List.of();
        }
    }

    private Map<String, Object> parseMap(String raw) {
        if (raw == null || raw.isBlank()) return Map.of();
        try {
            return json.readValue(raw, MAP);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String writeJson(Object obj) {
        try {
            return json.writeValueAsString(obj);
        } catch (Exception e) {
            throw new IllegalArgumentException("invalid JSON payload");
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
}
