package com.bumi.agropastura.setup;

import com.bumi.agropastura.gis.dto.GisDtos.FeatureVersionCreateRequest;
import com.bumi.agropastura.gis.service.GisService;
import com.bumi.agropastura.commerce.partnership.PartnershipService;
import com.bumi.agropastura.setup.SetupDtos.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/** Setup progress, options, blocks, zones, and crop batches for first-time farm onboarding. */
@Service
@RequiredArgsConstructor
public class FarmSetupService {

    private final JdbcTemplate jdbc;
    private final GisService gisService;
    private final ObjectMapper json;
    private final Clock clock;

    public SetupProgressDto progress(UUID farmId) {
        return jdbc.queryForObject(
                "select"
                        + " (f.latitude is not null and f.longitude is not null) as location,"
                        + " (select count(*)::int from blocks where farm_id = f.id) as blocks,"
                        + " (select count(*)::int from zones where farm_id = f.id and is_active = true) as zones,"
                        + " (select count(*)::int from batches where farm_id = f.id and status = 'active') as crops,"
                        + " (select count(*)::int from irrigation_lines where farm_id = f.id) as water_lines,"
                        + " exists (select 1 from storage_baselines where farm_id = f.id) as baseline,"
                        + " exists (select 1 from devices where farm_id = f.id and status = 'active') as device,"
                        + " exists (select 1 from field_readings where farm_id = f.id and is_current = true"
                        + "   and (rainfall_quality <> 'missing' or temp_max_quality <> 'missing' or et0_quality <> 'missing')) as reading"
                        + " from farms f where f.id = ?",
                (rs, i) -> new SetupProgressDto(
                        rs.getBoolean("location"),
                        rs.getInt("blocks"),
                        rs.getInt("zones"),
                        rs.getInt("crops"),
                        rs.getInt("water_lines"),
                        rs.getBoolean("baseline"),
                        rs.getBoolean("device"),
                        rs.getBoolean("reading")),
                farmId);
    }

    public SetupOptionsDto options(UUID farmId) {
        UUID orgId = farmOrgId(farmId);

        List<BlockDto> blocks = jdbc.query(
                "select b.id, b.code, b.name, b.ownership_mode, b.partner_id, cp.name as partner_name"
                        + " from blocks b"
                        + " left join com_counterparties cp on cp.id = b.partner_id and cp.farm_id = b.farm_id"
                        + " where b.farm_id = ? order by b.code, b.id",
                (rs, i) -> new BlockDto(
                        rs.getObject("id", UUID.class),
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("ownership_mode"),
                        rs.getObject("partner_id", UUID.class),
                        rs.getString("partner_name")),
                farmId);

        List<SoilOption> soils = jdbc.query(
                "select sub.version_id, sub.code, sub.name from ("
                        + "  select distinct on (sp.id) spv.id as version_id, sp.code, sp.name"
                        + "  from soil_profiles sp"
                        + "  join soil_profile_versions spv on spv.soil_profile_id = sp.id"
                        + "  where sp.organization_id is null or sp.organization_id = ?"
                        + "  order by sp.id, spv.version desc"
                        + ") sub order by sub.code, sub.version_id",
                (rs, i) -> new SoilOption(
                        rs.getObject("version_id", UUID.class), rs.getString("code"), rs.getString("name")),
                orgId);

        List<CropOption> crops = jdbc.query(
                "select sub.version_id, sub.code, sub.name, sub.params_text from ("
                        + "  select distinct on (cp.id) cpv.id as version_id, cp.code, cp.name, cpv.params::text as params_text"
                        + "  from crop_profiles cp"
                        + "  join crop_profile_versions cpv on cpv.crop_profile_id = cp.id"
                        + "  where cp.organization_id is null or cp.organization_id = ?"
                        + "  order by cp.id, cpv.version desc"
                        + ") sub order by sub.code, sub.version_id",
                (rs, i) -> {
                    List<String> stages = usableStages(rs.getString("params_text"));
                    if (stages.isEmpty()) return null;
                    return new CropOption(
                            rs.getObject("version_id", UUID.class),
                            rs.getString("code"),
                            rs.getString("name"),
                            stages);
                },
                orgId).stream().filter(Objects::nonNull).toList();

        return new SetupOptionsDto(blocks, soils, crops);
    }

    @Transactional
    public UUID createBlock(UUID farmId, BlockCreateRequest req) {
        String ownershipMode = PartnershipService.normalizeOwnershipMode(req.ownershipMode());
        PartnershipService.validateAssetOwnership(jdbc, farmId, ownershipMode, req.partnerId());
        return jdbc.queryForObject(
                "insert into blocks (farm_id, code, name, area_m2, ownership_mode, partner_id) values (?, ?, ?, ?, ?, ?) returning id",
                UUID.class, farmId, req.code().trim(), req.name().trim(), req.areaM2(), ownershipMode, req.partnerId());
    }

    @Transactional
    public UUID createZone(UUID farmId, ZoneCreateRequest req, UUID userId) {
        UUID orgId = farmOrgId(farmId);

        if (req.blockId() != null) {
            Integer ok = jdbc.queryForObject(
                    "select count(*) from blocks where id = ? and farm_id = ?",
                    Integer.class, req.blockId(), farmId);
            if (ok == null || ok == 0) {
                throw new AccessDeniedException("access denied");
            }
        }

        requireSoilInOrg(jdbc, orgId, req.soilProfileVersionId());

        Map<String, Object> boundary = req.boundary();
        if (boundary != null && !isPolygonal(boundary)) {
            throw new SetupException("ZONE_NEEDS_AREA", "zone border must be a polygon or multi-polygon");
        }
        if (req.areaM2() == null && boundary == null) {
            throw new SetupException("ZONE_NEEDS_AREA", "provide an area or draw a zone border");
        }

        BigDecimal initialArea = req.areaM2() != null ? req.areaM2() : BigDecimal.ONE;
        UUID zoneId = jdbc.queryForObject(
                "insert into zones (farm_id, block_id, code, name, area_m2, soil_profile_version_id)"
                        + " values (?, ?, ?, ?, ?, ?) returning id",
                UUID.class, farmId, req.blockId(), req.code().trim(), req.name().trim(),
                initialArea, req.soilProfileVersionId());

        if (boundary != null) {
            try {
                gisService.saveFeatureVersion(
                        farmId, "zone", zoneId,
                        new FeatureVersionCreateRequest(boundary, 4326, "manual_draw", "setup wizard"),
                        userId, null);
            } catch (IllegalArgumentException e) {
                if (e.getMessage() != null && e.getMessage().startsWith("ZONE_OVERLAP:")) {
                    throw new SetupException("ZONE_OVERLAP", e.getMessage());
                }
                throw e;
            }
            if (req.areaM2() == null) {
                gisService.syncZoneArea(farmId, zoneId);
            }
        }
        return zoneId;
    }

    @Transactional
    public UUID createCropBatch(UUID farmId, CropBatchRequest req, UUID userId) {
        UUID orgId = farmOrgId(farmId);

        // Lock zone row so concurrent batch inserts cannot race on the same zone.
        List<UUID> zoneFarms = jdbc.queryForList(
                "select farm_id from zones where id = ? for update",
                UUID.class, req.zoneId());
        if (zoneFarms.isEmpty() || !farmId.equals(zoneFarms.get(0))) {
            throw new AccessDeniedException("access denied");
        }

        List<String> paramsRows = jdbc.queryForList(
                "select cpv.params::text from crop_profile_versions cpv"
                        + " join crop_profiles cp on cp.id = cpv.crop_profile_id"
                        + " where cpv.id = ? and (cp.organization_id is null or cp.organization_id = ?)",
                String.class, req.cropProfileVersionId(), orgId);
        if (paramsRows.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }

        String tz = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        LocalDate farmToday = LocalDate.now(clock.withZone(ZoneId.of(tz)));
        if (req.startDate().isAfter(farmToday)) {
            throw new SetupException("CROP_START_FUTURE", "crop start date cannot be in the future");
        }

        String stage = req.stage().trim();
        List<String> stages = usableStages(paramsRows.get(0));
        if (!stages.contains(stage)) {
            throw new SetupException("CROP_STAGE_UNKNOWN", "unknown crop stage: " + stage);
        }

        Boolean busy = jdbc.queryForObject(
                "select exists (select 1 from batches where zone_id = ? and subarea_key = ''"
                        + " and status in ('planned', 'active'))",
                Boolean.class, req.zoneId());
        if (Boolean.TRUE.equals(busy)) {
            throw new SetupException("ZONE_HAS_CROP", "zone already has a planned or active crop batch");
        }
        Boolean overlaps = jdbc.queryForObject(
                "select exists (select 1 from batches where zone_id = ? and subarea_key = ''"
                        + " and status = 'closed' and end_date > ?)",
                Boolean.class, req.zoneId(), java.sql.Date.valueOf(req.startDate()));
        if (Boolean.TRUE.equals(overlaps)) {
            throw new SetupException("CROP_START_OVERLAP", "the zone's closed crop covers that start date");
        }

        return jdbc.queryForObject(
                "insert into batches (farm_id, zone_id, subarea_key, crop_profile_version_id, status,"
                        + " start_date, stage, stage_updated_on, created_by)"
                        + " values (?, ?, '', ?, 'active', ?, ?, ?, ?) returning id",
                UUID.class, farmId, req.zoneId(), req.cropProfileVersionId(),
                req.startDate(), stage, req.startDate(), userId);
    }

    /** Verifies a soil profile version exists and is either global or owned by the farm's organization. */
    public static void requireSoilInOrg(JdbcTemplate jdbc, UUID orgId, UUID soilProfileVersionId) {
        Integer ok = jdbc.queryForObject(
                "select count(*) from soil_profile_versions spv"
                        + " join soil_profiles sp on sp.id = spv.soil_profile_id"
                        + " where spv.id = ? and (sp.organization_id is null or sp.organization_id = ?)",
                Integer.class, soilProfileVersionId, orgId);
        if (ok == null || ok == 0) {
            throw new AccessDeniedException("access denied");
        }
    }

    private UUID farmOrgId(UUID farmId) {
        List<UUID> orgs = jdbc.queryForList("select organization_id from farms where id = ?", UUID.class, farmId);
        if (orgs.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        return orgs.get(0);
    }

    private static boolean isPolygonal(Map<String, Object> boundary) {
        Object type = boundary.get("type");
        return "Polygon".equals(type) || "MultiPolygon".equals(type);
    }

    /**
     * Returns stage names if every stage in params.stages carries a numeric kc, ordered by
     * params.lifecycle when present (otherwise alphabetically). Empty list means unusable template.
     */
    private List<String> usableStages(String paramsText) {
        if (paramsText == null || paramsText.isBlank()) return List.of();
        try {
            JsonNode root = json.readTree(paramsText);
            JsonNode stagesNode = root.path("stages");
            if (!stagesNode.isObject() || stagesNode.isEmpty()) return List.of();

            Set<String> validNames = new TreeSet<>();
            Iterator<Map.Entry<String, JsonNode>> it = stagesNode.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> entry = it.next();
                JsonNode kc = entry.getValue().path("kc");
                if (!kc.isNumber()) {
                    return List.of();
                }
                validNames.add(entry.getKey());
            }

            JsonNode lifecycle = root.path("lifecycle");
            if (lifecycle.isArray() && !lifecycle.isEmpty()) {
                List<String> ordered = new ArrayList<>();
                for (JsonNode item : lifecycle) {
                    if (item.isTextual() && validNames.contains(item.asText()) && !ordered.contains(item.asText())) {
                        ordered.add(item.asText());
                    }
                }
                for (String name : validNames) {
                    if (!ordered.contains(name)) ordered.add(name);
                }
                return ordered;
            }
            return new ArrayList<>(validNames);
        } catch (Exception e) {
            return List.of();
        }
    }
}
