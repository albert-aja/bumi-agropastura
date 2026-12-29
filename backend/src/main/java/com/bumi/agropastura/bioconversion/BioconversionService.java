package com.bumi.agropastura.bioconversion;

import com.bumi.agropastura.bioconversion.BioconversionDtos.*;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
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

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Service for Phase 3 bioconversion substrate profiles (BSF maggot + frass, Jamur Tiram / Merang)
 * and farm-scoped waste-to-protein / mushroom substrate lots.
 * Advisory/record-keeping only: zero actuator control, zero payment execution.
 * Strictly append-only on *_profile_versions and bioconversion_lot_outputs.
 */
@Service
@RequiredArgsConstructor
public class BioconversionService {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final FarmAccessGuard guard;
    private final ObjectMapper objectMapper;

    public List<BioconversionProfileDto> listProfiles(UUID userId, UUID orgId) {
        requireOrgRole(userId, orgId, Role.FIELD_OPERATOR);
        List<BioconversionProfileDto> rows = jdbc.query("""
                select p.id, p.organization_id, p.code, p.name, p.substrate_kind,
                       p.primary_outputs, p.is_active, p.created_at,
                       lv.id as latest_version_id, lv.version as latest_version_no,
                       coalesce(lv.is_placeholder, true) as is_placeholder,
                       lv.notes
                  from bioconversion_substrate_profiles p
                  left join lateral (
                      select v.id, v.version, v.is_placeholder, v.notes
                        from bioconversion_substrate_profile_versions v
                       where v.bioconversion_substrate_profile_id = p.id
                       order by v.version desc
                       limit 1
                  ) lv on true
                 where p.organization_id is null or p.organization_id = ?
                 order by p.code, (case when p.organization_id is not null then 0 else 1 end)
                """, (rs, i) -> {
            boolean isOrg = rs.getObject("organization_id") != null;
            return new BioconversionProfileDto(
                    rs.getObject("id", UUID.class),
                    isOrg ? "org" : "global",
                    rs.getString("code"),
                    rs.getString("name"),
                    rs.getString("substrate_kind"),
                    toStringList(rs.getArray("primary_outputs")),
                    rs.getBoolean("is_active"),
                    rs.getObject("latest_version_id", UUID.class),
                    (Integer) rs.getObject("latest_version_no"),
                    rs.getBoolean("is_placeholder"),
                    rs.getString("notes"),
                    toOffsetDateTime(rs.getTimestamp("created_at")),
                    false
            );
        }, orgId);

        Set<String> orgCodes = new HashSet<>();
        for (BioconversionProfileDto r : rows) {
            if ("org".equals(r.source())) orgCodes.add(r.code());
        }
        return rows.stream()
                .map(r -> new BioconversionProfileDto(
                        r.profileId(), r.source(), r.code(), r.name(), r.substrateKind(),
                        r.primaryOutputs(), r.isActive(), r.latestVersionId(), r.latestVersionNo(),
                        r.isPlaceholder(), r.notes(), r.createdAt(),
                        "global".equals(r.source()) && orgCodes.contains(r.code())))
                .toList();
    }

    public List<BioconversionProfileVersionDto> listVersions(UUID userId, UUID orgId, UUID profileId) {
        requireOrgRole(userId, orgId, Role.FIELD_OPERATOR);
        Integer visible = jdbc.queryForObject("""
                select count(*) from bioconversion_substrate_profiles
                 where id = ? and (organization_id is null or organization_id = ?)
                """, Integer.class, profileId, orgId);
        if (visible == null || visible == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Bioconversion profile not found");
        }
        return jdbc.query("""
                select id, bioconversion_substrate_profile_id, version, effective_from,
                       feedstock_examples, cycle_days_min, cycle_days_max,
                       expected_temp_min_c, expected_temp_max_c,
                       expected_rh_min_pct, expected_rh_max_pct,
                       expected_yield_pct, params::text as params_text,
                       notes, is_placeholder, created_at
                  from bioconversion_substrate_profile_versions
                 where bioconversion_substrate_profile_id = ?
                 order by version desc
                """, this::mapVersion, profileId);
    }

    @Transactional
    public BioconversionProfileDto createOrgProfile(UUID userId, UUID orgId, CreateBioconversionProfileRequest req) {
        requireOrgRole(userId, orgId, Role.MANAGER);
        String code = req.code().trim().toUpperCase(Locale.ROOT);
        List<String> outputs = req.primaryOutputs() == null ? List.of() : req.primaryOutputs();
        UUID profileId;
        try {
            profileId = jdbc.queryForObject("""
                    insert into bioconversion_substrate_profiles
                        (organization_id, code, name, substrate_kind, primary_outputs)
                    values (?, ?, ?, ?, ?::text[])
                    returning id
                    """, UUID.class, orgId, code, req.name().trim(), req.substrateKind(),
                    outputs.toArray(String[]::new));
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Profile code already exists in organization");
        }
        String notes = (req.notes() == null || req.notes().isBlank()) ? null : req.notes().trim();
        UUID versionId = jdbc.queryForObject("""
                insert into bioconversion_substrate_profile_versions
                    (bioconversion_substrate_profile_id, version, effective_from, params, notes)
                values (?, 1, current_date, '{}'::jsonb, ?)
                returning id
                """, UUID.class, profileId, notes);
        return listProfiles(userId, orgId).stream()
                .filter(p -> Objects.equals(p.profileId(), profileId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                        "Created profile not readable: " + versionId));
    }

    @Transactional
    public BioconversionProfileVersionDto publishVersion(UUID userId, UUID orgId, UUID profileId,
                                                         PublishBioconversionVersionRequest req) {
        requireOrgRole(userId, orgId, Role.MANAGER);
        Integer owned = jdbc.queryForObject("""
                select count(*) from bioconversion_substrate_profiles
                 where id = ? and organization_id = ?
                """, Integer.class, profileId, orgId);
        if (owned == null || owned == 0) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Only organization-owned bioconversion profiles can receive new versions");
        }
        validateRanges(req);
        Integer nextVer = jdbc.queryForObject("""
                select coalesce(max(version), 0) + 1
                  from bioconversion_substrate_profile_versions
                 where bioconversion_substrate_profile_id = ?
                """, Integer.class, profileId);
        String paramsJson = writeJson(req.params() == null ? Map.of() : req.params());
        String[] feedstocks = req.feedstockExamples() == null
                ? null
                : req.feedstockExamples().toArray(String[]::new);
        LocalDate effectiveFrom = req.effectiveFrom() == null ? LocalDate.now(ZoneOffset.UTC) : req.effectiveFrom();
        String notes = (req.notes() == null || req.notes().isBlank()) ? null : req.notes().trim();

        return jdbc.queryForObject("""
                insert into bioconversion_substrate_profile_versions (
                    bioconversion_substrate_profile_id, version, effective_from,
                    feedstock_examples, cycle_days_min, cycle_days_max,
                    expected_temp_min_c, expected_temp_max_c,
                    expected_rh_min_pct, expected_rh_max_pct,
                    expected_yield_pct, params, notes
                ) values (?, ?, ?, ?::text[], ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?)
                returning id, bioconversion_substrate_profile_id, version, effective_from,
                          feedstock_examples, cycle_days_min, cycle_days_max,
                          expected_temp_min_c, expected_temp_max_c,
                          expected_rh_min_pct, expected_rh_max_pct,
                          expected_yield_pct, params::text as params_text,
                          notes, is_placeholder, created_at
                """, this::mapVersion,
                profileId, nextVer, Date.valueOf(effectiveFrom),
                feedstocks, req.cycleDaysMin(), req.cycleDaysMax(),
                req.expectedTempMinC(), req.expectedTempMaxC(),
                req.expectedRhMinPct(), req.expectedRhMaxPct(),
                req.expectedYieldPct(), paramsJson, notes);
    }

    public List<BioconversionLotDto> listLots(UUID userId, UUID farmId, String status) {
        guard.require(userId, farmId, Role.FIELD_OPERATOR);
        String sql = """
                select l.id, l.farm_id, l.lot_code, l.bioconversion_substrate_profile_ver_id,
                       p.code as profile_code, p.name as profile_name, p.substrate_kind,
                       l.started_on, l.expected_harvest_on, l.closed_on,
                       l.feedstock_source, l.feedstock_kg, l.substrate_units,
                       l.status, l.notes, l.created_at
                  from bioconversion_lots l
                  join bioconversion_substrate_profile_versions v on v.id = l.bioconversion_substrate_profile_ver_id
                  join bioconversion_substrate_profiles p on p.id = v.bioconversion_substrate_profile_id
                 where l.farm_id = ?
                """;
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        if (status != null && !status.isBlank()) {
            sql += " and l.status = ?";
            args.add(status.trim());
        }
        sql += " order by l.started_on desc, l.created_at desc";
        return jdbc.query(sql, this::mapLot, args.toArray());
    }

    @Transactional
    public BioconversionLotDto createLot(UUID userId, UUID farmId, CreateBioconversionLotRequest req) {
        guard.require(userId, farmId, Role.FIELD_OPERATOR);
        if (req.expectedHarvestOn() != null && req.expectedHarvestOn().isBefore(req.startedOn())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "expectedHarvestOn must be on or after startedOn");
        }
        Integer visible = jdbc.queryForObject("""
                select count(*)
                  from bioconversion_substrate_profile_versions v
                  join bioconversion_substrate_profiles p on p.id = v.bioconversion_substrate_profile_id
                  join farms f on f.id = ?
                 where v.id = ?
                   and (p.organization_id is null or p.organization_id = f.organization_id)
                """, Integer.class, farmId, req.profileVersionId());
        if (visible == null || visible == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Profile version not available for this farm");
        }
        UUID lotId;
        try {
            lotId = jdbc.queryForObject("""
                    insert into bioconversion_lots (
                        farm_id, lot_code, bioconversion_substrate_profile_ver_id,
                        started_on, expected_harvest_on, feedstock_source,
                        feedstock_kg, substrate_units, notes, created_by
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    returning id
                    """, UUID.class,
                    farmId, req.lotCode().trim(), req.profileVersionId(),
                    Date.valueOf(req.startedOn()),
                    req.expectedHarvestOn() == null ? null : Date.valueOf(req.expectedHarvestOn()),
                    blankToNull(req.feedstockSource()),
                    req.feedstockKg(), req.substrateUnits(),
                    blankToNull(req.notes()), userId);
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Lot code already exists on this farm");
        }
        return listLots(userId, farmId, null).stream()
                .filter(l -> Objects.equals(l.id(), lotId))
                .findFirst()
                .orElseThrow();
    }

    @Transactional
    public BioconversionLotDto updateLotStatus(UUID userId, UUID farmId, UUID lotId,
                                               UpdateBioconversionLotStatusRequest req) {
        guard.require(userId, farmId, Role.SUPERVISOR);
        int updated = jdbc.update("""
                update bioconversion_lots
                   set status = ?,
                       closed_on = coalesce(?, closed_on),
                       notes = coalesce(?, notes),
                       updated_at = now()
                 where id = ? and farm_id = ?
                """, req.status(),
                req.closedOn() == null ? null : Date.valueOf(req.closedOn()),
                blankToNull(req.notes()),
                lotId, farmId);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Bioconversion lot not found");
        }
        return listLots(userId, farmId, null).stream()
                .filter(l -> Objects.equals(l.id(), lotId))
                .findFirst()
                .orElseThrow();
    }

    public List<BioconversionLotOutputDto> listOutputs(UUID userId, UUID farmId, UUID lotId) {
        guard.require(userId, farmId, Role.FIELD_OPERATOR);
        return jdbc.query("""
                select id, farm_id, lot_id, recorded_on, output_kind,
                       qty_kg, moisture_pct, note, recorded_by, created_at
                  from bioconversion_lot_outputs
                 where farm_id = ? and lot_id = ?
                 order by recorded_on desc, created_at desc
                """, (rs, i) -> new BioconversionLotOutputDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getObject("lot_id", UUID.class),
                rs.getDate("recorded_on").toLocalDate(),
                rs.getString("output_kind"),
                rs.getBigDecimal("qty_kg"),
                rs.getBigDecimal("moisture_pct"),
                rs.getString("note"),
                rs.getObject("recorded_by", UUID.class),
                toOffsetDateTime(rs.getTimestamp("created_at"))
        ), farmId, lotId);
    }

    @Transactional
    public BioconversionLotOutputDto recordOutput(UUID userId, UUID farmId, UUID lotId,
                                                  RecordBioconversionOutputRequest req) {
        guard.require(userId, farmId, Role.FIELD_OPERATOR);
        Integer exists = jdbc.queryForObject(
                "select count(*) from bioconversion_lots where id = ? and farm_id = ?",
                Integer.class, lotId, farmId);
        if (exists == null || exists == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Bioconversion lot not found");
        }
        return jdbc.queryForObject("""
                insert into bioconversion_lot_outputs (
                    farm_id, lot_id, recorded_on, output_kind, qty_kg, moisture_pct, note, recorded_by
                ) values (?, ?, ?, ?, ?, ?, ?, ?)
                returning id, farm_id, lot_id, recorded_on, output_kind,
                          qty_kg, moisture_pct, note, recorded_by, created_at
                """, (rs, i) -> new BioconversionLotOutputDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getObject("lot_id", UUID.class),
                rs.getDate("recorded_on").toLocalDate(),
                rs.getString("output_kind"),
                rs.getBigDecimal("qty_kg"),
                rs.getBigDecimal("moisture_pct"),
                rs.getString("note"),
                rs.getObject("recorded_by", UUID.class),
                toOffsetDateTime(rs.getTimestamp("created_at"))
        ), farmId, lotId, Date.valueOf(req.recordedOn()), req.outputKind(),
                req.qtyKg(), req.moisturePct(), blankToNull(req.note()), userId);
    }

    static void validateRanges(PublishBioconversionVersionRequest req) {
        if (req.cycleDaysMin() != null && req.cycleDaysMax() != null && req.cycleDaysMax() < req.cycleDaysMin()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "cycleDaysMax must be >= cycleDaysMin");
        }
        if (req.expectedTempMinC() != null && req.expectedTempMaxC() != null
                && req.expectedTempMaxC().compareTo(req.expectedTempMinC()) < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "expectedTempMaxC must be >= expectedTempMinC");
        }
        if (req.expectedRhMinPct() != null && req.expectedRhMaxPct() != null
                && req.expectedRhMaxPct().compareTo(req.expectedRhMinPct()) < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "expectedRhMaxPct must be >= expectedRhMinPct");
        }
    }

    private void requireOrgRole(UUID userId, UUID orgId, Role minRole) {
        List<String> roles = jdbc.queryForList(
                "select role from organization_memberships where organization_id = ? and user_id = ?",
                String.class, orgId, userId);
        if (roles.isEmpty()) {
            throw new AccessDeniedException("Not a member of organization");
        }
        Role actual = Role.fromDb(roles.get(0));
        if (!actual.atLeast(minRole)) {
            throw new AccessDeniedException("Requires role " + minRole.db());
        }
    }

    private BioconversionProfileVersionDto mapVersion(ResultSet rs, int rowNum) throws SQLException {
        return new BioconversionProfileVersionDto(
                rs.getObject("id", UUID.class),
                rs.getObject("bioconversion_substrate_profile_id", UUID.class),
                rs.getInt("version"),
                rs.getDate("effective_from").toLocalDate(),
                toStringList(rs.getArray("feedstock_examples")),
                (Integer) rs.getObject("cycle_days_min"),
                (Integer) rs.getObject("cycle_days_max"),
                rs.getBigDecimal("expected_temp_min_c"),
                rs.getBigDecimal("expected_temp_max_c"),
                rs.getBigDecimal("expected_rh_min_pct"),
                rs.getBigDecimal("expected_rh_max_pct"),
                rs.getBigDecimal("expected_yield_pct"),
                readJson(rs.getString("params_text")),
                rs.getString("notes"),
                rs.getBoolean("is_placeholder"),
                toOffsetDateTime(rs.getTimestamp("created_at"))
        );
    }

    private BioconversionLotDto mapLot(ResultSet rs, int rowNum) throws SQLException {
        Date exp = rs.getDate("expected_harvest_on");
        Date closed = rs.getDate("closed_on");
        return new BioconversionLotDto(
                rs.getObject("id", UUID.class),
                rs.getObject("farm_id", UUID.class),
                rs.getString("lot_code"),
                rs.getObject("bioconversion_substrate_profile_ver_id", UUID.class),
                rs.getString("profile_code"),
                rs.getString("profile_name"),
                rs.getString("substrate_kind"),
                rs.getDate("started_on").toLocalDate(),
                exp == null ? null : exp.toLocalDate(),
                closed == null ? null : closed.toLocalDate(),
                rs.getString("feedstock_source"),
                rs.getBigDecimal("feedstock_kg"),
                (Integer) rs.getObject("substrate_units"),
                rs.getString("status"),
                rs.getString("notes"),
                toOffsetDateTime(rs.getTimestamp("created_at"))
        );
    }

    private Map<String, Object> readJson(String raw) {
        if (raw == null || raw.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(raw, MAP_TYPE);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String writeJson(Map<String, Object> value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid params JSON");
        }
    }

    private static List<String> toStringList(Array array) throws SQLException {
        if (array == null) return List.of();
        String[] vals = (String[]) array.getArray();
        return vals == null ? List.of() : List.of(vals);
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    private static OffsetDateTime toOffsetDateTime(Timestamp ts) {
        return ts == null ? null : ts.toInstant().atOffset(ZoneOffset.UTC);
    }
}
