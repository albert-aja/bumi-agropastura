package com.bumi.agropastura.backuppower;

import com.bumi.agropastura.backuppower.BackupPowerDtos.*;
import com.bumi.agropastura.backuppower.BackupPowerReadinessMath.DrillEval;
import com.bumi.agropastura.backuppower.BackupPowerReadinessMath.LoadSummary;
import com.bumi.agropastura.backuppower.BackupPowerReadinessMath.SharedPoolResult;
import com.bumi.agropastura.service.ConflictException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Backup-power readiness service: generator specs, links to cold rooms / water units / pumps,
 * fuel runtime estimation from recorded stock or tank telemetry, and append-only transfer drills.
 * Record-only and advisory-only.
 */
@Service
@RequiredArgsConstructor
public class BackupPowerService {

    private static final BigDecimal THOUSAND = new BigDecimal("1000");
    private static final TypeReference<List<TestedAssetRef>> TESTED_ASSETS_TYPE = new TypeReference<>() {
    };

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    Clock clock = Clock.systemUTC();

    private record GeneratorRow(
            UUID id, String code, String name, String location, String status, BigDecimal engineHours) {
    }

    private record ResolvedAsset(String assetType, UUID assetId, String code, String name, String subtype,
                                 BigDecimal referenceLoadKw) {
    }

    private ZoneId farmZone(UUID farmId) {
        List<String> rows = jdbc.queryForList("select timezone from farms where id = ?", String.class, farmId);
        String tz = (!rows.isEmpty() && rows.get(0) != null && !rows.get(0).isBlank())
                ? rows.get(0).trim()
                : "Asia/Jakarta";
        return ZoneId.of(tz);
    }

    private LocalDate farmToday(UUID farmId) {
        return LocalDate.now(clock.withZone(farmZone(farmId)));
    }

    // ------------------------------------------------------------------ reads

    @Transactional(readOnly = true)
    public BackupPowerOverviewDto overview(UUID farmId, UUID orgId) {
        ZoneId zone = farmZone(farmId);
        LocalDate today = LocalDate.now(clock.withZone(zone));

        List<GeneratorRow> generators = loadGenerators(farmId);
        Map<UUID, GeneratorSpecDto> currentSpecs = loadCurrentSpecs(farmId, today);
        List<FuelItemOptionDto> fuelItems = loadFuelItems(farmId, orgId, today);
        Map<UUID, FuelItemOptionDto> fuelItemById = new HashMap<>();
        for (FuelItemOptionDto fi : fuelItems) {
            fuelItemById.put(fi.id(), fi);
        }

        List<FuelTankOptionDto> fuelTanks = loadFuelTanks(farmId);
        Map<UUID, FuelTankOptionDto> fuelTankById = new HashMap<>();
        for (FuelTankOptionDto ft : fuelTanks) {
            fuelTankById.put(ft.id(), ft);
        }

        Map<UUID, List<GeneratorAssetLinkDto>> linksByGen = loadActiveLinks(farmId, today);
        Set<String> linkedKeys = new HashSet<>();
        for (List<GeneratorAssetLinkDto> list : linksByGen.values()) {
            for (GeneratorAssetLinkDto l : list) {
                linkedKeys.add(l.assetType() + ":" + l.assetId());
            }
        }

        List<CriticalAssetOptionDto> linkableAssets = loadLinkableAssets(farmId, today, linkedKeys);
        List<TransferDrillDto> recentDrills = listDrills(farmId, null, 50);
        Map<UUID, TransferDrillDto> lastDrillByGen = loadLatestDrillsByGenerator(farmId);

        // Shared fuel item burn-rate pools across non-retired generators
        Map<UUID, List<BigDecimal>> burnRatesByFuelItem = new HashMap<>();
        for (GeneratorRow gen : generators) {
            if ("retired".equals(gen.status())) continue;
            GeneratorSpecDto spec = currentSpecs.get(gen.id());
            if (spec != null && spec.fuelItemId() != null) {
                burnRatesByFuelItem
                        .computeIfAbsent(spec.fuelItemId(), k -> new ArrayList<>())
                        .add(spec.fuelConsumptionLPerHr());
            }
        }

        int readyCount = 0;
        int warningCount = 0;
        int criticalCount = 0;
        int retiredCount = 0;
        List<GeneratorReadinessDto> readinessList = new ArrayList<>(generators.size());

        for (GeneratorRow gen : generators) {
            GeneratorSpecDto spec = currentSpecs.get(gen.id());
            List<GeneratorAssetLinkDto> linkedAssets = linksByGen.getOrDefault(gen.id(), List.of());

            // Fuel source resolution (inventory item takes precedence over tank sensor if both set)
            String fuelSource = "none";
            String fuelSourceIssue = null;
            BigDecimal invFuelL = null;
            BigDecimal tankFuelL = null;
            OffsetDateTime tankReadingAt = null;
            BigDecimal effectiveFuelL = null;
            int sharedCount = 0;
            boolean sharedIncomplete = false;
            BigDecimal sharedRuntime = null;

            if (spec != null) {
                if (spec.fuelItemId() != null) {
                    fuelSource = "inventory";
                    FuelItemOptionDto item = fuelItemById.get(spec.fuelItemId());
                    if (item == null || !item.volumeConvertible()) {
                        fuelSourceIssue = "non_volume_uom";
                    } else {
                        invFuelL = item.availableLitres();
                        effectiveFuelL = invFuelL;
                    }
                    if (!"retired".equals(gen.status())) {
                        List<BigDecimal> poolRates = burnRatesByFuelItem.getOrDefault(spec.fuelItemId(), List.of());
                        sharedCount = poolRates.size();
                        if (sharedCount > 1) {
                            SharedPoolResult pool = BackupPowerReadinessMath.computeSharedPoolRuntimeHours(
                                    effectiveFuelL, poolRates);
                            sharedRuntime = pool.runtimeHours();
                            sharedIncomplete = pool.incomplete();
                        }
                    }
                }
                if (spec.fuelTankId() != null) {
                    FuelTankOptionDto tank = fuelTankById.get(spec.fuelTankId());
                    if (tank != null) {
                        tankFuelL = tank.estimatedLitres();
                        tankReadingAt = tank.latestReadingAt();
                        if ("none".equals(fuelSource)) {
                            fuelSource = "fuel_tank";
                            effectiveFuelL = tankFuelL;
                            if (tank.capacityL() == null) {
                                fuelSourceIssue = "missing_tank_capacity";
                            } else if (tank.latestLevelPct() == null) {
                                fuelSourceIssue = "no_tank_reading";
                            }
                        }
                    }
                }
            }

            BigDecimal burnRate = spec == null ? null : spec.fuelConsumptionLPerHr();
            BigDecimal targetRuntime = spec == null ? null : spec.targetRuntimeHours();
            BigDecimal standaloneRuntime = BackupPowerReadinessMath.computeRuntimeHours(effectiveFuelL, burnRate);
            BigDecimal effectiveRuntime = (sharedCount > 1 && !sharedIncomplete && sharedRuntime != null)
                    ? sharedRuntime
                    : standaloneRuntime;
            String fuelStatus = BackupPowerReadinessMath.computeFuelStatus(
                    effectiveFuelL, burnRate, effectiveRuntime, targetRuntime);

            List<BigDecimal> effectiveLoads = linkedAssets.stream()
                    .map(GeneratorAssetLinkDto::effectiveLoadKw)
                    .toList();
            LoadSummary loadSummary = BackupPowerReadinessMath.computeLoadSummary(
                    effectiveLoads, spec == null ? null : spec.ratedKw());

            TransferDrillDto lastDrill = lastDrillByGen.get(gen.id());
            LocalDate lastDrillDate = lastDrill == null ? null
                    : lastDrill.drillAt().atZoneSameInstant(zone).toLocalDate();
            DrillEval drillEval = BackupPowerReadinessMath.computeDrillStatus(
                    lastDrill == null ? null : lastDrill.outcome(),
                    lastDrillDate,
                    spec == null ? null : spec.drillIntervalDays(),
                    today);

            String readiness = BackupPowerReadinessMath.computeReadinessStatus(
                    gen.status(), fuelStatus, drillEval.status(),
                    loadSummary.overloadWarning(), !linkedAssets.isEmpty());

            switch (readiness) {
                case "ready" -> readyCount++;
                case "warning" -> warningCount++;
                case "critical" -> criticalCount++;
                case "retired" -> retiredCount++;
                default -> {
                }
            }

            readinessList.add(new GeneratorReadinessDto(
                    gen.id(), gen.code(), gen.name(), gen.location(), gen.status(), gen.engineHours(),
                    spec, fuelSource, fuelSourceIssue,
                    invFuelL, tankFuelL, tankReadingAt, effectiveFuelL,
                    standaloneRuntime, sharedRuntime, sharedCount, sharedIncomplete, fuelStatus,
                    linkedAssets,
                    loadSummary.knownConnectedLoadKw(), loadSummary.totalConnectedLoadKw(),
                    loadSummary.incomplete(), loadSummary.utilizationPct(), loadSummary.overloadWarning(),
                    lastDrill, drillEval.daysSinceLastDrill(), drillEval.daysUntilDrillDue(),
                    drillEval.status(), readiness));
        }

        int unlinkedCritical = 0;
        int unlinkedTotal = 0;
        for (CriticalAssetOptionDto asset : linkableAssets) {
            if (!asset.linked()) {
                unlinkedTotal++;
                if (asset.criticalPriority()) {
                    unlinkedCritical++;
                }
            }
        }

        return new BackupPowerOverviewDto(
                today, generators.size(), readyCount, warningCount, criticalCount, retiredCount,
                unlinkedCritical, unlinkedTotal,
                readinessList, linkableAssets, fuelItems, fuelTanks, recentDrills);
    }

    @Transactional(readOnly = true)
    public List<GeneratorSpecDto> specVersions(UUID farmId, UUID equipmentId) {
        requireGeneratorOnFarm(farmId, equipmentId, false);
        return jdbc.query(SPEC_SELECT
                        + " where s.farm_id = ? and s.generator_equipment_id = ?"
                        + " order by s.effective_from desc, s.seq desc",
                (rs, i) -> mapSpec(rs), farmId, equipmentId);
    }

    @Transactional(readOnly = true)
    public List<TransferDrillDto> listDrills(UUID farmId, UUID generatorId) {
        return listDrills(farmId, generatorId, 200);
    }

    private List<TransferDrillDto> listDrills(UUID farmId, UUID generatorId, int limit) {
        String base = "select d.id, d.generator_equipment_id, e.code as gen_code, e.name as gen_name,"
                + " d.drill_at, d.outcome, d.transfer_time_sec, d.duration_min, d.load_tested_kw,"
                + " d.fuel_level_before_l, d.fuel_level_after_l, d.tested_assets::text as tested_assets_json,"
                + " d.issues_found, d.notes, d.recorded_by, d.created_at"
                + " from generator_transfer_drills d"
                + " join equipment e on e.id = d.generator_equipment_id and e.farm_id = d.farm_id"
                + " where d.farm_id = ?";
        if (generatorId != null) {
            return jdbc.query(base + " and d.generator_equipment_id = ?"
                            + " order by d.drill_at desc, d.created_at desc limit ?",
                    (rs, i) -> mapDrill(rs), farmId, generatorId, limit);
        }
        return jdbc.query(base + " order by d.drill_at desc, d.created_at desc limit ?",
                (rs, i) -> mapDrill(rs), farmId, limit);
    }

    // ------------------------------------------------------------------ writes

    @Transactional
    public UUID addSpecVersion(UUID farmId, UUID orgId, UUID equipmentId, GeneratorSpecRequest req, UUID user) {
        requireGeneratorOnFarm(farmId, equipmentId, true);
        if (req.fuelItemId() != null) {
            Integer ok = jdbc.queryForObject(
                    "select count(*) from inv_items where id = ? and organization_id = ? and category = 'fuel'",
                    Integer.class, req.fuelItemId(), orgId);
            if (ok == null || ok == 0) {
                throw new IllegalArgumentException("fuelItemId must reference a fuel item in this organization");
            }
        }
        if (req.fuelTankId() != null) {
            Integer ok = jdbc.queryForObject(
                    "select count(*) from tanks where id = ? and farm_id = ? and contents = 'fuel'",
                    Integer.class, req.fuelTankId(), farmId);
            if (ok == null || ok == 0) {
                throw new AccessDeniedException("access denied");
            }
        }
        UUID id = UUID.randomUUID();
        jdbc.update("insert into generator_spec_versions ("
                        + " id, farm_id, generator_equipment_id, effective_from,"
                        + " rated_kva, rated_kw, fuel_consumption_l_per_hr, day_tank_capacity_l,"
                        + " fuel_item_id, fuel_tank_id, target_runtime_hours, drill_interval_days,"
                        + " notes, created_by)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, farmId, equipmentId, Date.valueOf(req.effectiveFrom()),
                req.ratedKva(), req.ratedKw(), req.fuelConsumptionLPerHr(), req.dayTankCapacityL(),
                req.fuelItemId(), req.fuelTankId(), req.targetRuntimeHours(), req.drillIntervalDays(),
                blankToNull(req.notes()), user);
        return id;
    }

    @Transactional
    public UUID linkAsset(UUID farmId, GeneratorAssetLinkRequest req, UUID user) {
        requireGeneratorOnFarm(farmId, req.generatorEquipmentId(), true);
        resolveAssetOnFarm(farmId, req.assetType(), req.assetId(), true);
        String role = (req.backupRole() == null || req.backupRole().isBlank()) ? "primary" : req.backupRole();
        UUID id = UUID.randomUUID();
        int inserted = jdbc.update("insert into generator_asset_links ("
                        + " id, farm_id, generator_equipment_id, asset_type, asset_id,"
                        + " backup_role, estimated_load_kw, transfer_priority, notes, linked_by)"
                        + " values (?,?,?,?,?,?,?,?,?,?)"
                        + " on conflict (farm_id, generator_equipment_id, asset_type, asset_id)"
                        + " where unlinked_at is null do nothing",
                id, farmId, req.generatorEquipmentId(), req.assetType(), req.assetId(),
                role, req.estimatedLoadKw(), req.transferPriority(), blankToNull(req.notes()), user);
        if (inserted == 0) {
            throw new ConflictException("ASSET_ALREADY_LINKED",
                    "this asset is already linked to the selected generator");
        }
        return id;
    }

    @Transactional
    public void unlinkAsset(UUID farmId, UUID linkId, UUID user) {
        List<Timestamp> rows = jdbc.query(
                "select unlinked_at from generator_asset_links where id = ? and farm_id = ? for update",
                (rs, i) -> rs.getTimestamp(1), linkId, farmId);
        if (rows.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        if (rows.get(0) != null) {
            throw new ConflictException("LINK_ALREADY_UNLINKED", "asset link is already unlinked");
        }
        jdbc.update("update generator_asset_links set unlinked_at = now(), unlinked_by = ?"
                        + " where id = ? and farm_id = ?",
                user, linkId, farmId);
    }

    @Transactional
    public UUID logDrill(UUID farmId, TransferDrillRequest req, UUID user) {
        requireGeneratorOnFarm(farmId, req.generatorEquipmentId(), true);

        if (req.fuelLevelBeforeL() != null && req.fuelLevelAfterL() != null
                && req.fuelLevelAfterL().compareTo(req.fuelLevelBeforeL()) > 0) {
            throw new IllegalArgumentException("fuelLevelAfterL cannot exceed fuelLevelBeforeL");
        }
        String issues = blankToNull(req.issuesFound());
        if (!"pass".equals(req.outcome()) && issues == null) {
            throw new IllegalArgumentException("issuesFound is required when outcome is not pass");
        }

        UUID id = req.id() != null ? req.id() : UUID.randomUUID();
        if (req.id() != null) {
            List<Boolean> existing = jdbc.queryForList(
                    "select farm_id = ? and generator_equipment_id = ? and recorded_by = ?"
                            + " from generator_transfer_drills where id = ?",
                    Boolean.class, farmId, req.generatorEquipmentId(), user, req.id());
            if (!existing.isEmpty()) {
                if (Boolean.TRUE.equals(existing.get(0))) {
                    return req.id();
                }
                throw new ConflictException("DRILL_ID_ALREADY_USED", "drill id already used");
            }
        }

        List<TestedAssetRef> resolvedTested = new ArrayList<>();
        if (req.testedAssets() != null) {
            Set<String> seen = new HashSet<>();
            for (TestedAssetRef ref : req.testedAssets()) {
                String k = ref.assetType() + ":" + ref.assetId();
                if (!seen.add(k)) continue;
                ResolvedAsset asset = resolveAssetOnFarm(farmId, ref.assetType(), ref.assetId(), false);
                resolvedTested.add(new TestedAssetRef(asset.assetType(), asset.assetId(), asset.code(), asset.name()));
            }
        }

        String testedJson;
        try {
            testedJson = objectMapper.writeValueAsString(resolvedTested);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("failed to serialize testedAssets", e);
        }

        Timestamp drillAt = Timestamp.from(req.drillAt().toInstant());
        jdbc.update("insert into generator_transfer_drills ("
                        + " id, farm_id, generator_equipment_id, drill_at, outcome,"
                        + " transfer_time_sec, duration_min, load_tested_kw,"
                        + " fuel_level_before_l, fuel_level_after_l, tested_assets,"
                        + " issues_found, notes, recorded_by)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?::jsonb,?,?,?)",
                id, farmId, req.generatorEquipmentId(), drillAt, req.outcome(),
                req.transferTimeSec(), req.durationMin(), req.loadTestedKw(),
                req.fuelLevelBeforeL(), req.fuelLevelAfterL(), testedJson,
                issues, blankToNull(req.notes()), user);
        return id;
    }

    // ------------------------------------------------------------------ private helpers

    private void requireGeneratorOnFarm(UUID farmId, UUID equipmentId, boolean mustBeActive) {
        List<Object[]> rows = jdbc.query(
                "select category, retired from equipment where id = ? and farm_id = ? for share",
                (rs, i) -> new Object[]{rs.getString(1), rs.getBoolean(2)}, equipmentId, farmId);
        if (rows.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        String category = (String) rows.get(0)[0];
        boolean retired = (Boolean) rows.get(0)[1];
        if (!"generator".equals(category)) {
            throw new IllegalArgumentException("equipment must have category generator");
        }
        if (mustBeActive && retired) {
            throw new ConflictException("EQUIPMENT_RETIRED", "generator is retired");
        }
    }

    private ResolvedAsset resolveAssetOnFarm(UUID farmId, String assetType, UUID assetId, boolean requireActive) {
        List<ResolvedAsset> rows = switch (assetType) {
            case "cold_room" -> jdbc.query(
                    "select id, code, name from cold_rooms where id = ? and farm_id = ?",
                    (rs, i) -> new ResolvedAsset("cold_room", rs.getObject(1, UUID.class),
                            rs.getString(2), rs.getString(3), "cold_room", null),
                    assetId, farmId);
            case "water_unit" -> jdbc.query(
                    "select id, code, name, unit_type, is_active from water_units where id = ? and farm_id = ?",
                    (rs, i) -> {
                        if (requireActive && !rs.getBoolean(5)) {
                            throw new ConflictException("ASSET_INACTIVE", "water unit is inactive");
                        }
                        return new ResolvedAsset("water_unit", rs.getObject(1, UUID.class),
                                rs.getString(2), rs.getString(3), rs.getString(4), null);
                    },
                    assetId, farmId);
            case "pump" -> jdbc.query(
                    "select id, code, name, status from pumps where id = ? and farm_id = ?",
                    (rs, i) -> {
                        if (requireActive && "retired".equals(rs.getString(4))) {
                            throw new ConflictException("ASSET_RETIRED", "pump is retired");
                        }
                        return new ResolvedAsset("pump", rs.getObject(1, UUID.class),
                                rs.getString(2), rs.getString(3), "pump", null);
                    },
                    assetId, farmId);
            default -> throw new IllegalArgumentException("unsupported assetType: " + assetType);
        };
        if (rows.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        return rows.get(0);
    }

    private List<GeneratorRow> loadGenerators(UUID farmId) {
        return jdbc.query("select e.id, e.code, e.name, e.location, e.retired,"
                        + " greatest(e.initial_hours, (select max(l.engine_hours) from equipment_logs l"
                        + "   where l.equipment_id = e.id)) as hours,"
                        + " exists (select 1 from equipment_logs b where b.equipment_id = e.id"
                        + "   and b.log_type = 'breakdown' and not exists (select 1 from equipment_logs r"
                        + "   where r.equipment_id = e.id and r.back_in_service"
                        + "   and r.observed_at >= b.observed_at)) as down"
                        + " from equipment e"
                        + " where e.farm_id = ? and e.category = 'generator'"
                        + " order by e.code",
                (rs, i) -> new GeneratorRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("location"),
                        rs.getBoolean("retired") ? "retired"
                                : rs.getBoolean("down") ? "under_repair" : "operational",
                        rs.getBigDecimal("hours")),
                farmId);
    }

    private static final String SPEC_SELECT =
            "select s.id, s.generator_equipment_id, s.effective_from, s.rated_kva, s.rated_kw,"
                    + " s.fuel_consumption_l_per_hr, s.day_tank_capacity_l,"
                    + " s.fuel_item_id, i.code as fuel_item_code, i.name as fuel_item_name, i.uom_code as fuel_item_uom_code,"
                    + " s.fuel_tank_id, t.code as fuel_tank_code, t.name as fuel_tank_name,"
                    + " s.target_runtime_hours, s.drill_interval_days, s.notes, s.created_at"
                    + " from generator_spec_versions s"
                    + " left join inv_items i on i.id = s.fuel_item_id"
                    + " left join tanks t on t.id = s.fuel_tank_id";

    private Map<UUID, GeneratorSpecDto> loadCurrentSpecs(UUID farmId, LocalDate today) {
        Map<UUID, GeneratorSpecDto> map = new HashMap<>();
        jdbc.query("select distinct on (s.generator_equipment_id)"
                        + " s.id, s.generator_equipment_id, s.effective_from, s.rated_kva, s.rated_kw,"
                        + " s.fuel_consumption_l_per_hr, s.day_tank_capacity_l,"
                        + " s.fuel_item_id, i.code as fuel_item_code, i.name as fuel_item_name, i.uom_code as fuel_item_uom_code,"
                        + " s.fuel_tank_id, t.code as fuel_tank_code, t.name as fuel_tank_name,"
                        + " s.target_runtime_hours, s.drill_interval_days, s.notes, s.created_at"
                        + " from generator_spec_versions s"
                        + " left join inv_items i on i.id = s.fuel_item_id"
                        + " left join tanks t on t.id = s.fuel_tank_id"
                        + " where s.farm_id = ? and s.effective_from <= ?"
                        + " order by s.generator_equipment_id, s.effective_from desc, s.seq desc",
                rs -> {
                    map.put(rs.getObject("generator_equipment_id", UUID.class), mapSpec(rs));
                }, farmId, Date.valueOf(today));
        return map;
    }

    private GeneratorSpecDto mapSpec(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new GeneratorSpecDto(
                rs.getObject("id", UUID.class),
                rs.getObject("effective_from", LocalDate.class),
                rs.getBigDecimal("rated_kva"),
                rs.getBigDecimal("rated_kw"),
                rs.getBigDecimal("fuel_consumption_l_per_hr"),
                rs.getBigDecimal("day_tank_capacity_l"),
                rs.getObject("fuel_item_id", UUID.class),
                rs.getString("fuel_item_code"),
                rs.getString("fuel_item_name"),
                rs.getString("fuel_item_uom_code"),
                rs.getObject("fuel_tank_id", UUID.class),
                rs.getString("fuel_tank_code"),
                rs.getString("fuel_tank_name"),
                rs.getBigDecimal("target_runtime_hours"),
                (Integer) rs.getObject("drill_interval_days"),
                rs.getString("notes"),
                toOffset(rs.getTimestamp("created_at")));
    }

    private List<FuelItemOptionDto> loadFuelItems(UUID farmId, UUID orgId, LocalDate today) {
        Map<UUID, BigDecimal[]> totals = new HashMap<>();
        jdbc.query("select l.item_id, coalesce(sum(l.quantity), 0) as on_hand,"
                        + " coalesce(sum(case when lot.expires_on < ? or inv_lot_blocked(lot.id) then l.quantity else 0 end), 0) as blocked"
                        + " from inv_ledger l join inv_lots lot on lot.id = l.lot_id"
                        + " where l.farm_id = ? group by l.item_id",
                rs -> {
                    totals.put(rs.getObject("item_id", UUID.class),
                            new BigDecimal[]{rs.getBigDecimal("on_hand"), rs.getBigDecimal("blocked")});
                },
                Date.valueOf(today), farmId);

        Map<UUID, BigDecimal> reserved = new HashMap<>();
        jdbc.query("select item_id, coalesce(sum(quantity - fulfilled_quantity), 0) as res"
                        + " from inv_reservations where farm_id = ? and status = 'active' group by item_id",
                rs -> {
                    reserved.put(rs.getObject("item_id", UUID.class), rs.getBigDecimal("res"));
                },
                farmId);

        return jdbc.query("select i.id, i.code, i.name, i.uom_code, u.dimension, u.to_base_factor"
                        + " from inv_items i"
                        + " left join uom_definitions u on u.code = i.uom_code"
                        + " where i.organization_id = ? and i.category = 'fuel'"
                        + " order by i.code",
                (rs, i) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    String dimension = rs.getString("dimension");
                    BigDecimal factor = rs.getBigDecimal("to_base_factor");
                    boolean convertible = "volume".equals(dimension) && factor != null;
                    BigDecimal[] t = totals.getOrDefault(id, new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
                    BigDecimal res = reserved.getOrDefault(id, BigDecimal.ZERO);
                    BigDecimal available = t[0].subtract(t[1]).subtract(res).max(BigDecimal.ZERO);
                    BigDecimal availL = BackupPowerReadinessMath.toLitres(available, dimension, factor);
                    return new FuelItemOptionDto(
                            id, rs.getString("code"), rs.getString("name"), rs.getString("uom_code"),
                            convertible, available, availL);
                }, orgId);
    }

    private List<FuelTankOptionDto> loadFuelTanks(UUID farmId) {
        return jdbc.query("select t.id, t.code, t.name, t.capacity_l,"
                        + " tr.value as level_pct, tr.ts as reading_at"
                        + " from tanks t"
                        + " left join lateral ("
                        + "   select r.value, r.ts"
                        + "     from device_attachments a"
                        + "     join telemetry_readings r on r.device_id = a.device_id and r.farm_id = a.farm_id"
                        + "    where a.farm_id = t.farm_id and a.target_type = 'tank' and a.target_id = t.id"
                        + "      and r.channel = 'fuel_level_pct' and r.quality = 'measured'"
                        + "      and r.ts <@ a.valid_during"
                        + "    order by r.ts desc, r.seq desc"
                        + "    limit 1"
                        + " ) tr on true"
                        + " where t.farm_id = ? and t.contents = 'fuel'"
                        + " order by t.code",
                (rs, i) -> {
                    BigDecimal cap = rs.getBigDecimal("capacity_l");
                    BigDecimal pct = rs.getBigDecimal("level_pct");
                    BigDecimal est = BackupPowerReadinessMath.estimateTankLitres(cap, pct);
                    return new FuelTankOptionDto(
                            rs.getObject("id", UUID.class),
                            rs.getString("code"),
                            rs.getString("name"),
                            cap,
                            pct,
                            est,
                            toOffset(rs.getTimestamp("reading_at")));
                }, farmId);
    }

    private Map<UUID, List<GeneratorAssetLinkDto>> loadActiveLinks(UUID farmId, LocalDate today) {
        Map<String, ResolvedAsset> assetLookup = new HashMap<>();
        for (ResolvedAsset a : loadAllAssets(farmId, today)) {
            assetLookup.put(a.assetType() + ":" + a.assetId(), a);
        }
        Map<UUID, List<GeneratorAssetLinkDto>> out = new HashMap<>();
        jdbc.query("select id, generator_equipment_id, asset_type, asset_id, backup_role,"
                        + " estimated_load_kw, transfer_priority, notes, linked_at"
                        + " from generator_asset_links"
                        + " where farm_id = ? and unlinked_at is null"
                        + " order by coalesce(transfer_priority, 999), linked_at",
                rs -> {
                    UUID genId = rs.getObject("generator_equipment_id", UUID.class);
                    String assetType = rs.getString("asset_type");
                    UUID assetId = rs.getObject("asset_id", UUID.class);
                    ResolvedAsset meta = assetLookup.get(assetType + ":" + assetId);
                    BigDecimal est = rs.getBigDecimal("estimated_load_kw");
                    BigDecimal ref = meta == null ? null : meta.referenceLoadKw();
                    BigDecimal eff = BackupPowerReadinessMath.firstNonNull(est, ref);
                    out.computeIfAbsent(genId, k -> new ArrayList<>()).add(new GeneratorAssetLinkDto(
                            rs.getObject("id", UUID.class),
                            genId,
                            assetType,
                            assetId,
                            meta == null ? null : meta.code(),
                            meta == null ? null : meta.name(),
                            meta == null ? assetType : meta.subtype(),
                            rs.getString("backup_role"),
                            est,
                            ref,
                            eff,
                            (Integer) rs.getObject("transfer_priority"),
                            rs.getString("notes"),
                            toOffset(rs.getTimestamp("linked_at"))));
                }, farmId);
        return out;
    }

    private List<ResolvedAsset> loadAllAssets(UUID farmId, LocalDate today) {
        List<ResolvedAsset> out = new ArrayList<>();
        // Cold rooms + latest installed_capacity_w -> kW
        out.addAll(jdbc.query("select c.id, c.code, c.name, s.installed_capacity_w"
                        + " from cold_rooms c"
                        + " left join lateral ("
                        + "   select installed_capacity_w from cold_room_spec_versions v"
                        + "    where v.farm_id = c.farm_id and v.cold_room_id = c.id and v.effective_from <= ?"
                        + "    order by v.effective_from desc, v.version desc limit 1"
                        + " ) s on true"
                        + " where c.farm_id = ? order by c.code",
                (rs, i) -> {
                    BigDecimal watts = rs.getBigDecimal("installed_capacity_w");
                    BigDecimal kw = watts == null ? null : watts.divide(THOUSAND, 3, RoundingMode.HALF_UP);
                    return new ResolvedAsset("cold_room", rs.getObject("id", UUID.class),
                            rs.getString("code"), rs.getString("name"), "cold_room", kw);
                }, Date.valueOf(today), farmId));

        // Active water units
        out.addAll(jdbc.query("select id, code, name, unit_type from water_units"
                        + " where farm_id = ? and is_active = true order by code",
                (rs, i) -> new ResolvedAsset("water_unit", rs.getObject("id", UUID.class),
                        rs.getString("code"), rs.getString("name"), rs.getString("unit_type"), null),
                farmId));

        // Non-retired pumps + latest rated_power_w -> kW
        out.addAll(jdbc.query("select p.id, p.code, p.name, pp.rated_power_w"
                        + " from pumps p"
                        + " left join lateral ("
                        + "   select rated_power_w from pump_power_versions v"
                        + "    where v.farm_id = p.farm_id and v.pump_id = p.id and v.effective_from <= ?"
                        + "    order by v.effective_from desc, v.seq desc limit 1"
                        + " ) pp on true"
                        + " where p.farm_id = ? and p.status <> 'retired' order by p.code",
                (rs, i) -> {
                    BigDecimal watts = rs.getBigDecimal("rated_power_w");
                    BigDecimal kw = watts == null ? null : watts.divide(THOUSAND, 3, RoundingMode.HALF_UP);
                    return new ResolvedAsset("pump", rs.getObject("id", UUID.class),
                            rs.getString("code"), rs.getString("name"), "pump", kw);
                }, Date.valueOf(today), farmId));
        return out;
    }

    private List<CriticalAssetOptionDto> loadLinkableAssets(UUID farmId, LocalDate today, Set<String> linkedKeys) {
        return loadAllAssets(farmId, today).stream()
                .map(a -> new CriticalAssetOptionDto(
                        a.assetType(),
                        a.assetId(),
                        a.code(),
                        a.name(),
                        a.subtype(),
                        BackupPowerReadinessMath.isCriticalAssetPriority(a.assetType(), a.subtype()),
                        a.referenceLoadKw(),
                        linkedKeys.contains(a.assetType() + ":" + a.assetId())))
                .toList();
    }

    private Map<UUID, TransferDrillDto> loadLatestDrillsByGenerator(UUID farmId) {
        Map<UUID, TransferDrillDto> out = new HashMap<>();
        jdbc.query("select distinct on (d.generator_equipment_id)"
                        + " d.id, d.generator_equipment_id, e.code as gen_code, e.name as gen_name,"
                        + " d.drill_at, d.outcome, d.transfer_time_sec, d.duration_min, d.load_tested_kw,"
                        + " d.fuel_level_before_l, d.fuel_level_after_l, d.tested_assets::text as tested_assets_json,"
                        + " d.issues_found, d.notes, d.recorded_by, d.created_at"
                        + " from generator_transfer_drills d"
                        + " join equipment e on e.id = d.generator_equipment_id and e.farm_id = d.farm_id"
                        + " where d.farm_id = ?"
                        + " order by d.generator_equipment_id, d.drill_at desc, d.created_at desc",
                rs -> {
                    out.put(rs.getObject("generator_equipment_id", UUID.class), mapDrill(rs));
                },
                farmId);
        return out;
    }

    private TransferDrillDto mapDrill(java.sql.ResultSet rs) throws java.sql.SQLException {
        List<TestedAssetRef> tested = List.of();
        String json = rs.getString("tested_assets_json");
        if (json != null && !json.isBlank()) {
            try {
                tested = objectMapper.readValue(json, TESTED_ASSETS_TYPE);
            } catch (JsonProcessingException ignored) {
                tested = List.of();
            }
        }
        return new TransferDrillDto(
                rs.getObject("id", UUID.class),
                rs.getObject("generator_equipment_id", UUID.class),
                rs.getString("gen_code"),
                rs.getString("gen_name"),
                toOffset(rs.getTimestamp("drill_at")),
                rs.getString("outcome"),
                (Integer) rs.getObject("transfer_time_sec"),
                (Integer) rs.getObject("duration_min"),
                rs.getBigDecimal("load_tested_kw"),
                rs.getBigDecimal("fuel_level_before_l"),
                rs.getBigDecimal("fuel_level_after_l"),
                tested,
                rs.getString("issues_found"),
                rs.getString("notes"),
                rs.getObject("recorded_by", UUID.class),
                toOffset(rs.getTimestamp("created_at")));
    }

    private static OffsetDateTime toOffset(Timestamp ts) {
        return ts == null ? null : ts.toInstant().atOffset(ZoneOffset.UTC);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
