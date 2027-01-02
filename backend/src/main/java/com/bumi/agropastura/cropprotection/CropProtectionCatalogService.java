package com.bumi.agropastura.cropprotection;

import com.bumi.agropastura.cropprotection.CropProtectionDtos.CreateCropProtectionProductRequest;
import com.bumi.agropastura.cropprotection.CropProtectionDtos.CropProtectionProductDto;
import com.bumi.agropastura.cropprotection.CropProtectionDtos.WaitingDaysResolution;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Versioned, org-overridable crop-protection product catalog with waiting-day lookup.
 * Global seeded rows are starter PLACEHOLDER values only, never legally certified labels.
 * Publishing a new version never alters historical crop_treatments rows.
 */
@Service
@RequiredArgsConstructor
public class CropProtectionCatalogService {

    public static final Set<String> CATEGORIES = Set.of(
            "insecticide", "fungicide", "herbicide", "bactericide", "biological", "other");
    private static final TypeReference<Map<String, Integer>> OVERRIDE_MAP = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    /**
     * Pure waiting-day resolver.
     * Prefers an exact (case-insensitive) crop profile code match in {@code cropPhiOverrides};
     * otherwise falls back to {@code defaultPhiDays}. Preserves {@code null} {@code defaultReiHours}.
     */
    public static WaitingDaysResolution resolveWaitingDays(
            int defaultPhiDays,
            Integer defaultReiHours,
            Map<String, Integer> cropPhiOverrides,
            boolean isPlaceholder,
            String cropProfileCode
    ) {
        int phiDays = defaultPhiDays;
        boolean matchedOverride = false;
        if (cropProfileCode != null && !cropProfileCode.isBlank() && cropPhiOverrides != null && !cropPhiOverrides.isEmpty()) {
            String target = cropProfileCode.trim().toUpperCase(Locale.ROOT);
            for (Map.Entry<String, Integer> e : cropPhiOverrides.entrySet()) {
                if (e.getKey() != null && e.getKey().trim().toUpperCase(Locale.ROOT).equals(target) && e.getValue() != null) {
                    phiDays = e.getValue();
                    matchedOverride = true;
                    break;
                }
            }
        }
        return new WaitingDaysResolution(phiDays, defaultReiHours, matchedOverride, isPlaceholder);
    }

    public List<CropProtectionProductDto> list(UUID userId, UUID orgId, String query, String cropCode, LocalDate asOf) {
        requireOrgMember(userId, orgId);
        LocalDate effectiveAsOf = asOf == null ? LocalDate.now() : asOf;
        String needle = query == null || query.isBlank() ? null : "%" + query.trim().toLowerCase(Locale.ROOT) + "%";

        String sql = """
                with ranked as (
                    select p.id as product_id,
                           p.code,
                           p.name,
                           p.active_ingredient,
                           p.category,
                           p.mode_of_action_group,
                           p.organization_id as product_org_id,
                           v.id as version_id,
                           v.organization_id as version_org_id,
                           v.version_no,
                           v.effective_from,
                           v.default_phi_days,
                           v.default_rei_hours,
                           v.crop_phi_overrides::text as overrides_json,
                           v.is_placeholder,
                           v.notes,
                           v.created_at,
                           row_number() over (
                               partition by p.id
                               order by case when v.organization_id = ? then 0 else 1 end,
                                        v.effective_from desc,
                                        v.version_no desc
                           ) as rn
                      from crop_protection_products p
                      join crop_protection_product_versions v
                        on v.product_id = p.id
                       and (v.organization_id is null or v.organization_id = ?)
                       and v.effective_from <= ?
                     where p.is_active = true
                       and (p.organization_id is null or p.organization_id = ?)
                )
                select *
                  from ranked
                 where rn = 1
                """;
        List<Object> params = new ArrayList<>(List.of(orgId, orgId, Date.valueOf(effectiveAsOf), orgId));
        if (needle != null) {
            sql += " and (lower(code) like ? or lower(name) like ? or lower(active_ingredient) like ? or lower(coalesce(mode_of_action_group, '')) like ?)";
            params.add(needle);
            params.add(needle);
            params.add(needle);
            params.add(needle);
        }

        List<RawRow> rawRows = jdbc.query(sql, (rs, i) -> new RawRow(
                rs.getObject("product_id", UUID.class),
                rs.getObject("version_id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("active_ingredient"),
                rs.getString("category"),
                rs.getString("mode_of_action_group"),
                rs.getObject("product_org_id", UUID.class),
                rs.getObject("version_org_id", UUID.class),
                rs.getInt("version_no"),
                rs.getObject("effective_from", LocalDate.class),
                rs.getInt("default_phi_days"),
                rs.getObject("default_rei_hours") == null ? null : rs.getInt("default_rei_hours"),
                parseOverrides(rs.getString("overrides_json")),
                rs.getBoolean("is_placeholder"),
                rs.getString("notes"),
                toOffsetDateTime(rs.getObject("created_at"))
        ), params.toArray());

        // Prefer org-scoped product rows over global templates with the same code (case-insensitive)
        Set<String> globalCodes = new HashSet<>();
        Map<String, RawRow> chosenByCode = new LinkedHashMap<>();
        for (RawRow r : rawRows) {
            String key = r.code().trim().toUpperCase(Locale.ROOT);
            if (r.productOrgId() == null) {
                globalCodes.add(key);
            }
            RawRow existing = chosenByCode.get(key);
            if (existing == null || (existing.productOrgId() == null && r.productOrgId() != null)) {
                chosenByCode.put(key, r);
            }
        }

        List<CropProtectionProductDto> result = new ArrayList<>();
        for (RawRow r : chosenByCode.values()) {
            String key = r.code().trim().toUpperCase(Locale.ROOT);
            boolean isOrgSource = r.productOrgId() != null || r.versionOrgId() != null;
            boolean overridesGlobal = isOrgSource && globalCodes.contains(key);
            WaitingDaysResolution resolved = resolveWaitingDays(
                    r.defaultPhiDays(), r.defaultReiHours(), r.cropPhiOverrides(), r.isPlaceholder(), cropCode);
            result.add(new CropProtectionProductDto(
                    r.productId(), r.versionId(), r.code(), r.name(), r.activeIngredient(), r.category(),
                    isOrgSource ? "org" : "global", overridesGlobal,
                    r.versionNo(), r.effectiveFrom(),
                    r.defaultPhiDays(), r.defaultReiHours(),
                    resolved.phiDays(), resolved.reiHours(), resolved.matchedCropOverride(),
                    r.cropPhiOverrides(), resolved.isPlaceholder(), r.notes(), r.createdAt(),
                    r.modeOfActionGroup()
            ));
        }
        result.sort(Comparator.comparing(CropProtectionProductDto::name, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    @Transactional
    public CropProtectionProductDto createOrPublishVersion(UUID userId, UUID orgId, CreateCropProtectionProductRequest r) {
        requireOrgManager(userId, orgId);
        if (!CATEGORIES.contains(r.category())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown category: " + r.category());
        }
        String code = r.code().trim().toUpperCase(Locale.ROOT);
        LocalDate effectiveFrom = r.effectiveFrom() == null ? LocalDate.now() : r.effectiveFrom();
        Map<String, Integer> overrides = normalizeOverrides(r.cropPhiOverrides());

        // Check for an existing org-owned product with the same code
        List<UUID> orgProductIds = jdbc.queryForList(
                "select id from crop_protection_products where organization_id = ? and upper(code) = ?",
                UUID.class, orgId, code);
        String moa = ResistanceRotationMath.normalizeGroup(r.modeOfActionGroup());
        UUID productId;
        if (!orgProductIds.isEmpty()) {
            productId = orgProductIds.get(0);
            if (moa != null) {
                jdbc.update(
                        "update crop_protection_products set mode_of_action_group = ? where id = ? and organization_id = ?",
                        moa, productId, orgId);
            }
        } else {
            // Check if a global template exists with the same code: if so, attach org-scoped override version to it
            List<UUID> globalProductIds = jdbc.queryForList(
                    "select id from crop_protection_products where organization_id is null and upper(code) = ?",
                    UUID.class, code);
            if (!globalProductIds.isEmpty()) {
                productId = globalProductIds.get(0);
            } else {
                productId = jdbc.queryForObject(
                        "insert into crop_protection_products (organization_id, code, name, active_ingredient, category, mode_of_action_group, is_active)"
                                + " values (?,?,?,?,?,?,true) returning id",
                        UUID.class, orgId, code, r.name().trim(), r.activeIngredient().trim(), r.category(), moa);
            }
        }

        Integer maxVer = jdbc.queryForObject(
                "select coalesce(max(version_no), 0) from crop_protection_product_versions"
                        + " where product_id = ? and organization_id = ?",
                Integer.class, productId, orgId);
        int nextVer = (maxVer == null ? 0 : maxVer) + 1;

        UUID versionId = jdbc.queryForObject(
                "insert into crop_protection_product_versions ("
                        + " product_id, organization_id, version_no, effective_from,"
                        + " default_phi_days, default_rei_hours, crop_phi_overrides, notes, created_by"
                        + ") values (?,?,?,?,?,?,?::jsonb,?,?) returning id",
                UUID.class,
                productId, orgId, nextVer, Date.valueOf(effectiveFrom),
                r.defaultPhiDays(), r.defaultReiHours(), writeOverrides(overrides),
                r.notes() == null || r.notes().isBlank() ? null : r.notes().trim(),
                userId);

        Map<String, Object> row = jdbc.queryForMap(
                "select p.code, p.name, p.active_ingredient, p.category, p.mode_of_action_group, v.is_placeholder, v.notes, v.created_at"
                        + " from crop_protection_products p"
                        + " join crop_protection_product_versions v on v.product_id = p.id"
                        + " where v.id = ?",
                versionId);
        boolean isPlaceholder = Boolean.TRUE.equals(row.get("is_placeholder"));
        boolean overridesGlobal = jdbc.queryForObject(
                "select organization_id is null from crop_protection_products where id = ?",
                Boolean.class, productId);
        return new CropProtectionProductDto(
                productId, versionId,
                (String) row.get("code"),
                (String) row.get("name"),
                (String) row.get("active_ingredient"),
                (String) row.get("category"),
                "org", overridesGlobal,
                nextVer, effectiveFrom,
                r.defaultPhiDays(), r.defaultReiHours(),
                r.defaultPhiDays(), r.defaultReiHours(), false,
                overrides, isPlaceholder, (String) row.get("notes"),
                toOffsetDateTime(row.get("created_at")),
                (String) row.get("mode_of_action_group"));
    }

    public record ProductVersionResolution(
            UUID versionId,
            String productName,
            String activeIngredient,
            WaitingDaysResolution waitingDays
    ) {
    }

    /**
     * Resolves the latest effective version for a crop-protection product (org override preferred over global)
     * inside {@code farmId}. Enforces tenant isolation.
     */
    public ProductVersionResolution resolveLatestVersionForProduct(
            UUID farmId, UUID productId, UUID zoneId, LocalDate appliedDate) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select v.id as version_id, p.name as product_name, p.active_ingredient,"
                        + " v.default_phi_days, v.default_rei_hours, v.crop_phi_overrides::text as overrides_json,"
                        + " v.is_placeholder, v.organization_id as version_org_id,"
                        + " p.organization_id as product_org_id, f.organization_id as farm_org_id"
                        + " from crop_protection_products p"
                        + " join farms f on f.id = ?"
                        + " join crop_protection_product_versions v on v.product_id = p.id"
                        + "  and (v.organization_id is null or v.organization_id = f.organization_id)"
                        + "  and v.effective_from <= ?"
                        + " where p.id = ? and p.is_active = true"
                        + " order by case when v.organization_id = f.organization_id then 0 else 1 end,"
                        + "          v.effective_from desc, v.version_no desc"
                        + " limit 1",
                farmId, Date.valueOf(appliedDate), productId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown crop-protection product");
        }
        Map<String, Object> row = rows.get(0);
        UUID farmOrgId = (UUID) row.get("farm_org_id");
        UUID versionOrgId = (UUID) row.get("version_org_id");
        UUID productOrgId = (UUID) row.get("product_org_id");
        if ((versionOrgId != null && !farmOrgId.equals(versionOrgId))
                || (productOrgId != null && !farmOrgId.equals(productOrgId))) {
            throw new AccessDeniedException("access denied");
        }
        WaitingDaysResolution waiting = resolveWaitingDaysForZone(
                ((Number) row.get("default_phi_days")).intValue(),
                row.get("default_rei_hours") == null ? null : ((Number) row.get("default_rei_hours")).intValue(),
                parseOverrides((String) row.get("overrides_json")),
                Boolean.TRUE.equals(row.get("is_placeholder")),
                farmId, zoneId, appliedDate);
        return new ProductVersionResolution(
                (UUID) row.get("version_id"),
                (String) row.get("product_name"),
                (String) row.get("active_ingredient"),
                waiting);
    }

    /**
     * Resolves a product version for treatment recording inside {@code farmId}.
     * Enforces tenant isolation: private org versions belonging to another organization are rejected.
     */
    public WaitingDaysResolution resolveVersionForTreatment(UUID farmId, UUID versionId, UUID zoneId, LocalDate appliedDate) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select v.default_phi_days, v.default_rei_hours, v.crop_phi_overrides::text as overrides_json,"
                        + " v.is_placeholder, v.organization_id as version_org_id,"
                        + " p.organization_id as product_org_id, f.organization_id as farm_org_id"
                        + " from crop_protection_product_versions v"
                        + " join crop_protection_products p on p.id = v.product_id"
                        + " join farms f on f.id = ?"
                        + " where v.id = ?",
                farmId, versionId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown crop-protection product version");
        }
        Map<String, Object> row = rows.get(0);
        UUID farmOrgId = (UUID) row.get("farm_org_id");
        UUID versionOrgId = (UUID) row.get("version_org_id");
        UUID productOrgId = (UUID) row.get("product_org_id");
        if ((versionOrgId != null && !farmOrgId.equals(versionOrgId))
                || (productOrgId != null && !farmOrgId.equals(productOrgId))) {
            throw new AccessDeniedException("access denied");
        }
        return resolveWaitingDaysForZone(
                ((Number) row.get("default_phi_days")).intValue(),
                row.get("default_rei_hours") == null ? null : ((Number) row.get("default_rei_hours")).intValue(),
                parseOverrides((String) row.get("overrides_json")),
                Boolean.TRUE.equals(row.get("is_placeholder")),
                farmId, zoneId, appliedDate);
    }

    private WaitingDaysResolution resolveWaitingDaysForZone(
            int defaultPhiDays, Integer defaultReiHours, Map<String, Integer> overrides,
            boolean isPlaceholder, UUID farmId, UUID zoneId, LocalDate appliedDate) {
        List<String> codes = activeCropCodesForZone(farmId, zoneId, appliedDate);
        if (codes.isEmpty()) {
            return resolveWaitingDays(defaultPhiDays, defaultReiHours, overrides, isPlaceholder, null);
        }
        WaitingDaysResolution strictest = null;
        for (String code : codes) {
            WaitingDaysResolution candidate = resolveWaitingDays(
                    defaultPhiDays, defaultReiHours, overrides, isPlaceholder, code);
            if (strictest == null
                    || candidate.phiDays() > strictest.phiDays()
                    || (candidate.phiDays() == strictest.phiDays()
                        && candidate.matchedCropOverride() && !strictest.matchedCropOverride())) {
                strictest = candidate;
            }
        }
        return strictest;
    }

    private List<String> activeCropCodesForZone(UUID farmId, UUID zoneId, LocalDate appliedDate) {
        return jdbc.queryForList(
                "select distinct cp.code from batches b"
                        + " join crop_profile_versions cpv on cpv.id = b.crop_profile_version_id"
                        + " join crop_profiles cp on cp.id = cpv.crop_profile_id"
                        + " where b.farm_id = ? and b.zone_id = ? and b.status in ('active', 'closed')"
                        + " and b.start_date <= ? and (b.end_date is null or b.end_date > ?)",
                String.class, farmId, zoneId, Date.valueOf(appliedDate), Date.valueOf(appliedDate));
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

    private Map<String, Integer> normalizeOverrides(Map<String, Integer> raw) {
        if (raw == null || raw.isEmpty()) return Map.of();
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : raw.entrySet()) {
            if (e.getKey() == null || e.getKey().isBlank() || e.getValue() == null) continue;
            if (e.getValue() < 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "cropPhiOverrides values must be >= 0");
            }
            out.put(e.getKey().trim().toUpperCase(Locale.ROOT), e.getValue());
        }
        return out;
    }

    private Map<String, Integer> parseOverrides(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            Map<String, Integer> parsed = objectMapper.readValue(json, OVERRIDE_MAP);
            return parsed == null ? Map.of() : parsed;
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String writeOverrides(Map<String, Integer> map) {
        try {
            return objectMapper.writeValueAsString(map == null ? Map.of() : map);
        } catch (Exception e) {
            throw new IllegalArgumentException("invalid cropPhiOverrides", e);
        }
    }

    private static OffsetDateTime toOffsetDateTime(Object value) {
        if (value == null) return null;
        if (value instanceof OffsetDateTime odt) return odt;
        if (value instanceof Timestamp ts) return ts.toInstant().atOffset(ZoneOffset.UTC);
        return null;
    }

    private record RawRow(
            UUID productId,
            UUID versionId,
            String code,
            String name,
            String activeIngredient,
            String category,
            String modeOfActionGroup,
            UUID productOrgId,
            UUID versionOrgId,
            int versionNo,
            LocalDate effectiveFrom,
            int defaultPhiDays,
            Integer defaultReiHours,
            Map<String, Integer> cropPhiOverrides,
            boolean isPlaceholder,
            String notes,
            OffsetDateTime createdAt
    ) {
    }
}
