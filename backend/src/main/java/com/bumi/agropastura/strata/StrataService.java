package com.bumi.agropastura.strata;

import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.strata.StrataDtos.LayerDto;
import com.bumi.agropastura.strata.StrataDtos.LayerRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Manages secondary crop strata on land zones without altering the main crop. */
@Service
@RequiredArgsConstructor
public class StrataService {

    public static final Set<String> STRATA = Set.of("canopy", "middle", "ground");

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public List<LayerDto> list(UUID farmId, UUID zoneId) {
        requireZoneInFarm(farmId, zoneId);
        return jdbc.query("""
                select b.id, b.stratum, (b.stratum is null) as main_crop, cp.code as crop_code,
                       b.start_date, b.status
                  from batches b
                  join crop_profile_versions cpv on cpv.id = b.crop_profile_version_id
                  join crop_profiles cp on cp.id = cpv.crop_profile_id
                 where b.farm_id = ? and b.zone_id = ? and b.status in ('planned', 'active')
                 order by (b.stratum is not null), b.stratum, b.start_date desc""",
                (rs, i) -> new LayerDto(
                        rs.getObject("id", UUID.class),
                        rs.getString("stratum"),
                        rs.getBoolean("main_crop"),
                        rs.getString("crop_code"),
                        rs.getObject("start_date", LocalDate.class),
                        rs.getString("status")),
                farmId, zoneId);
    }

    @Transactional
    public LayerDto plantLayer(UUID farmId, UUID zoneId, LayerRequest req, UUID userId) {
        String stratum = req.stratum() == null ? "" : req.stratum().trim().toLowerCase(Locale.ROOT);
        if (!STRATA.contains(stratum)) {
            throw new IllegalArgumentException("stratum must be canopy, middle, or ground");
        }
        UUID orgId = requireZoneInFarm(farmId, zoneId);

        Boolean hasMain = jdbc.queryForObject(
                "select exists (select 1 from batches where farm_id = ? and zone_id = ?"
                        + " and subarea_key = '' and status = 'active')",
                Boolean.class, farmId, zoneId);
        if (!Boolean.TRUE.equals(hasMain)) {
            throw new ConflictException("NO_MAIN_CROP: zone has no active main crop");
        }

        var profile = jdbc.query("""
                select cp.code, cpv.params::text as params_json
                  from crop_profile_versions cpv
                  join crop_profiles cp on cp.id = cpv.crop_profile_id
                 where cpv.id = ? and (cp.organization_id is null or cp.organization_id = ?)""",
                (rs, i) -> new ProfileRow(rs.getString("code"), rs.getString("params_json")),
                req.cropProfileVersionId(), orgId);
        if (profile.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }

        String stage = resolveStage(profile.get(0).paramsJson(), req.stage());
        String subareaKey = "layer:" + stratum;

        Boolean busy = jdbc.queryForObject(
                "select exists (select 1 from batches where zone_id = ? and subarea_key = ?"
                        + " and status in ('planned', 'active'))",
                Boolean.class, zoneId, subareaKey);
        if (Boolean.TRUE.equals(busy)) {
            throw new ConflictException("LAYER_OCCUPIED: zone already has a crop in stratum " + stratum);
        }

        UUID batchId;
        try {
            batchId = jdbc.queryForObject("""
                    insert into batches (farm_id, zone_id, subarea_key, stratum, crop_profile_version_id,
                                         status, start_date, stage, stage_updated_on, created_by)
                    values (?, ?, ?, ?, ?, 'active', ?, ?, ?, ?)
                    returning id""",
                    UUID.class,
                    farmId, zoneId, subareaKey, stratum, req.cropProfileVersionId(),
                    Date.valueOf(req.startDate()), stage, Date.valueOf(req.startDate()), userId);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("LAYER_OCCUPIED: overlapping crop in stratum " + stratum);
        }

        return new LayerDto(batchId, stratum, false, profile.get(0).code(), req.startDate(), "active");
    }

    private UUID requireZoneInFarm(UUID farmId, UUID zoneId) {
        List<UUID> orgs = jdbc.queryForList(
                "select f.organization_id from zones z join farms f on f.id = z.farm_id"
                        + " where z.id = ? and z.farm_id = ?",
                UUID.class, zoneId, farmId);
        if (orgs.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        return orgs.get(0);
    }

    private String resolveStage(String paramsJson, String requestedStage) {
        try {
            JsonNode params = mapper.readTree(paramsJson);
            JsonNode stages = params.path("stages");
            JsonNode lifecycle = params.path("lifecycle");
            String stage = requestedStage == null || requestedStage.isBlank() ? null : requestedStage.trim();
            if (stage == null) {
                if (lifecycle.isArray() && !lifecycle.isEmpty()) {
                    return lifecycle.get(0).asText();
                }
                if (stages.isObject() && stages.fieldNames().hasNext()) {
                    return stages.fieldNames().next();
                }
                return "vegetative";
            }
            boolean inStages = stages.isObject() && stages.has(stage);
            boolean inLifecycle = false;
            if (lifecycle.isArray()) {
                for (JsonNode n : lifecycle) {
                    if (stage.equals(n.asText())) {
                        inLifecycle = true;
                        break;
                    }
                }
            }
            if (!inStages && !inLifecycle) {
                throw new IllegalArgumentException("unknown crop stage: " + stage);
            }
            return stage;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("invalid crop profile params", e);
        }
    }

    private record ProfileRow(String code, String paramsJson) {}
}
