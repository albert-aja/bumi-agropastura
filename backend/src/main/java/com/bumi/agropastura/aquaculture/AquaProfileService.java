package com.bumi.agropastura.aquaculture;

import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaCohortDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.AquaProfileDto;
import com.bumi.agropastura.aquaculture.AquacultureDtos.MoveProfileRequest;
import com.bumi.agropastura.aquaculture.AquacultureDtos.ProfileVersionRequest;
import com.bumi.agropastura.service.ConflictException;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Aquaculture profiles and version moves.
 * Global starter profiles are read-only; organizations copy a profile and add versions to their own copy.
 * Running cohorts stay pinned to their version until a supervisor moves them explicitly.
 */
@Service
@RequiredArgsConstructor
public class AquaProfileService {

    private static final Set<String> MOVABLE_STATUSES = Set.of("planned", "active", "quarantined");

    private static final String PROFILE_SELECT =
            "select p.id, p.organization_id, p.code, p.name, p.commodity_group, p.uses_feed,"
                    + " v.id as version_id, v.version_no, v.effective_from, v.temp_min_c, v.temp_max_c,"
                    + " v.do_min_mg_l, v.ph_min, v.ph_max, v.salinity_min_psu, v.salinity_max_psu,"
                    + " v.nh3_max_mg_l, v.stocking_unit, v.max_stocking_density, v.target_fcr,"
                    + " v.expected_moisture_loss_pct, v.target_harvest_weight_g"
                    + " from aqua_profiles p join aqua_profile_versions v on v.aqua_profile_id = p.id";

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final AquacultureService aquaculture;
    private final WaterLimitAlerts waterLimitAlerts;

    /** Global profiles and the organization's own, each with the version in force today. */
    public List<AquaProfileDto> profiles(UUID farmId) {
        return jdbc.query("select distinct on (p.code, p.organization_id, p.id) p.id,"
                        + " p.organization_id, p.code, p.name, p.commodity_group, p.uses_feed,"
                        + " v.id as version_id, v.version_no, v.effective_from, v.temp_min_c, v.temp_max_c,"
                        + " v.do_min_mg_l, v.ph_min, v.ph_max, v.salinity_min_psu, v.salinity_max_psu,"
                        + " v.nh3_max_mg_l, v.stocking_unit, v.max_stocking_density, v.target_fcr,"
                        + " v.expected_moisture_loss_pct, v.target_harvest_weight_g"
                        + " from farms f join aqua_profiles p on p.organization_id is null"
                        + "   or p.organization_id = f.organization_id"
                        + " join aqua_profile_versions v on v.aqua_profile_id = p.id and v.effective_from <= ?"
                        + " where f.id = ? order by p.code, p.organization_id nulls first, p.id,"
                        + " v.effective_from desc, v.version_no desc",
                (rs, i) -> profile(rs), Date.valueOf(today(farmId)), farmId);
    }

    /** All versions of a profile visible to the farm's organization, newest first. */
    public List<AquaProfileDto> versions(UUID farmId, UUID profileId) {
        UUID orgId = orgId(farmId);
        List<UUID> visible = jdbc.queryForList(
                "select id from aqua_profiles where id = ? and (organization_id is null or organization_id = ?)",
                UUID.class, profileId, orgId);
        if (visible.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        return jdbc.query(PROFILE_SELECT + " where p.id = ? order by v.version_no desc",
                (rs, i) -> profile(rs), profileId);
    }

    /**
     * Copies a profile visible to the organization into an organization-owned profile with version 1
     * containing the source's current values. A second copy for the same code conflicts with 409.
     */
    @Transactional
    public AquaProfileDto copy(UUID farmId, UUID profileId) {
        UUID orgId = orgId(farmId);
        List<AquaProfileDto> source = jdbc.query(
                PROFILE_SELECT + " where p.id = ? and (p.organization_id is null or p.organization_id = ?)"
                        + " and v.effective_from <= ? order by v.effective_from desc, v.version_no desc limit 1",
                (rs, i) -> profile(rs), profileId, orgId, Date.valueOf(today(farmId)));
        if (source.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        AquaProfileDto s = source.get(0);
        UUID newProfileId = UUID.randomUUID();
        UUID newVersionId = UUID.randomUUID();
        try {
            jdbc.update("insert into aqua_profiles (id, organization_id, code, name, commodity_group, uses_feed)"
                            + " values (?,?,?,?,?,?)",
                    newProfileId, orgId, s.code(), s.name(), s.commodityGroup(), s.usesFeed());
        } catch (DuplicateKeyException e) {
            throw new ConflictException("organization copy of profile " + s.code() + " already exists");
        }
        jdbc.update("insert into aqua_profile_versions (id, aqua_profile_id, version_no, effective_from,"
                        + " temp_min_c, temp_max_c, do_min_mg_l, ph_min, ph_max, salinity_min_psu,"
                        + " salinity_max_psu, nh3_max_mg_l, stocking_unit, max_stocking_density,"
                        + " target_fcr, expected_moisture_loss_pct, target_harvest_weight_g)"
                        + " values (?,?,1,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                newVersionId, newProfileId, Date.valueOf(today(farmId)),
                s.tempMinC(), s.tempMaxC(), s.doMinMgL(), s.phMin(), s.phMax(),
                s.salinityMinPsu(), s.salinityMaxPsu(), s.nh3MaxMgL(), s.stockingUnit(),
                s.maxStockingDensity(), s.targetFcr(), s.expectedMoistureLossPct(), s.targetHarvestWeightG());
        return versionById(newVersionId);
    }

    /** Adds an immutable version to an organization-owned profile. Global profiles are refused with 403. */
    @Transactional
    public AquaProfileDto addVersion(UUID farmId, UUID profileId, ProfileVersionRequest r) {
        UUID orgId = orgId(farmId);
        List<UUID> owned = jdbc.queryForList(
                "select id from aqua_profiles where id = ? and organization_id = ? for update",
                UUID.class, profileId, orgId);
        if (owned.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        validateLimits(r);
        Integer last = jdbc.queryForObject(
                "select max(version_no) from aqua_profile_versions where aqua_profile_id = ?",
                Integer.class, profileId);
        int nextVersion = last == null ? 1 : last + 1;
        UUID versionId = UUID.randomUUID();
        jdbc.update("insert into aqua_profile_versions (id, aqua_profile_id, version_no, effective_from,"
                        + " temp_min_c, temp_max_c, do_min_mg_l, ph_min, ph_max, salinity_min_psu,"
                        + " salinity_max_psu, nh3_max_mg_l, stocking_unit, max_stocking_density,"
                        + " target_fcr, expected_moisture_loss_pct, target_harvest_weight_g)"
                        + " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                versionId, profileId, nextVersion, Date.valueOf(r.effectiveFrom()),
                r.tempMinC(), r.tempMaxC(), r.doMinMgL(), r.phMin(), r.phMax(),
                r.salinityMinPsu(), r.salinityMaxPsu(), r.nh3MaxMgL(), r.stockingUnit(),
                r.maxStockingDensity(), r.targetFcr(), r.expectedMoistureLossPct(), r.targetHarvestWeightG());
        return versionById(versionId);
    }

    /**
     * Explicitly moves a cohort to another profile version in the same commodity group
     * and records an append-only row in aqua_cohort_profile_changes.
     */
    @Transactional
    public AquaCohortDto moveCohort(UUID farmId, UUID cohortId, MoveProfileRequest r, UUID user) {
        UUID orgId = orgId(farmId);
        List<CohortRef> cohorts = jdbc.query(
                "select c.status, c.aqua_profile_version_id, p.commodity_group"
                        + " from aqua_cohorts c"
                        + " join aqua_profile_versions v on v.id = c.aqua_profile_version_id"
                        + " join aqua_profiles p on p.id = v.aqua_profile_id"
                        + " where c.id = ? and c.farm_id = ? for update of c",
                (rs, i) -> new CohortRef(rs.getString("status"), uuid(rs, "aqua_profile_version_id"),
                        rs.getString("commodity_group")),
                cohortId, farmId);
        if (cohorts.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        CohortRef c = cohorts.get(0);
        if (!MOVABLE_STATUSES.contains(c.status())) {
            throw new ConflictException("cannot change profile version while cohort is " + c.status());
        }

        List<String> targetGroups = jdbc.queryForList(
                "select p.commodity_group from aqua_profile_versions v"
                        + " join aqua_profiles p on p.id = v.aqua_profile_id"
                        + " where v.id = ? and (p.organization_id is null or p.organization_id = ?)",
                String.class, r.profileVersionId(), orgId);
        if (targetGroups.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        if (!targetGroups.get(0).equals(c.commodityGroup())) {
            throw new IllegalArgumentException("cannot move cohort to a different commodity group");
        }
        if (r.profileVersionId().equals(c.versionId())) {
            throw new ConflictException("cohort is already on that profile version");
        }

        jdbc.update("update aqua_cohorts set aqua_profile_version_id = ? where id = ?",
                r.profileVersionId(), cohortId);
        jdbc.update("insert into aqua_cohort_profile_changes (farm_id, cohort_id, from_version_id,"
                        + " to_version_id, reason, changed_by) values (?,?,?,?,?,?)",
                farmId, cohortId, c.versionId(), r.profileVersionId(), r.reason().trim(), user);
        waterLimitAlerts.check(farmId, cohortUnit(cohortId));
        return aquaculture.cohortById(farmId, cohortId);
    }

    private static void validateLimits(ProfileVersionRequest r) {
        checkMinMax(r.tempMinC(), r.tempMaxC(), "tempMinC", "tempMaxC");
        checkMinMax(r.phMin(), r.phMax(), "phMin", "phMax");
        checkMinMax(r.salinityMinPsu(), r.salinityMaxPsu(), "salinityMinPsu", "salinityMaxPsu");
        if (r.maxStockingDensity() != null && r.stockingUnit() == null) {
            throw new IllegalArgumentException("stockingUnit is required when maxStockingDensity is set");
        }
    }

    private static void checkMinMax(BigDecimal min, BigDecimal max, String minName, String maxName) {
        if (min != null && max != null && min.compareTo(max) > 0) {
            throw new IllegalArgumentException(minName + " cannot exceed " + maxName);
        }
    }

    private AquaProfileDto versionById(UUID versionId) {
        return jdbc.queryForObject(PROFILE_SELECT + " where v.id = ?", (rs, i) -> profile(rs), versionId);
    }

    private UUID cohortUnit(UUID cohortId) {
        return jdbc.queryForObject("select water_unit_id from aqua_cohorts where id = ?", UUID.class, cohortId);
    }

    private UUID orgId(UUID farmId) {
        return jdbc.queryForObject("select organization_id from farms where id = ?", UUID.class, farmId);
    }

    private LocalDate today(UUID farmId) {
        String zone = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        return LocalDate.now(clock.withZone(ZoneId.of(zone)));
    }

    private static AquaProfileDto profile(ResultSet rs) throws SQLException {
        return new AquaProfileDto(uuid(rs, "id"), uuid(rs, "organization_id"), rs.getString("code"),
                rs.getString("name"), rs.getString("commodity_group"), rs.getBoolean("uses_feed"),
                uuid(rs, "version_id"), rs.getInt("version_no"), date(rs, "effective_from"),
                rs.getBigDecimal("temp_min_c"), rs.getBigDecimal("temp_max_c"),
                rs.getBigDecimal("do_min_mg_l"), rs.getBigDecimal("ph_min"), rs.getBigDecimal("ph_max"),
                rs.getBigDecimal("salinity_min_psu"), rs.getBigDecimal("salinity_max_psu"),
                rs.getBigDecimal("nh3_max_mg_l"), rs.getString("stocking_unit"),
                rs.getBigDecimal("max_stocking_density"), rs.getBigDecimal("target_fcr"),
                rs.getBigDecimal("expected_moisture_loss_pct"), rs.getBigDecimal("target_harvest_weight_g"));
    }

    private record CohortRef(String status, UUID versionId, String commodityGroup) {}

    private static UUID uuid(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, UUID.class);
    }

    private static LocalDate date(ResultSet rs, String column) throws SQLException {
        Date d = rs.getDate(column);
        return d == null ? null : d.toLocalDate();
    }
}
