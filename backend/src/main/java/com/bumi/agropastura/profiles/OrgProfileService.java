package com.bumi.agropastura.profiles;

import com.bumi.agropastura.profiles.OrgProfileDtos.*;
import com.bumi.agropastura.service.ConflictException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Org-scoped biological profile editor for crop, soil, and species profiles.
 * Aquaculture profiles are managed separately in AquaProfileService.
 * Strictly append-only: never UPDATEs or DELETEs *_profile_versions rows.
 */
@Service
@RequiredArgsConstructor
public class OrgProfileService {

    public static final Set<String> DOMAINS = Set.of("crop", "soil", "species");
    private static final Set<String> TRACKING_MODES = Set.of("individual", "batch_flock", "colony", "area_mass");
    private static final Set<String> TRACKING_UNITS = Set.of("head", "kg", "colony", "tray", "bag", "line_m", "unit");
    private static final Set<String> FEED_MODES = Set.of("dmi_ration", "fcr_batch", "substrate_waste", "none");
    private static final Set<String> HARVEST_MODES = Set.of("terminal", "recurring", "mixed");
    private static final Set<String> OUTPUT_TYPES = Set.of("milk", "egg", "wool", "honey", "beeswax", "live_animal");
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public List<OrgProfileSummaryDto> list(UUID userId, UUID orgId, String domain) {
        String d = requireDomain(domain);
        requireOrgMember(userId, orgId);

        List<OrgProfileSummaryDto> rows = switch (d) {
            case "crop" -> listCrop(orgId);
            case "soil" -> listSoil(orgId);
            default -> listSpecies(orgId);
        };

        Set<String> orgCodes = new HashSet<>();
        for (OrgProfileSummaryDto r : rows) {
            if ("org".equals(r.source())) orgCodes.add(r.code());
        }
        return rows.stream()
                .map(r -> new OrgProfileSummaryDto(
                        r.profileId(), r.domain(), r.code(), r.name(), r.source(),
                        r.speciesKey(), r.purpose(), r.latestVersionId(), r.latestVersionNo(),
                        r.notes(), r.createdAt(), r.params(),
                        "global".equals(r.source()) && orgCodes.contains(r.code())))
                .sorted(Comparator.comparing(OrgProfileSummaryDto::code)
                        .thenComparing(r -> "org".equals(r.source()) ? 0 : 1))
                .toList();
    }

    public List<OrgProfileVersionDto> versions(UUID userId, UUID orgId, String domain, UUID profileId) {
        String d = requireDomain(domain);
        requireOrgMember(userId, orgId);
        requireProfileReadable(orgId, d, profileId);

        return switch (d) {
            case "crop" -> jdbc.query(
                    "select id, crop_profile_id as profile_id, version, notes, created_at, params::text as params_json, age_band_rules::text as age_json"
                            + " from crop_profile_versions where crop_profile_id = ? order by version desc",
                    (rs, i) -> {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("params", parseJson(rs.getString("params_json")));
                        String age = rs.getString("age_json");
                        m.put("ageBandRules", age == null ? null : parseJson(age));
                        return new OrgProfileVersionDto(
                                rs.getObject("id", UUID.class), rs.getObject("profile_id", UUID.class),
                                rs.getInt("version"), rs.getString("notes"),
                                toOffsetDateTime(rs.getObject("created_at")), m);
                    },
                    profileId);
            case "soil" -> jdbc.query(
                    "select id, soil_profile_id as profile_id, version, notes, created_at,"
                            + " field_capacity_mm, wilting_point_mm, max_daily_drainage_rate_mm,"
                            + " readily_available_fraction, runoff_factor"
                            + " from soil_profile_versions where soil_profile_id = ? order by version desc",
                    (rs, i) -> new OrgProfileVersionDto(
                            rs.getObject("id", UUID.class), rs.getObject("profile_id", UUID.class),
                            rs.getInt("version"), rs.getString("notes"),
                            toOffsetDateTime(rs.getObject("created_at")),
                            soilMap(rs.getBigDecimal("field_capacity_mm"), rs.getBigDecimal("wilting_point_mm"),
                                    rs.getBigDecimal("max_daily_drainage_rate_mm"),
                                    rs.getBigDecimal("readily_available_fraction"), rs.getBigDecimal("runoff_factor"))),
                    profileId);
            default -> jdbc.query(
                    "select id, species_profile_id as profile_id, version, notes, created_at, params::text as params_json,"
                            + " tracking_mode, tracking_unit, uses_feed, feed_mode, harvest_mode,"
                            + " output_types, enabled_calc_modules, gestation_days, oestrous_cycle_days, weaning_age_days,"
                            + " point_of_lay_days, peak_lay_days, culling_days, incubation_days"
                            + " from species_profile_versions where species_profile_id = ? order by version desc",
                    (rs, i) -> new OrgProfileVersionDto(
                            rs.getObject("id", UUID.class), rs.getObject("profile_id", UUID.class),
                            rs.getInt("version"), rs.getString("notes"),
                            toOffsetDateTime(rs.getObject("created_at")),
                            speciesMap(rs)),
                    profileId);
        };
    }

    @Transactional
    public OrgProfileSummaryDto copy(UUID userId, UUID orgId, String domain, UUID sourceProfileId, CopyProfileRequest req) {
        String d = requireDomain(domain);
        requireOrgManager(userId, orgId);

        String parentTable = parentTable(d);
        List<Map<String, Object>> srcRows = jdbc.queryForList(
                "select * from " + parentTable + " where id = ?", sourceProfileId);
        if (srcRows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "profile not found");
        }
        Map<String, Object> src = srcRows.get(0);
        if (src.get("organization_id") != null) {
            throw new IllegalArgumentException("only global profiles can be cloned");
        }
        String code = (String) src.get("code");
        String name = (req != null && req.name() != null && !req.name().isBlank())
                ? req.name().trim() : (String) src.get("name");
        String notes = (req != null && req.notes() != null && !req.notes().isBlank())
                ? req.notes().trim() : "Cloned from global " + code;

        UUID newProfileId;
        try {
            newProfileId = switch (d) {
                case "crop" -> jdbc.queryForObject(
                        "insert into crop_profiles (organization_id, code, name, category) values (?, ?, ?, ?) returning id",
                        UUID.class, orgId, code, name, src.get("category"));
                case "soil" -> jdbc.queryForObject(
                        "insert into soil_profiles (organization_id, code, name) values (?, ?, ?) returning id",
                        UUID.class, orgId, code, name);
                default -> jdbc.queryForObject(
                        "insert into species_profiles (organization_id, code, name, category, species_key, purpose)"
                                + " values (?, ?, ?, ?, ?, ?) returning id",
                        UUID.class, orgId, code, name, src.get("category"), src.get("species_key"), src.get("purpose"));
            };
        } catch (DuplicateKeyException e) {
            throw new ConflictException("organization already has a copy of " + code);
        }

        // Copy latest version from global profile into version = 1
        List<OrgProfileVersionDto> srcVersions = versions(userId, orgId, d, sourceProfileId);
        Map<String, Object> latestParams = srcVersions.isEmpty() ? Map.of() : srcVersions.get(0).params();
        insertVersion(d, newProfileId, 1, latestParams, notes);

        return list(userId, orgId, d).stream()
                .filter(p -> newProfileId.equals(p.profileId()))
                .findFirst()
                .orElseThrow();
    }

    @Transactional
    public OrgProfileVersionDto publishVersion(UUID userId, UUID orgId, String domain, UUID profileId,
                                               PublishProfileVersionRequest req) {
        String d = requireDomain(domain);
        requireOrgManager(userId, orgId);

        String parentTable = parentTable(d);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select organization_id from " + parentTable + " where id = ?", profileId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "profile not found");
        }
        UUID ownerOrg = (UUID) rows.get(0).get("organization_id");
        if (ownerOrg == null || !orgId.equals(ownerOrg)) {
            throw new AccessDeniedException("global or cross-org profiles cannot be edited directly");
        }

        validateParams(d, req.params());
        String versionTable = versionTable(d);
        String fkCol = fkColumn(d);
        Integer maxVer = jdbc.queryForObject(
                "select coalesce(max(version), 0) from " + versionTable + " where " + fkCol + " = ?",
                Integer.class, profileId);
        int nextVer = (maxVer == null ? 0 : maxVer) + 1;
        String notes = (req.notes() == null || req.notes().isBlank()) ? null : req.notes().trim();
        UUID verId = insertVersion(d, profileId, nextVer, req.params(), notes);

        return new OrgProfileVersionDto(verId, profileId, nextVer, notes, OffsetDateTime.now(ZoneOffset.UTC), req.params());
    }

    // ------------------------------------------------------------------ validation

    public static void validateParams(String domain, Map<String, Object> params) {
        if (params == null) throw new IllegalArgumentException("params must not be null");
        switch (domain) {
            case "soil" -> validateSoil(params);
            case "crop" -> validateCrop(params);
            case "species" -> validateSpecies(params);
            default -> throw new IllegalArgumentException("unknown profile domain: " + domain);
        }
    }

    private static void validateSoil(Map<String, Object> p) {
        double fc = reqDouble(p, "fieldCapacityMm");
        double wp = reqDouble(p, "wiltingPointMm");
        double drain = reqDouble(p, "maxDailyDrainageRateMm");
        double raw = reqDouble(p, "readilyAvailableFraction");
        double runoff = reqDouble(p, "runoffFactor");
        if (wp >= fc) throw new IllegalArgumentException("wiltingPointMm must be less than fieldCapacityMm");
        if (drain <= 0) throw new IllegalArgumentException("maxDailyDrainageRateMm must be > 0");
        if (raw <= 0 || raw > 1) throw new IllegalArgumentException("readilyAvailableFraction must be in (0, 1]");
        if (runoff < 0 || runoff > 1) throw new IllegalArgumentException("runoffFactor must be in [0, 1]");
    }

    @SuppressWarnings("unchecked")
    private static void validateCrop(Map<String, Object> p) {
        Object ageObj = p.get("ageBandRules");
        if (ageObj == null) return;
        if (!(ageObj instanceof Map<?, ?> age)) {
            throw new IllegalArgumentException("ageBandRules must be an object");
        }
        int imm = reqInt((Map<String, Object>) age, "immature_max_years");
        int ym = reqInt((Map<String, Object>) age, "young_mature_max_years");
        int prime = reqInt((Map<String, Object>) age, "prime_max_years");
        int old = reqInt((Map<String, Object>) age, "old_max_years");
        if (imm <= 0 || !(imm < ym && ym < prime && prime < old)) {
            throw new IllegalArgumentException("ageBandRules must be strictly ascending positive integers");
        }
    }

    private static void validateSpecies(Map<String, Object> p) {
        Integer gest = optInt(p, "gestationDays");
        if (gest != null && (gest < 14 || gest > 400)) {
            throw new IllegalArgumentException("gestationDays must be between 14 and 400");
        }
        Integer cycle = optInt(p, "oestrousCycleDays");
        if (cycle != null && (cycle < 7 || cycle > 60)) {
            throw new IllegalArgumentException("oestrousCycleDays must be between 7 and 60");
        }
        Integer wean = optInt(p, "weaningAgeDays");
        if (wean != null && (wean < 1 || wean > 1000)) {
            throw new IllegalArgumentException("weaningAgeDays must be between 1 and 1000");
        }
        Integer pol = optInt(p, "pointOfLayDays");
        if (pol != null && (pol < 21 || pol > 365)) {
            throw new IllegalArgumentException("pointOfLayDays must be between 21 and 365");
        }
        Integer peak = optInt(p, "peakLayDays");
        if (peak != null && (peak < 28 || peak > 500)) {
            throw new IllegalArgumentException("peakLayDays must be between 28 and 500");
        }
        Integer cull = optInt(p, "cullingDays");
        if (cull != null && (cull < 21 || cull > 1500)) {
            throw new IllegalArgumentException("cullingDays must be between 21 and 1500");
        }
        Integer incub = optInt(p, "incubationDays");
        if (incub != null && (incub < 10 || incub > 60)) {
            throw new IllegalArgumentException("incubationDays must be between 10 and 60");
        }
        if (pol != null && peak != null && peak <= pol) {
            throw new IllegalArgumentException("peakLayDays must be greater than pointOfLayDays");
        }
        if (peak != null && cull != null && cull <= peak) {
            throw new IllegalArgumentException("cullingDays must be greater than peakLayDays");
        }
        if (pol != null && cull != null && cull <= pol) {
            throw new IllegalArgumentException("cullingDays must be greater than pointOfLayDays");
        }
        String tm = optStr(p, "trackingMode");
        if (tm != null && !TRACKING_MODES.contains(tm)) throw new IllegalArgumentException("invalid trackingMode");
        String tu = optStr(p, "trackingUnit");
        if (tu != null && !TRACKING_UNITS.contains(tu)) throw new IllegalArgumentException("invalid trackingUnit");
        String fm = optStr(p, "feedMode");
        if (fm != null && !FEED_MODES.contains(fm)) throw new IllegalArgumentException("invalid feedMode");
        String hm = optStr(p, "harvestMode");
        if (hm != null && !HARVEST_MODES.contains(hm)) throw new IllegalArgumentException("invalid harvestMode");
        Boolean usesFeed = p.get("usesFeed") instanceof Boolean b ? b : null;
        if (Boolean.FALSE.equals(usesFeed) && fm != null && !"none".equals(fm)) {
            throw new IllegalArgumentException("usesFeed=false allows only feedMode=none or null");
        }
        if (p.get("outputTypes") instanceof List<?> outs) {
            for (Object o : outs) {
                if (!(o instanceof String s) || !OUTPUT_TYPES.contains(s)) {
                    throw new IllegalArgumentException("invalid outputType");
                }
            }
        }
        if (p.get("enabledCalcModules") instanceof List<?> mods) {
            for (Object o : mods) {
                if (!(o instanceof String s) || s.contains("@")) {
                    throw new IllegalArgumentException("enabledCalcModules must not contain '@'");
                }
            }
        }
    }

    // ------------------------------------------------------------------ private SQL helpers

    private List<OrgProfileSummaryDto> listCrop(UUID orgId) {
        return jdbc.query(
                "select distinct on (p.id) p.id, p.code, p.name, p.organization_id,"
                        + " v.id as vid, v.version, v.notes, v.created_at,"
                        + " v.params::text as params_json, v.age_band_rules::text as age_json"
                        + " from crop_profiles p join crop_profile_versions v on v.crop_profile_id = p.id"
                        + " where p.organization_id is null or p.organization_id = ?"
                        + " order by p.id, v.version desc",
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("params", parseJson(rs.getString("params_json")));
                    String age = rs.getString("age_json");
                    m.put("ageBandRules", age == null ? null : parseJson(age));
                    return new OrgProfileSummaryDto(
                            rs.getObject("id", UUID.class), "crop", rs.getString("code"), rs.getString("name"),
                            rs.getObject("organization_id") == null ? "global" : "org", null, null,
                            rs.getObject("vid", UUID.class), rs.getInt("version"), rs.getString("notes"),
                            toOffsetDateTime(rs.getObject("created_at")), m, false);
                }, orgId);
    }

    private List<OrgProfileSummaryDto> listSoil(UUID orgId) {
        return jdbc.query(
                "select distinct on (p.id) p.id, p.code, p.name, p.organization_id,"
                        + " v.id as vid, v.version, v.notes, v.created_at,"
                        + " v.field_capacity_mm, v.wilting_point_mm, v.max_daily_drainage_rate_mm,"
                        + " v.readily_available_fraction, v.runoff_factor"
                        + " from soil_profiles p join soil_profile_versions v on v.soil_profile_id = p.id"
                        + " where p.organization_id is null or p.organization_id = ?"
                        + " order by p.id, v.version desc",
                (rs, i) -> new OrgProfileSummaryDto(
                        rs.getObject("id", UUID.class), "soil", rs.getString("code"), rs.getString("name"),
                        rs.getObject("organization_id") == null ? "global" : "org", null, null,
                        rs.getObject("vid", UUID.class), rs.getInt("version"), rs.getString("notes"),
                        toOffsetDateTime(rs.getObject("created_at")),
                        soilMap(rs.getBigDecimal("field_capacity_mm"), rs.getBigDecimal("wilting_point_mm"),
                                rs.getBigDecimal("max_daily_drainage_rate_mm"),
                                rs.getBigDecimal("readily_available_fraction"), rs.getBigDecimal("runoff_factor")),
                        false), orgId);
    }

    private List<OrgProfileSummaryDto> listSpecies(UUID orgId) {
        return jdbc.query(
                "select distinct on (p.id) p.id, p.code, p.name, p.organization_id, p.species_key, p.purpose,"
                        + " v.id as vid, v.version, v.notes, v.created_at, v.params::text as params_json,"
                        + " v.tracking_mode, v.tracking_unit, v.uses_feed, v.feed_mode, v.harvest_mode,"
                        + " v.output_types, v.enabled_calc_modules, v.gestation_days, v.oestrous_cycle_days, v.weaning_age_days,"
                        + " v.point_of_lay_days, v.peak_lay_days, v.culling_days, v.incubation_days"
                        + " from species_profiles p join species_profile_versions v on v.species_profile_id = p.id"
                        + " where p.organization_id is null or p.organization_id = ?"
                        + " order by p.id, v.version desc",
                (rs, i) -> new OrgProfileSummaryDto(
                        rs.getObject("id", UUID.class), "species", rs.getString("code"), rs.getString("name"),
                        rs.getObject("organization_id") == null ? "global" : "org",
                        rs.getString("species_key"), rs.getString("purpose"),
                        rs.getObject("vid", UUID.class), rs.getInt("version"), rs.getString("notes"),
                        toOffsetDateTime(rs.getObject("created_at")), speciesMap(rs), false), orgId);
    }

    private UUID insertVersion(String d, UUID profileId, int version, Map<String, Object> params, String notes) {
        return switch (d) {
            case "crop" -> {
                Object inner = params.get("params") instanceof Map<?, ?> m ? m : Map.of();
                Object age = params.get("ageBandRules");
                yield jdbc.queryForObject(
                        "insert into crop_profile_versions (crop_profile_id, version, params, age_band_rules, notes)"
                                + " values (?, ?, ?::jsonb, ?::jsonb, ?) returning id",
                        UUID.class, profileId, version, toJson(inner), age == null ? null : toJson(age), notes);
            }
            case "soil" -> jdbc.queryForObject(
                    "insert into soil_profile_versions (soil_profile_id, version, field_capacity_mm, wilting_point_mm,"
                            + " max_daily_drainage_rate_mm, readily_available_fraction, runoff_factor, notes)"
                            + " values (?, ?, ?, ?, ?, ?, ?, ?) returning id",
                    UUID.class, profileId, version,
                    reqDouble(params, "fieldCapacityMm"), reqDouble(params, "wiltingPointMm"),
                    reqDouble(params, "maxDailyDrainageRateMm"), reqDouble(params, "readilyAvailableFraction"),
                    reqDouble(params, "runoffFactor"), notes);
            default -> {
                Object inner = params.get("params") instanceof Map<?, ?> m ? m : Map.of();
                yield jdbc.queryForObject(
                        "insert into species_profile_versions (species_profile_id, version, params, notes,"
                                + " tracking_mode, tracking_unit, uses_feed, feed_mode, harvest_mode,"
                                + " gestation_days, oestrous_cycle_days, weaning_age_days,"
                                + " point_of_lay_days, peak_lay_days, culling_days, incubation_days)"
                                + " values (?, ?, ?::jsonb, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) returning id",
                        UUID.class, profileId, version, toJson(inner), notes,
                        optStr(params, "trackingMode"), optStr(params, "trackingUnit"),
                        params.get("usesFeed") instanceof Boolean b ? b : null,
                        optStr(params, "feedMode"), optStr(params, "harvestMode"),
                        optInt(params, "gestationDays"), optInt(params, "oestrousCycleDays"),
                        optInt(params, "weaningAgeDays"),
                        optInt(params, "pointOfLayDays"), optInt(params, "peakLayDays"),
                        optInt(params, "cullingDays"), optInt(params, "incubationDays"));
            }
        };
    }

    private void requireOrgMember(UUID userId, UUID orgId) {
        if (jdbc.queryForList("select 1 from organization_memberships"
                + " where organization_id = ? and user_id = ? and revoked_at is null", orgId, userId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
    }

    private void requireOrgManager(UUID userId, UUID orgId) {
        if (jdbc.queryForList("select 1 from organization_memberships"
                + " where organization_id = ? and user_id = ? and revoked_at is null and role in ('owner', 'manager')",
                orgId, userId).isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
    }

    private void requireProfileReadable(UUID orgId, String d, UUID profileId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select organization_id from " + parentTable(d) + " where id = ?", profileId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "profile not found");
        UUID ownerOrg = (UUID) rows.get(0).get("organization_id");
        if (ownerOrg != null && !orgId.equals(ownerOrg)) throw new AccessDeniedException("access denied");
    }

    private static String requireDomain(String domain) {
        String d = domain == null ? "" : domain.trim().toLowerCase(Locale.ROOT);
        if (!DOMAINS.contains(d)) throw new IllegalArgumentException("unknown profile domain: " + d);
        return d;
    }

    private static String parentTable(String d) {
        return d + "_profiles";
    }

    private static String versionTable(String d) {
        return d + "_profile_versions";
    }

    private static String fkColumn(String d) {
        return d + "_profile_id";
    }

    private Map<String, Object> soilMap(Number fc, Number wp, Number drain, Number raw, Number runoff) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("fieldCapacityMm", fc);
        m.put("wiltingPointMm", wp);
        m.put("maxDailyDrainageRateMm", drain);
        m.put("readilyAvailableFraction", raw);
        m.put("runoffFactor", runoff);
        return m;
    }

    private Map<String, Object> speciesMap(java.sql.ResultSet rs) throws java.sql.SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("params", parseJson(rs.getString("params_json")));
        m.put("trackingMode", rs.getString("tracking_mode"));
        m.put("trackingUnit", rs.getString("tracking_unit"));
        m.put("usesFeed", rs.getObject("uses_feed"));
        m.put("feedMode", rs.getString("feed_mode"));
        m.put("harvestMode", rs.getString("harvest_mode"));
        m.put("gestationDays", rs.getObject("gestation_days"));
        m.put("oestrousCycleDays", rs.getObject("oestrous_cycle_days"));
        m.put("weaningAgeDays", rs.getObject("weaning_age_days"));
        m.put("pointOfLayDays", rs.getObject("point_of_lay_days"));
        m.put("peakLayDays", rs.getObject("peak_lay_days"));
        m.put("cullingDays", rs.getObject("culling_days"));
        m.put("incubationDays", rs.getObject("incubation_days"));
        return m;
    }

    private Map<String, Object> parseJson(String raw) {
        if (raw == null || raw.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(raw, MAP_TYPE);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            throw new IllegalArgumentException("invalid JSON payload", e);
        }
    }

    private static double reqDouble(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (v instanceof Number n) return n.doubleValue();
        throw new IllegalArgumentException(key + " must be a number");
    }

    private static int reqInt(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (v instanceof Number n) return n.intValue();
        throw new IllegalArgumentException(key + " must be an integer");
    }

    private static Integer optInt(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (v == null) return null;
        if (v instanceof Number n) return n.intValue();
        throw new IllegalArgumentException(key + " must be an integer");
    }

    private static String optStr(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (v == null) return null;
        if (v instanceof String s) return s.isBlank() ? null : s.trim();
        throw new IllegalArgumentException(key + " must be a string");
    }

    private static OffsetDateTime toOffsetDateTime(Object value) {
        if (value == null) return null;
        if (value instanceof OffsetDateTime odt) return odt;
        if (value instanceof java.sql.Timestamp ts) return ts.toInstant().atOffset(ZoneOffset.UTC);
        return null;
    }
}
