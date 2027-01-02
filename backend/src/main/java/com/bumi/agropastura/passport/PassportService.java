package com.bumi.agropastura.passport;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.health.CareCaseService;
import com.bumi.agropastura.livestock.LivestockDtos.MotherStateDto;
import com.bumi.agropastura.livestock.MotherCareReader;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.milestones.MilestoneDtos.MilestoneEstimateDto;
import com.bumi.agropastura.milestones.MilestoneEstimatorService;
import com.bumi.agropastura.passport.PassportDtos.AssetPassportDto;
import com.bumi.agropastura.passport.PassportDtos.NewbornDto;
import com.bumi.agropastura.passport.PassportDtos.PassportCareCaseSummaryDto;
import com.bumi.agropastura.passport.PassportDtos.PassportCostRollupDto;
import com.bumi.agropastura.passport.PassportDtos.PassportCurvePointDto;
import com.bumi.agropastura.passport.PassportDtos.PassportEventDto;
import com.bumi.agropastura.passport.PassportDtos.PassportHoldDto;
import com.bumi.agropastura.passport.PassportDtos.PassportLineageNodeDto;
import com.bumi.agropastura.passport.PassportDtos.PassportLotDto;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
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

/**
 * Read-only Single-Page Asset Passport assembler.
 * Strict farm tenancy on every lookup, zero-vs-missing preserved as null, and
 * financial costRollup masked to null unless caller is MANAGER+ with ag_business enabled.
 */
@Service
@RequiredArgsConstructor
public class PassportService {

    public static final Set<String> SUPPORTED_TYPES = Set.of("block", "zone", "animal", "herd", "water_unit");
    private static final int MAX_EVENTS = 25;
    private static final int MAX_CURVE_POINTS = 60;
    private static final int MAX_LOTS = 20;

    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final CareCaseService careCases;
    private final MilestoneEstimatorService milestones;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;
    private final MotherCareReader mothers;

    public AssetPassportDto getPassport(UUID farmId, String rawType, UUID assetId, Role role) {
        String assetType = normalizeType(rawType);
        Farm farm = farms.selectById(farmId);
        if (farm == null) {
            throw new AccessDeniedException("access denied");
        }
        ZoneId zoneId = safeZone(farm.getTimezone());
        ZonedDateTime farmNow = clock.instant().atZone(zoneId);
        LocalDate today = farmNow.toLocalDate();
        boolean showCost = role.atLeast(Role.MANAGER) && modules.isEnabled(farm.getOrganizationId(), "ag_business");

        return switch (assetType) {
            case "block" -> buildBlockPassport(farm, assetId, today, farmNow, showCost);
            case "zone" -> buildZonePassport(farm, assetId, today, farmNow, showCost);
            case "animal" -> buildAnimalPassport(farm, assetId, today, farmNow, showCost);
            case "herd" -> buildHerdPassport(farm, assetId, today, farmNow, showCost);
            case "water_unit" -> buildWaterUnitPassport(farm, assetId, today, farmNow, showCost);
            default -> throw new IllegalArgumentException("unsupported asset type: " + rawType);
        };
    }

    public static String normalizeType(String rawType) {
        if (rawType == null || rawType.isBlank()) {
            throw new IllegalArgumentException("assetType is required");
        }
        String norm = rawType.trim().toLowerCase();
        if (!SUPPORTED_TYPES.contains(norm)) {
            throw new IllegalArgumentException("unsupported asset type: " + rawType);
        }
        return norm;
    }

    private AssetPassportDto buildBlockPassport(Farm farm, UUID blockId, LocalDate today, ZonedDateTime farmNow, boolean showCost) {
        UUID farmId = farm.getId();
        Map<String, Object> block = querySingleRow(
                "select id, code, name from blocks where id = ? and farm_id = ?",
                blockId, farmId);
        if (block == null) {
            throw new AccessDeniedException("access denied");
        }

        List<PassportLineageNodeDto> lineage = new ArrayList<>();
        lineage.add(new PassportLineageNodeDto("farm", farmId, null, farm.getName(), "parent"));
        lineage.add(new PassportLineageNodeDto("block", blockId, str(block.get("code")), str(block.get("name")), "self"));

        List<Map<String, Object>> childZones = jdbc.queryForList(
                "select id, code, name from zones where farm_id = ? and block_id = ? order by code asc limit 25",
                farmId, blockId);
        Set<UUID> zoneIds = new LinkedHashSet<>();
        for (Map<String, Object> z : childZones) {
            UUID zId = uuid(z.get("id"));
            if (zId != null) {
                zoneIds.add(zId);
                lineage.add(new PassportLineageNodeDto("zone", zId, str(z.get("code")), str(z.get("name")), "child"));
            }
        }

        List<PassportEventDto> events = new ArrayList<>();
        List<PassportCurvePointDto> curve = new ArrayList<>();
        List<Map<String, Object>> palmRows = jdbc.queryForList(
                "select harvest_date, observed_at, bunch_count, total_weight_kg from palm_harvest_entries"
                        + " where farm_id = ? and block_id = ? order by observed_at desc limit ?",
                farmId, blockId, MAX_EVENTS);
        for (Map<String, Object> r : palmRows) {
            BigDecimal wt = dec(r.get("total_weight_kg"));
            Integer bunches = r.get("bunch_count") instanceof Number n ? n.intValue() : null;
            String val = wt != null ? wt.toPlainString() + " kg" : (bunches != null ? bunches + " bunches" : null);
            events.add(new PassportEventDto("palm_harvest", instant(r.get("observed_at")), "FFB harvest", val));
        }

        List<Map<String, Object>> palmCurve = jdbc.queryForList(
                "select harvest_date, sum(total_weight_kg) as total_kg from palm_harvest_entries"
                        + " where farm_id = ? and block_id = ? and total_weight_kg is not null"
                        + " group by harvest_date order by harvest_date desc limit ?",
                farmId, blockId, MAX_CURVE_POINTS);
        for (Map<String, Object> r : palmCurve) {
            BigDecimal v = dec(r.get("total_kg"));
            LocalDate d = localDate(r.get("harvest_date"));
            if (v != null && d != null) {
                curve.add(new PassportCurvePointDto(d, v, "kg", "FFB Yield"));
            }
        }
        Collections.reverse(curve);

        List<PassportHoldDto> holds = new ArrayList<>();
        List<PassportLotDto> lots = List.of();
        PassportCostRollupDto cost = null;

        if (!zoneIds.isEmpty()) {
            holds.addAll(loadZoneHolds(farmId, new ArrayList<>(zoneIds), today));
            Set<UUID> origins = new LinkedHashSet<>(zoneIds);
            origins.add(blockId);
            List<UUID> batchIds = loadBatchIdsForZones(farmId, new ArrayList<>(zoneIds));
            origins.addAll(batchIds);
            lots = loadLotsForOrigins(farmId, origins);
            appendInventoryHoldEvents(farmId, lots, holds);
            if (showCost && !batchIds.isEmpty()) {
                cost = loadLatestCostRollup(farmId, "batch", batchIds);
            }
        } else {
            lots = loadLotsForOrigins(farmId, Set.of(blockId));
            appendInventoryHoldEvents(farmId, lots, holds);
        }

        sortAndTrimEvents(events);
        List<MilestoneEstimateDto> est = milestones.forAsset(farmId, farm.getOrganizationId(), "block", blockId, today);
        return new AssetPassportDto(
                "block", blockId, farmId,
                str(block.get("code")), str(block.get("name")), "active",
                null, false, farmNow.toOffsetDateTime().toString(),
                lineage, events, curve, holds, cost, lots, List.of(), null, List.of(), est);
    }

    private AssetPassportDto buildZonePassport(Farm farm, UUID zoneId, LocalDate today, ZonedDateTime farmNow, boolean showCost) {
        UUID farmId = farm.getId();
        Map<String, Object> zone = querySingleRow(
                "select z.id, z.code, z.name, z.block_id, z.is_active,"
                        + " b.code as block_code, b.name as block_name,"
                        + " sp.name as soil_profile_name"
                        + " from zones z"
                        + " left join blocks b on b.id = z.block_id and b.farm_id = z.farm_id"
                        + " left join soil_profile_versions spv on spv.id = z.soil_profile_version_id"
                        + " left join soil_profiles sp on sp.id = spv.soil_profile_id"
                        + " where z.id = ? and z.farm_id = ?",
                zoneId, farmId);
        if (zone == null) {
            throw new AccessDeniedException("access denied");
        }

        List<PassportLineageNodeDto> lineage = new ArrayList<>();
        lineage.add(new PassportLineageNodeDto("farm", farmId, null, farm.getName(), "parent"));
        UUID blockId = uuid(zone.get("block_id"));
        if (blockId != null) {
            lineage.add(new PassportLineageNodeDto("block", blockId, str(zone.get("block_code")), str(zone.get("block_name")), "parent"));
        }
        lineage.add(new PassportLineageNodeDto("zone", zoneId, str(zone.get("code")), str(zone.get("name")), "self"));

        List<Map<String, Object>> batchRows = jdbc.queryForList(
                "select b.id, b.status, b.stage, b.stratum, cp.name as crop_name"
                        + " from batches b"
                        + " left join crop_profile_versions cpv on cpv.id = b.crop_profile_version_id"
                        + " left join crop_profiles cp on cp.id = cpv.crop_profile_id"
                        + " where b.farm_id = ? and b.zone_id = ?"
                        + " order by case when b.status = 'active' then 0 else 1 end,"
                        + "          (b.stratum is not null), b.start_date desc limit 20",
                farmId, zoneId);
        String profileName = str(zone.get("soil_profile_name"));
        List<UUID> batchIds = new ArrayList<>();
        for (Map<String, Object> b : batchRows) {
            UUID bId = uuid(b.get("id"));
            if (bId != null) {
                batchIds.add(bId);
                String cropName = str(b.get("crop_name"));
                String stratum = str(b.get("stratum"));
                if (cropName != null && stratum == null && (profileName == null || "active".equals(str(b.get("status"))))) {
                    profileName = cropName;
                }
                String label = cropName != null ? cropName : str(b.get("stage"));
                if (stratum != null) {
                    label = (label != null ? label + " " : "") + "[" + stratum + "]";
                }
                lineage.add(new PassportLineageNodeDto("batch", bId, str(b.get("status")), label, "child"));
            }
        }

        List<PassportEventDto> events = new ArrayList<>();
        List<Map<String, Object>> harvestRows = jdbc.queryForList(
                "select observed_at, quantity, uom, grade from harvest_reports"
                        + " where farm_id = ? and zone_id = ? order by observed_at desc limit ?",
                farmId, zoneId, MAX_EVENTS);
        for (Map<String, Object> r : harvestRows) {
            BigDecimal qty = dec(r.get("quantity"));
            String uom = str(r.get("uom"));
            events.add(new PassportEventDto("harvest", instant(r.get("observed_at")),
                    str(r.get("grade")) != null ? "Harvest (" + str(r.get("grade")) + ")" : "Harvest",
                    qty != null ? qty.toPlainString() + (uom != null ? " " + uom : "") : null));
        }

        List<Map<String, Object>> treatRows = jdbc.queryForList(
                "select applied_at, product_name, phi_days, phi_until_date from crop_treatments"
                        + " where farm_id = ? and zone_id = ? order by applied_at desc limit 10",
                farmId, zoneId);
        for (Map<String, Object> r : treatRows) {
            LocalDate until = localDate(r.get("phi_until_date"));
            events.add(new PassportEventDto("treatment", instant(r.get("applied_at")),
                    str(r.get("product_name")),
                    until != null ? "PHI until " + until : null));
        }
        sortAndTrimEvents(events);

        List<PassportCurvePointDto> curve = new ArrayList<>();
        List<Map<String, Object>> curveRows = jdbc.queryForList(
                "select (observed_at at time zone ?)::date as d, sum(quantity) as total_qty, uom"
                        + " from harvest_reports"
                        + " where farm_id = ? and zone_id = ? and quantity is not null"
                        + " group by d, uom order by d desc limit ?",
                farm.getTimezone() != null ? farm.getTimezone() : "UTC",
                farmId, zoneId, MAX_CURVE_POINTS);
        for (Map<String, Object> r : curveRows) {
            BigDecimal v = dec(r.get("total_qty"));
            LocalDate d = localDate(r.get("d"));
            if (v != null && d != null) {
                curve.add(new PassportCurvePointDto(d, v, str(r.get("uom")), "Harvest"));
            }
        }
        Collections.reverse(curve);

        List<PassportHoldDto> holds = loadZoneHolds(farmId, List.of(zoneId), today);
        Set<UUID> origins = new LinkedHashSet<>();
        origins.add(zoneId);
        origins.addAll(batchIds);
        List<PassportLotDto> lots = loadLotsForOrigins(farmId, origins);
        appendInventoryHoldEvents(farmId, lots, holds);

        PassportCostRollupDto cost = (showCost && !batchIds.isEmpty())
                ? loadLatestCostRollup(farmId, "batch", batchIds)
                : null;
        boolean active = Boolean.TRUE.equals(zone.get("is_active"));
        List<MilestoneEstimateDto> est = milestones.forAsset(farmId, farm.getOrganizationId(), "zone", zoneId, today);

        return new AssetPassportDto(
                "zone", zoneId, farmId,
                str(zone.get("code")), str(zone.get("name")), active ? "active" : "inactive",
                profileName, false, farmNow.toOffsetDateTime().toString(),
                lineage, events, curve, holds, cost, lots, List.of(), null, List.of(), est);
    }

    private AssetPassportDto buildAnimalPassport(Farm farm, UUID animalId, LocalDate today, ZonedDateTime farmNow, boolean showCost) {
        UUID farmId = farm.getId();
        Map<String, Object> animal = querySingleRow(
                "select a.id, a.tag, a.rfid, a.sex, a.birth_date, a.status, a.group_id,"
                        + " a.dam_id, a.sire_id, g.code as group_code, g.name as group_name, g.species,"
                        + " d.tag as dam_tag, s.tag as sire_tag"
                        + " from lvs_animals a"
                        + " left join animal_groups g on g.id = a.group_id and g.farm_id = a.farm_id"
                        + " left join lvs_animals d on d.id = a.dam_id"
                        + " left join lvs_animals s on s.id = a.sire_id"
                        + " where a.id = ? and a.farm_id = ?",
                animalId, farmId);
        if (animal == null) {
            throw new AccessDeniedException("access denied");
        }
        UUID groupId = uuid(animal.get("group_id"));
        List<PassportLineageNodeDto> lineage = new ArrayList<>();
        lineage.add(new PassportLineageNodeDto("farm", farmId, null, farm.getName(), "parent"));
        if (groupId != null) {
            lineage.add(new PassportLineageNodeDto("herd", groupId, str(animal.get("group_code")), str(animal.get("group_name")), "parent"));
        }
        UUID damId = uuid(animal.get("dam_id"));
        if (damId != null) {
            lineage.add(new PassportLineageNodeDto("animal", damId, str(animal.get("dam_tag")), "Dam", "parent"));
        }
        UUID sireId = uuid(animal.get("sire_id"));
        if (sireId != null) {
            lineage.add(new PassportLineageNodeDto("animal", sireId, str(animal.get("sire_tag")), "Sire", "parent"));
        }
        lineage.add(new PassportLineageNodeDto("animal", animalId, str(animal.get("tag")), str(animal.get("species")), "self"));

        List<PassportEventDto> events = loadLivestockEvents(farmId, groupId, animalId);
        List<PassportCurvePointDto> curve = loadLivestockWeightCurve(farmId, groupId, animalId);
        List<PassportHoldDto> holds = groupId != null ? loadLivestockHolds(farmId, groupId, animalId, today) : new ArrayList<>();

        Set<UUID> origins = new LinkedHashSet<>();
        origins.add(animalId);
        if (groupId != null) origins.add(groupId);
        List<PassportLotDto> lots = loadLotsForOrigins(farmId, origins);
        appendInventoryHoldEvents(farmId, lots, holds);

        PassportCostRollupDto cost = (showCost && groupId != null)
                ? loadLatestCostRollup(farmId, "herd", List.of(groupId))
                : null;
        List<PassportCareCaseSummaryDto> activeCareCases = careCases.activeSummariesForPassport(farmId, groupId, animalId);
        MotherCareReader.Dam dam = mothers.dams(farmId, today, List.of(animalId)).get(animalId);
        MotherStateDto motherState = dam == null ? null : dam.dto(today);
        List<NewbornDto> newborns = dam == null ? List.of()
                : loadNewborns(farmId, animalId, dam.traits().weaningAgeDays(), today);

        return new AssetPassportDto(
                "animal", animalId, farmId,
                str(animal.get("tag")), str(animal.get("rfid")) != null ? str(animal.get("rfid")) : str(animal.get("tag")),
                str(animal.get("status")), str(animal.get("species")), false,
                farmNow.toOffsetDateTime().toString(),
                lineage, events, curve, holds, cost, lots, activeCareCases, motherState, newborns, List.of());
    }

    private AssetPassportDto buildHerdPassport(Farm farm, UUID groupId, LocalDate today, ZonedDateTime farmNow, boolean showCost) {
        UUID farmId = farm.getId();
        Map<String, Object> herd = querySingleRow(
                "select g.id, g.code, g.name, g.species, g.pen_id, p.code as pen_code, p.name as pen_name"
                        + " from animal_groups g"
                        + " left join livestock_pens p on p.id = g.pen_id and p.farm_id = g.farm_id"
                        + " where g.id = ? and g.farm_id = ?",
                groupId, farmId);
        if (herd == null) {
            throw new AccessDeniedException("access denied");
        }

        List<PassportLineageNodeDto> lineage = new ArrayList<>();
        lineage.add(new PassportLineageNodeDto("farm", farmId, null, farm.getName(), "parent"));
        UUID penId = uuid(herd.get("pen_id"));
        if (penId != null) {
            lineage.add(new PassportLineageNodeDto("pen", penId, str(herd.get("pen_code")), str(herd.get("pen_name")), "parent"));
        }
        lineage.add(new PassportLineageNodeDto("herd", groupId, str(herd.get("code")), str(herd.get("name")), "self"));

        List<Map<String, Object>> animals = jdbc.queryForList(
                "select id, tag, status from lvs_animals where farm_id = ? and group_id = ? and status = 'active'"
                        + " order by tag asc limit 10",
                farmId, groupId);
        for (Map<String, Object> a : animals) {
            lineage.add(new PassportLineageNodeDto("animal", uuid(a.get("id")), str(a.get("tag")), str(a.get("status")), "child"));
        }

        List<PassportEventDto> events = loadLivestockEvents(farmId, groupId, null);
        List<PassportCurvePointDto> curve = loadLivestockWeightCurve(farmId, groupId, null);
        List<PassportHoldDto> holds = loadLivestockHolds(farmId, groupId, null, today);
        List<PassportLotDto> lots = loadLotsForOrigins(farmId, Set.of(groupId));
        appendInventoryHoldEvents(farmId, lots, holds);

        PassportCostRollupDto cost = showCost
                ? loadLatestCostRollup(farmId, "herd", List.of(groupId))
                : null;
        List<PassportCareCaseSummaryDto> activeCareCases = careCases.activeSummariesForPassport(farmId, groupId, null);
        List<MilestoneEstimateDto> est = milestones.forAsset(farmId, farm.getOrganizationId(), "herd", groupId, today);

        return new AssetPassportDto(
                "herd", groupId, farmId,
                str(herd.get("code")), str(herd.get("name")), "active",
                str(herd.get("species")), false, farmNow.toOffsetDateTime().toString(),
                lineage, events, curve, holds, cost, lots, activeCareCases, null, List.of(), est);
    }

    private AssetPassportDto buildWaterUnitPassport(Farm farm, UUID unitId, LocalDate today, ZonedDateTime farmNow, boolean showCost) {
        UUID farmId = farm.getId();
        Map<String, Object> unit = querySingleRow(
                "select id, code, name, unit_type, water_type, is_active from water_units where id = ? and farm_id = ?",
                unitId, farmId);
        if (unit == null) {
            throw new AccessDeniedException("access denied");
        }

        List<PassportLineageNodeDto> lineage = new ArrayList<>();
        lineage.add(new PassportLineageNodeDto("farm", farmId, null, farm.getName(), "parent"));
        lineage.add(new PassportLineageNodeDto("water_unit", unitId, str(unit.get("code")), str(unit.get("name")), "self"));

        List<Map<String, Object>> cohorts = jdbc.queryForList(
                "select c.id, c.code, c.status, c.withdrawal_until_date, ap.name as species_name"
                        + " from aqua_cohorts c"
                        + " left join aqua_profile_versions apv on apv.id = c.aqua_profile_version_id"
                        + " left join aqua_profiles ap on ap.id = apv.aqua_profile_id"
                        + " where c.farm_id = ? and c.water_unit_id = ?"
                        + " order by case when c.status in ('active','quarantined') then 0 else 1 end, c.start_date desc limit 10",
                farmId, unitId);

        List<UUID> cohortIds = new ArrayList<>();
        String profileName = str(unit.get("unit_type"));
        List<PassportHoldDto> holds = new ArrayList<>();
        for (Map<String, Object> c : cohorts) {
            UUID cId = uuid(c.get("id"));
            if (cId == null) continue;
            cohortIds.add(cId);
            String cStatus = str(c.get("status"));
            String spName = str(c.get("species_name"));
            if (spName != null && ("active".equals(cStatus) || "quarantined".equals(cStatus))) {
                profileName = spName;
            }
            lineage.add(new PassportLineageNodeDto("aqua_cohort", cId, str(c.get("code")), spName != null ? spName : cStatus, "child"));
            if ("quarantined".equals(cStatus)) {
                holds.add(new PassportHoldDto("QUARANTINE_HOLD", "passport.hold.quarantine", "aqua_cohorts", null, str(c.get("code"))));
            }
            LocalDate wUntil = localDate(c.get("withdrawal_until_date"));
            if (wUntil != null && !wUntil.isBefore(today)) {
                holds.add(new PassportHoldDto("WITHDRAWAL_HOLD_ACTIVE", "passport.hold.withdrawal", "aqua_cohorts", wUntil, str(c.get("code"))));
            }
        }

        List<PassportEventDto> events = new ArrayList<>();
        List<PassportCurvePointDto> curve = new ArrayList<>();
        if (!cohortIds.isEmpty()) {
            String ph = placeholders(cohortIds.size());
            Object[] evArgs = prepend(farmId, cohortIds.toArray(), MAX_EVENTS);
            List<Map<String, Object>> evRows = jdbc.queryForList(
                    "select event_type, event_at, count_qty, weight_kg, avg_weight_g, notes"
                            + " from aqua_cohort_events e"
                            + " where farm_id = ? and cohort_id in (" + ph + ") and not voided"
                            + " and not " + LossReviewService.rejected(LossType.POND_MORTALITY, "e")
                            + " order by event_at desc limit ?",
                    evArgs);
            for (Map<String, Object> r : evRows) {
                BigDecimal wt = dec(r.get("weight_kg"));
                BigDecimal avgG = dec(r.get("avg_weight_g"));
                String val = avgG != null ? avgG.toPlainString() + " g/ind"
                        : (wt != null ? wt.toPlainString() + " kg"
                        : (r.get("count_qty") != null ? r.get("count_qty") + " pcs" : null));
                events.add(new PassportEventDto(str(r.get("event_type")), instant(r.get("event_at")),
                        str(r.get("notes")) != null ? str(r.get("notes")) : str(r.get("event_type")), val));
            }

            Object[] curveArgs = prepend(farmId, cohortIds.toArray(), MAX_CURVE_POINTS);
            List<Map<String, Object>> cRows = jdbc.queryForList(
                    "select event_at::date as d, avg_weight_g"
                            + " from aqua_cohort_events"
                            + " where farm_id = ? and cohort_id in (" + ph + ")"
                            + " and event_type = 'sampling' and avg_weight_g is not null"
                            + " order by event_at desc limit ?",
                    curveArgs);
            for (Map<String, Object> r : cRows) {
                BigDecimal v = dec(r.get("avg_weight_g"));
                LocalDate d = localDate(r.get("d"));
                if (v != null && d != null) {
                    curve.add(new PassportCurvePointDto(d, v, "g", "Avg Weight"));
                }
            }
            Collections.reverse(curve);
        }

        Set<UUID> origins = new LinkedHashSet<>();
        origins.add(unitId);
        origins.addAll(cohortIds);
        List<PassportLotDto> lots = loadLotsForOrigins(farmId, origins);
        appendInventoryHoldEvents(farmId, lots, holds);

        PassportCostRollupDto cost = (showCost && !cohortIds.isEmpty())
                ? loadLatestCostRollup(farmId, "aqua_cohort", cohortIds)
                : null;
        boolean active = Boolean.TRUE.equals(unit.get("is_active"));
        List<MilestoneEstimateDto> est = milestones.forAsset(farmId, farm.getOrganizationId(), "water_unit", unitId, today);

        return new AssetPassportDto(
                "water_unit", unitId, farmId,
                str(unit.get("code")), str(unit.get("name")), active ? "active" : "inactive",
                profileName, false, farmNow.toOffsetDateTime().toString(),
                lineage, events, curve, holds, cost, lots, List.of(), null, List.of(), est);
    }

    /** Offspring younger than the weaning age; none while that age is unset. */
    private List<NewbornDto> loadNewborns(UUID farmId, UUID damId, Integer weaningAgeDays, LocalDate today) {
        if (weaningAgeDays == null) return List.of();
        return jdbc.query("select id, tag, birth_date from lvs_animals where farm_id = ? and dam_id = ?"
                        + " and status = 'active' and birth_date > ? order by birth_date desc, tag",
                (rs, n) -> {
                    LocalDate bornOn = rs.getObject("birth_date", LocalDate.class);
                    return new NewbornDto(rs.getObject("id", UUID.class), rs.getString("tag"), bornOn,
                            (int) java.time.temporal.ChronoUnit.DAYS.between(bornOn, today));
                },
                farmId, damId, java.sql.Date.valueOf(today.minusDays(weaningAgeDays)));
    }

    private List<PassportEventDto> loadLivestockEvents(UUID farmId, UUID groupId, UUID animalId) {
        if (groupId == null && animalId == null) return List.of();
        // neither a rejected death nor the adjustment that cancels it belongs to the animal's history
        String standing = " and (event_type = 'transfer_out' or not "
                + LossReviewService.rejected(LossType.CATTLE_DEATH, "e") + ")"
                + " and not exists (select 1 from loss_decisions x where x.reversal_id = e.id)";
        List<Map<String, Object>> rows;
        if (animalId != null) {
            rows = jdbc.queryForList(
                    "select event_type, observed_at, quantity, uom, item, note from livestock_events e"
                            + " where farm_id = ? and animal_id = ?" + standing + " order by observed_at desc limit ?",
                    farmId, animalId, MAX_EVENTS);
        } else {
            rows = jdbc.queryForList(
                    "select event_type, observed_at, quantity, uom, item, note from livestock_events e"
                            + " where farm_id = ? and group_id = ?" + standing + " order by observed_at desc limit ?",
                    farmId, groupId, MAX_EVENTS);
        }
        List<PassportEventDto> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            BigDecimal qty = dec(r.get("quantity"));
            String uom = str(r.get("uom"));
            String val = qty != null ? qty.toPlainString() + (uom != null ? " " + uom : "") : null;
            String summary = str(r.get("item")) != null ? str(r.get("item"))
                    : (str(r.get("note")) != null ? str(r.get("note")) : str(r.get("event_type")));
            out.add(new PassportEventDto(str(r.get("event_type")), instant(r.get("observed_at")), summary, val));
        }
        return out;
    }

    private List<PassportCurvePointDto> loadLivestockWeightCurve(UUID farmId, UUID groupId, UUID animalId) {
        if (groupId == null && animalId == null) return List.of();
        List<Map<String, Object>> rows;
        if (animalId != null) {
            rows = jdbc.queryForList(
                    "select observed_at::date as d, quantity from livestock_events"
                            + " where farm_id = ? and animal_id = ? and event_type = 'weighing' and quantity is not null"
                            + " order by observed_at asc limit ?",
                    farmId, animalId, MAX_CURVE_POINTS);
        } else {
            rows = jdbc.queryForList(
                    "select observed_at::date as d, avg(quantity) as quantity from livestock_events"
                            + " where farm_id = ? and group_id = ? and event_type = 'weighing' and quantity is not null"
                            + " group by d order by d asc limit ?",
                    farmId, groupId, MAX_CURVE_POINTS);
        }
        List<PassportCurvePointDto> pts = new ArrayList<>();
        LocalDate prevDate = null;
        BigDecimal prevWt = null;
        for (Map<String, Object> r : rows) {
            LocalDate d = localDate(r.get("d"));
            BigDecimal wt = dec(r.get("quantity"));
            if (d == null || wt == null) continue;
            String label = "Weight";
            if (prevDate != null && prevWt != null) {
                long days = ChronoUnit.DAYS.between(prevDate, d);
                if (days > 0) {
                    BigDecimal adg = wt.subtract(prevWt).divide(BigDecimal.valueOf(days), 3, RoundingMode.HALF_UP);
                    label = "Weight (ADG " + adg.toPlainString() + " kg/d)";
                }
            }
            pts.add(new PassportCurvePointDto(d, wt.setScale(2, RoundingMode.HALF_UP), "kg", label));
            prevDate = d;
            prevWt = wt;
        }
        return pts;
    }

    private List<PassportHoldDto> loadLivestockHolds(UUID farmId, UUID groupId, UUID animalId, LocalDate today) {
        List<PassportHoldDto> holds = new ArrayList<>();
        List<Map<String, Object>> qRows = jdbc.queryForList(
                "select reason from quarantine_holds where farm_id = ? and group_id = ? and released_at is null",
                farmId, groupId);
        for (Map<String, Object> q : qRows) {
            holds.add(new PassportHoldDto("QUARANTINE_HOLD", "passport.hold.quarantine", "quarantine_holds", null, str(q.get("reason"))));
        }
        List<Map<String, Object>> tRows;
        if (animalId != null) {
            tRows = jdbc.queryForList(
                    "select observed_at::date as d, withdrawal_days, item from livestock_events"
                            + " where farm_id = ? and (animal_id = ? or (group_id = ? and animal_id is null))"
                            + " and event_type = 'treatment' and withdrawal_days is not null and withdrawal_days > 0"
                            + " order by observed_at desc limit 10",
                    farmId, animalId, groupId);
        } else {
            tRows = jdbc.queryForList(
                    "select observed_at::date as d, withdrawal_days, item from livestock_events"
                            + " where farm_id = ? and group_id = ?"
                            + " and event_type = 'treatment' and withdrawal_days is not null and withdrawal_days > 0"
                            + " order by observed_at desc limit 10",
                    farmId, groupId);
        }
        for (Map<String, Object> t : tRows) {
            LocalDate d = localDate(t.get("d"));
            int days = t.get("withdrawal_days") instanceof Number n ? n.intValue() : 0;
            if (d != null && days > 0) {
                LocalDate until = d.plusDays(days);
                if (!until.isBefore(today)) {
                    holds.add(new PassportHoldDto("WITHDRAWAL_HOLD_ACTIVE", "passport.hold.withdrawal", "livestock_events", until, str(t.get("item"))));
                }
            }
        }
        return holds;
    }

    private List<PassportHoldDto> loadZoneHolds(UUID farmId, List<UUID> zoneIds, LocalDate today) {
        if (zoneIds.isEmpty()) return new ArrayList<>();
        String ph = placeholders(zoneIds.size());
        Object[] args = prepend(farmId, zoneIds.toArray(), Date.valueOf(today));
        List<PassportHoldDto> holds = new ArrayList<>();
        List<Map<String, Object>> phiRows = jdbc.queryForList(
                "select product_name, phi_until_date from crop_treatments"
                        + " where farm_id = ? and zone_id in (" + ph + ") and phi_until_date >= ?"
                        + " order by phi_until_date desc limit 10",
                args);
        for (Map<String, Object> r : phiRows) {
            holds.add(new PassportHoldDto("PHI_HOLD", "passport.hold.phi", "crop_treatments",
                    localDate(r.get("phi_until_date")), str(r.get("product_name"))));
        }

        Object[] cArgs = prepend(farmId, zoneIds.toArray());
        List<Map<String, Object>> confRows = jdbc.queryForList(
                "select detected_on, created_at from compliance_conflicts"
                        + " where farm_id = ? and zone_id in (" + ph + ")"
                        + " order by created_at desc limit 10",
                cArgs);
        for (Map<String, Object> r : confRows) {
            String det = str(r.get("detected_on"));
            holds.add(new PassportHoldDto("treatment".equals(det) ? "RETRO_PHI_HOLD" : "PHI_HOLD",
                    "treatment".equals(det) ? "passport.hold.retroPhi" : "passport.hold.phiConflict",
                    "compliance_conflicts", null, det));
        }
        return holds;
    }

    private List<UUID> loadBatchIdsForZones(UUID farmId, List<UUID> zoneIds) {
        if (zoneIds.isEmpty()) return List.of();
        String ph = placeholders(zoneIds.size());
        return jdbc.query(
                "select id from batches where farm_id = ? and zone_id in (" + ph + ") order by start_date desc limit 20",
                (rs, i) -> rs.getObject(1, UUID.class),
                prepend(farmId, zoneIds.toArray()));
    }

    private List<PassportLotDto> loadLotsForOrigins(UUID farmId, Set<UUID> origins) {
        if (origins.isEmpty()) return List.of();
        String ph = placeholders(origins.size());
        Object[] args = prepend(farmId, origins.toArray(), MAX_LOTS);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select id, lot_code, lot_kind, status, quantity, uom_code, created_at from trace_lots"
                        + " where farm_id = ? and origin_entity_id in (" + ph + ")"
                        + " order by created_at desc limit ?",
                args);
        List<PassportLotDto> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            out.add(new PassportLotDto(
                    uuid(r.get("id")),
                    str(r.get("lot_code")),
                    str(r.get("lot_kind")),
                    str(r.get("status")),
                    dec(r.get("quantity")),
                    str(r.get("uom_code")),
                    instant(r.get("created_at"))));
        }
        return out;
    }

    private void appendInventoryHoldEvents(UUID farmId, List<PassportLotDto> lots, List<PassportHoldDto> holds) {
        if (lots.isEmpty()) return;
        for (PassportLotDto l : lots) {
            if ("quarantined".equals(l.status())) {
                holds.add(new PassportHoldDto("QA_HOLD", "passport.hold.quarantine", "trace_lots", null, l.lotCode()));
            }
        }
        List<UUID> lotIds = lots.stream().map(PassportLotDto::id).filter(java.util.Objects::nonNull).toList();
        if (lotIds.isEmpty()) return;
        String ph = placeholders(lotIds.size());
        Object[] args = prepend(farmId, lotIds.toArray());
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select distinct on (h.lot_id) h.action, h.reason, t.lot_code"
                        + " from inv_lot_trace_links tl"
                        + " join trace_lots t on t.id = tl.trace_lot_id"
                        + " join inv_lot_hold_events h on h.lot_id = tl.inv_lot_id and h.farm_id = tl.farm_id"
                        + " where tl.farm_id = ? and tl.trace_lot_id in (" + ph + ")"
                        + " order by h.lot_id, h.created_at desc, h.id desc",
                args);
        for (Map<String, Object> r : rows) {
            if ("hold".equals(str(r.get("action")))) {
                String reason = str(r.get("reason"));
                holds.add(new PassportHoldDto(
                        reason != null && reason.contains("PHI") ? reason : "QA_HOLD",
                        "passport.hold.qa",
                        "inv_lot_hold_events",
                        null,
                        str(r.get("lot_code"))));
            }
        }
    }

    private PassportCostRollupDto loadLatestCostRollup(UUID farmId, String subjectType, List<UUID> subjectIds) {
        if (subjectIds.isEmpty()) return null;
        String ph = placeholders(subjectIds.size());
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        args.add("costing.batch");
        args.add(subjectType);
        args.addAll(subjectIds);
        Map<String, Object> row = querySingleRow(
                "select run_id, outputs, period_end from calculation_results"
                        + " where farm_id = ? and module_key = ? and subject_type = ? and subject_id in (" + ph + ")"
                        + " order by is_latest_accepted desc, period_end desc, created_at desc limit 1",
                args.toArray());
        if (row == null) return null;
        Map<String, Object> outputs = parseJsonMap(row.get("outputs"));
        Object unitCost = outputs.containsKey("unitCostPerKg") ? outputs.get("unitCostPerKg") : outputs.get("unit_cost_per_kg");
        Object totalCost = outputs.containsKey("totalCost") ? outputs.get("totalCost") : outputs.get("total_cost");
        Object breakeven = outputs.containsKey("breakevenPricePerKg") ? outputs.get("breakevenPricePerKg") : outputs.get("breakeven_price_per_kg");
        return new PassportCostRollupDto(
                uuid(row.get("run_id")),
                dec(unitCost),
                dec(totalCost),
                dec(breakeven),
                outputs.get("currency") != null ? String.valueOf(outputs.get("currency")) : "IDR",
                localDate(row.get("period_end")));
    }

    private Map<String, Object> parseJsonMap(Object raw) {
        if (raw == null) return Map.of();
        try {
            return json.readValue(String.valueOf(raw), new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    private Map<String, Object> querySingleRow(String sql, Object... args) {
        List<Map<String, Object>> rows = jdbc.queryForList(sql, args);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static void sortAndTrimEvents(List<PassportEventDto> events) {
        events.sort(Comparator.comparing(PassportEventDto::occurredAt, Comparator.nullsLast(Comparator.reverseOrder())));
        if (events.size() > MAX_EVENTS) {
            events.subList(MAX_EVENTS, events.size()).clear();
        }
    }

    private static ZoneId safeZone(String tz) {
        if (tz == null || tz.isBlank()) return ZoneId.of("UTC");
        try {
            return ZoneId.of(tz);
        } catch (Exception e) {
            return ZoneId.of("UTC");
        }
    }

    private static String placeholders(int n) {
        return String.join(", ", Collections.nCopies(n, "?"));
    }

    private static Object[] prepend(Object first, Object[] mid, Object last) {
        Object[] out = new Object[mid.length + 2];
        out[0] = first;
        System.arraycopy(mid, 0, out, 1, mid.length);
        out[out.length - 1] = last;
        return out;
    }

    private static Object[] prepend(Object first, Object[] rest) {
        Object[] out = new Object[rest.length + 1];
        out[0] = first;
        System.arraycopy(rest, 0, out, 1, rest.length);
        return out;
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static UUID uuid(Object o) {
        if (o == null) return null;
        if (o instanceof UUID u) return u;
        try {
            return UUID.fromString(String.valueOf(o));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static BigDecimal dec(Object o) {
        if (o == null) return null;
        if (o instanceof BigDecimal b) return b;
        if (o instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        try {
            return new BigDecimal(String.valueOf(o));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Instant instant(Object o) {
        if (o == null) return null;
        if (o instanceof Instant i) return i;
        if (o instanceof Timestamp ts) return ts.toInstant();
        if (o instanceof Date d) return d.toLocalDate().atStartOfDay(ZoneId.of("UTC")).toInstant();
        try {
            return Instant.parse(String.valueOf(o));
        } catch (Exception e) {
            return null;
        }
    }

    private static LocalDate localDate(Object o) {
        if (o == null) return null;
        if (o instanceof LocalDate d) return d;
        if (o instanceof Date d) return d.toLocalDate();
        if (o instanceof Timestamp ts) return ts.toLocalDateTime().toLocalDate();
        try {
            String s = String.valueOf(o);
            return LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s);
        } catch (Exception e) {
            return null;
        }
    }
}

