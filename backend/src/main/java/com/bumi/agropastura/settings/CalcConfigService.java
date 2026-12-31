package com.bumi.agropastura.settings;

import com.bumi.agropastura.settings.CalcConfigDtos.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Manager+ read/append API for org-scoped calc_config_versions (immutable) and org_settings.
 * Never updates or deletes historical calc_config_versions rows.
 */
@Service
@RequiredArgsConstructor
public class CalcConfigService {

    public static final List<String> MANAGED_MODULES = List.of(
            "iot.sensor_limits",
            "iot.paddock_alarm",
            "forecast.risk",
            "company.machine_risk",
            "fire.dry_day",
            "livestock.calendar",
            "livestock.vaccine_drafts",
            "care.cues",
            "fauna.ration"
    );

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public List<CalcConfigSummaryDto> listConfigs(UUID userId, UUID orgId) {
        requireOrgManager(userId, orgId);
        List<CalcConfigSummaryDto> out = new ArrayList<>();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        for (String module : MANAGED_MODULES) {
            List<CalcConfigSummaryDto> rows = jdbc.query(
                    "select module, version, revision, supersedes_id, effective_from, is_placeholder, organization_id, config::text, notes, created_at"
                            + " from calc_config_versions"
                            + " where module = ? and effective_from <= ? and module_version = coalesce(?, module_version)"
                            + "   and (organization_id is null or organization_id = ?)"
                            + " order by effective_from desc, organization_id nulls last, revision desc, created_at desc, id desc"
                            + " limit 1",
                    (rs, i) -> new CalcConfigSummaryDto(
                            rs.getString("module"),
                            rs.getInt("version"),
                            rs.getInt("revision"),
                            rs.getObject("supersedes_id", UUID.class),
                            rs.getDate("effective_from").toLocalDate(),
                            rs.getBoolean("is_placeholder"),
                            rs.getObject("organization_id", UUID.class) != null,
                            parseJson(rs.getString("config")),
                            rs.getString("notes"),
                            toOffsetDateTime(rs.getObject("created_at"))),
                    // fauna.ration keeps one row per module version: only the @3 settings are edited here
                    module, today, "fauna.ration".equals(module) ? 3 : null, orgId);
            if (!rows.isEmpty()) out.add(rows.get(0));
        }
        return out;
    }

    @Transactional
    public CalcConfigSummaryDto publishConfig(UUID userId, UUID orgId, String moduleKey, PublishCalcConfigRequest req) {
        requireOrgManager(userId, orgId);
        if (!MANAGED_MODULES.contains(moduleKey)) {
            throw new IllegalArgumentException("unknown config module: " + moduleKey);
        }
        if (req.config() == null || req.config().isEmpty()) {
            throw new IllegalArgumentException("config must not be empty");
        }
        if ("fauna.ration".equals(moduleKey)) requireRationStageConfig(req.config());
        if ("care.cues".equals(moduleKey)) requireCareCueConfig(req.config());
        Integer maxVersion = jdbc.queryForObject(
                "select coalesce(max(version), 0) from calc_config_versions"
                        + " where module = ? and organization_id = ?",
                Integer.class, moduleKey, orgId);
        int nextVersion = (maxVersion == null ? 0 : maxVersion) + 1;

        List<Map<String, Object>> priorSameDate = jdbc.queryForList(
                "select id, revision from calc_config_versions"
                        + " where module = ? and organization_id = ? and effective_from = ?"
                        + " order by revision desc, created_at desc, id desc limit 1",
                moduleKey, orgId, req.effectiveFrom());
        int nextRevision = 1;
        UUID supersedesId = null;
        if (!priorSameDate.isEmpty()) {
            Map<String, Object> prev = priorSameDate.get(0);
            supersedesId = (UUID) prev.get("id");
            Number prevRev = (Number) prev.get("revision");
            nextRevision = (prevRev == null ? 1 : prevRev.intValue()) + 1;
        }

        String json = toJson(req.config());
        String notes = (req.notes() == null || req.notes().isBlank()) ? null : req.notes().trim();

        return jdbc.queryForObject(
                "insert into calc_config_versions (module, version, revision, supersedes_id, module_version, effective_from, config, notes, organization_id)"
                        + " values (?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?)"
                        + " returning module, version, revision, supersedes_id, effective_from, is_placeholder, organization_id, config::text, notes, created_at",
                (rs, i) -> new CalcConfigSummaryDto(
                        rs.getString("module"),
                        rs.getInt("version"),
                        rs.getInt("revision"),
                        rs.getObject("supersedes_id", UUID.class),
                        rs.getDate("effective_from").toLocalDate(),
                        rs.getBoolean("is_placeholder"),
                        true,
                        parseJson(rs.getString("config")),
                        rs.getString("notes"),
                        toOffsetDateTime(rs.getObject("created_at"))),
                moduleKey, nextVersion, nextRevision, supersedesId, "fauna.ration".equals(moduleKey) ? 3 : 1,
                req.effectiveFrom(), json, notes, orgId);
    }

    /**
     * A value of the wrong type reads as unset, which would silently hide cues, so it is refused here.
     * {@code recent_spray_hours} is required: without it a spray with no re-entry time warns nobody.
     */
    private static void requireCareCueConfig(Map<String, Object> config) {
        if (config.get("recent_spray_hours") == null) {
            throw new IllegalArgumentException("recent_spray_hours is required");
        }
        for (String key : List.of("recent_spray_hours", "horizon_days", "arrival_watch_days",
                "post_weaning_watch_days", "harvest_lookback_hours", "late_pregnancy_days", "heat_check_soon_days")) {
            requireWholeNumber(key, config.get(key));
        }
        for (String key : List.of("fasting_days_before", "grading_every_days", "harvest_target_hours")) {
            requireObject(key, config.get(key)).forEach((k, v) -> requireWholeNumber(key + "." + k, v));
        }
        requireObject("flock", config.get("flock")).forEach((species, stages) ->
                requireObject("flock." + species, stages)
                        .forEach((k, v) -> requireWholeNumber("flock." + species + "." + k, v)));
    }

    /** Empty, or a whole number above zero. */
    private static void requireWholeNumber(String key, Object value) {
        if (value != null && !(value instanceof Number n && n.doubleValue() >= 1
                && n.doubleValue() == Math.floor(n.doubleValue()))) {
            throw new IllegalArgumentException(key + " must be empty or a whole number above 0");
        }
    }

    private static Map<?, ?> requireObject(String key, Object value) {
        if (value == null) return Map.of();
        if (value instanceof Map<?, ?> map) return map;
        throw new IllegalArgumentException(key + " must be an object");
    }

    private static void requireRationStageConfig(Map<String, Object> config) {
        for (String key : List.of("dmi_deficit_warn_pct", "cp_deficit_warn_pct", "energy_deficit_warn_pct")) {
            if (!(config.get(key) instanceof Number)) throw new IllegalArgumentException(key + " must be a number");
        }
        for (String key : List.of("late_pregnancy_factor", "lactation_factor")) {
            Object v = config.get(key);
            if (v != null && !(v instanceof Number n && n.doubleValue() >= 1.0 && n.doubleValue() <= 2.0)) {
                throw new IllegalArgumentException(key + " must be empty or between 1.0 and 2.0");
            }
        }
    }

    public OrgSettingsDto getSettings(UUID userId, UUID orgId) {
        requireOrgManager(userId, orgId);
        List<OrgSettingsDto> rows = jdbc.query(
                "select organization_id, default_handoff_buyer_name, updated_at, updated_by"
                        + " from org_settings where organization_id = ?",
                (rs, i) -> new OrgSettingsDto(
                        rs.getObject("organization_id", UUID.class),
                        rs.getString("default_handoff_buyer_name"),
                        toOffsetDateTime(rs.getObject("updated_at")),
                        rs.getObject("updated_by", UUID.class)),
                orgId);
        return rows.isEmpty() ? new OrgSettingsDto(orgId, null, null, null) : rows.get(0);
    }

    @Transactional
    public OrgSettingsDto updateSettings(UUID userId, UUID orgId, UpdateOrgSettingsRequest req) {
        requireOrgManager(userId, orgId);
        String buyer = (req == null || req.defaultHandoffBuyerName() == null || req.defaultHandoffBuyerName().isBlank())
                ? null : req.defaultHandoffBuyerName().trim();
        return jdbc.queryForObject(
                "insert into org_settings (organization_id, default_handoff_buyer_name, updated_at, updated_by)"
                        + " values (?, ?, now(), ?)"
                        + " on conflict (organization_id)"
                        + " do update set default_handoff_buyer_name = excluded.default_handoff_buyer_name,"
                        + " updated_at = now(), updated_by = excluded.updated_by"
                        + " returning organization_id, default_handoff_buyer_name, updated_at, updated_by",
                (rs, i) -> new OrgSettingsDto(
                        rs.getObject("organization_id", UUID.class),
                        rs.getString("default_handoff_buyer_name"),
                        toOffsetDateTime(rs.getObject("updated_at")),
                        rs.getObject("updated_by", UUID.class)),
                orgId, buyer, userId);
    }

    /** Optional lookup used by PostProductionService when recipientName is omitted. */
    public Optional<String> defaultHandoffBuyerNameForFarm(UUID farmId) {
        List<String> rows = jdbc.queryForList(
                "select s.default_handoff_buyer_name"
                        + " from farms f"
                        + " left join org_settings s on s.organization_id = f.organization_id"
                        + " where f.id = ?",
                String.class, farmId);
        if (rows.isEmpty() || rows.get(0) == null || rows.get(0).isBlank()) return Optional.empty();
        return Optional.of(rows.get(0).trim());
    }

    private void requireOrgManager(UUID userId, UUID orgId) {
        if (jdbc.queryForList(
                "select 1 from organization_memberships"
                        + " where organization_id = ? and user_id = ?"
                        + " and revoked_at is null and role in ('owner', 'manager')",
                orgId, userId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
    }

    private Map<String, Object> parseJson(String raw) {
        try {
            return objectMapper.readValue(raw, MAP_TYPE);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String toJson(Map<String, Object> map) {
        try {
            return objectMapper.writeValueAsString(map);
        } catch (Exception e) {
            throw new IllegalArgumentException("invalid config JSON", e);
        }
    }

    private static OffsetDateTime toOffsetDateTime(Object value) {
        if (value == null) return null;
        if (value instanceof OffsetDateTime odt) return odt;
        if (value instanceof java.sql.Timestamp ts) return ts.toInstant().atOffset(ZoneOffset.UTC);
        return null;
    }
}
