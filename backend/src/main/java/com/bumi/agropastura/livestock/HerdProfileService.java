package com.bumi.agropastura.livestock;

import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule;
import com.bumi.agropastura.engine.modules.fauna.FaunaStockingModule;
import com.bumi.agropastura.engine.modules.fauna.FaunaThiModule;
import com.bumi.agropastura.platform.jobs.JobQueue;
import com.bumi.agropastura.platform.jobs.JobRequest;
import com.bumi.agropastura.service.ConflictException;
import com.bumi.agropastura.service.FaunaOccupancy;
import jakarta.validation.constraints.NotNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Array;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Dated append-only species profile assignments per herd (PR 5).
 * Latest effective_from &lt;= day wins, then newest created_at.
 */
@Service
public class HerdProfileService {

    /** usesFeed is null when the profile version leaves it unset; only an explicit false skips feed-driven modules. */
    public record HerdProfile(UUID versionId, String code, String harvestMode, List<String> calcModules,
                              Boolean usesFeed) {
        public HerdProfile(UUID versionId, String code, String harvestMode, List<String> calcModules) {
            this(versionId, code, harvestMode, calcModules, null);
        }
    }

    public record ProfileOptionDto(UUID versionId, String code, String name, String speciesKey,
                                   String purpose, int version, String harvestMode,
                                   Integer gestationDays, Integer oestrousCycleDays,
                                   Integer pointOfLayDays, Integer peakLayDays,
                                   Integer cullingDays, Integer incubationDays,
                                   Integer weaningAgeDays) {
        public ProfileOptionDto(UUID versionId, String code, String name, String speciesKey,
                                String purpose, int version, String harvestMode,
                                Integer gestationDays, Integer oestrousCycleDays,
                                Integer pointOfLayDays, Integer peakLayDays,
                                Integer cullingDays, Integer incubationDays) {
            this(versionId, code, name, speciesKey, purpose, version, harvestMode,
                    gestationDays, oestrousCycleDays, pointOfLayDays, peakLayDays,
                    cullingDays, incubationDays, null);
        }

        public ProfileOptionDto(UUID versionId, String code, String name, String speciesKey,
                                String purpose, int version, String harvestMode,
                                Integer gestationDays, Integer oestrousCycleDays) {
            this(versionId, code, name, speciesKey, purpose, version, harvestMode,
                    gestationDays, oestrousCycleDays, null, null, null, null, null);
        }
    }

    public record HerdProfileAssignmentDto(UUID id, UUID groupId, UUID speciesProfileVersionId,
                                           String code, LocalDate effectiveFrom, OffsetDateTime createdAt) {}

    public record AssignProfileRequest(@NotNull UUID speciesProfileVersionId, @NotNull LocalDate effectiveFrom) {}

    private final JdbcTemplate jdbc;
    private final JobQueue queue;
    private final FaunaOccupancy occupancy;
    private final Clock clock;
    private final int maxCascadeDays;

    public HerdProfileService(JdbcTemplate jdbc, JobQueue queue, FaunaOccupancy occupancy,
                              Clock clock, @Value("${bumi.jobs.max-cascade-days:60}") int maxCascadeDays) {
        this.jdbc = jdbc;
        this.queue = queue;
        this.occupancy = occupancy;
        this.clock = clock;
        this.maxCascadeDays = maxCascadeDays;
    }

    public Optional<HerdProfile> profileOn(UUID farmId, UUID groupId, LocalDate day) {
        List<HerdProfile> rows = jdbc.query("""
                select v.id as version_id, p.code, v.harvest_mode, v.enabled_calc_modules, v.uses_feed
                  from herd_profile_assignments a
                  join species_profile_versions v on v.id = a.species_profile_version_id
                  join species_profiles p on p.id = v.species_profile_id
                 where a.farm_id = ? and a.group_id = ? and a.effective_from <= ?
                 order by a.effective_from desc, a.created_at desc, a.id desc
                 limit 1
                """, (rs, i) -> {
            Array arr = rs.getArray("enabled_calc_modules");
            List<String> mods = null;
            if (arr != null) {
                Object raw = arr.getArray();
                if (raw instanceof String[] s) mods = List.of(s);
            }
            return new HerdProfile(rs.getObject("version_id", UUID.class), rs.getString("code"),
                    rs.getString("harvest_mode"), mods, (Boolean) rs.getObject("uses_feed"));
        }, farmId, groupId, Date.valueOf(day));
        return rows.stream().findFirst();
    }

    public List<ProfileOptionDto> availableProfiles(UUID orgId) {
        return jdbc.query("""
                select distinct on (p.id)
                       v.id as version_id, p.code, p.name, p.species_key, p.purpose, v.version, v.harvest_mode,
                       v.gestation_days, v.oestrous_cycle_days,
                       v.point_of_lay_days, v.peak_lay_days, v.culling_days, v.incubation_days,
                       v.weaning_age_days
                  from species_profiles p
                  join species_profile_versions v on v.species_profile_id = p.id
                 where p.organization_id is null or p.organization_id = ?
                 order by p.id, v.version desc
                """, (rs, i) -> new ProfileOptionDto(
                rs.getObject("version_id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("species_key"),
                rs.getString("purpose"),
                rs.getInt("version"),
                rs.getString("harvest_mode"),
                (Integer) rs.getObject("gestation_days"),
                (Integer) rs.getObject("oestrous_cycle_days"),
                (Integer) rs.getObject("point_of_lay_days"),
                (Integer) rs.getObject("peak_lay_days"),
                (Integer) rs.getObject("culling_days"),
                (Integer) rs.getObject("incubation_days"),
                (Integer) rs.getObject("weaning_age_days")), orgId);
    }

    public List<HerdProfileAssignmentDto> history(UUID farmId, UUID groupId) {
        return jdbc.query("""
                select a.id, a.group_id, a.species_profile_version_id, p.code, a.effective_from, a.created_at
                  from herd_profile_assignments a
                  join species_profile_versions v on v.id = a.species_profile_version_id
                  join species_profiles p on p.id = v.species_profile_id
                 where a.farm_id = ? and a.group_id = ?
                 order by a.effective_from desc, a.created_at desc, a.id desc
                """, (rs, i) -> new HerdProfileAssignmentDto(
                rs.getObject("id", UUID.class),
                rs.getObject("group_id", UUID.class),
                rs.getObject("species_profile_version_id", UUID.class),
                rs.getString("code"),
                rs.getDate("effective_from").toLocalDate(),
                rs.getTimestamp("created_at").toInstant().atOffset(ZoneOffset.UTC)), farmId, groupId);
    }

    @Transactional
    public HerdProfileAssignmentDto assign(UUID farmId, UUID orgId, UUID user, UUID groupId, AssignProfileRequest r) {
        List<Map<String, Object>> groups = jdbc.queryForList(
                "select species from animal_groups where id = ? and farm_id = ?", groupId, farmId);
        if (groups.isEmpty()) {
            throw new AccessDeniedException("access denied");
        }
        String herdSpecies = (String) groups.get(0).get("species");

        List<Map<String, Object>> profs = jdbc.queryForList("""
                select p.organization_id, p.species_key, p.code
                  from species_profile_versions v
                  join species_profiles p on p.id = v.species_profile_id
                 where v.id = ?
                """, r.speciesProfileVersionId());
        if (profs.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "species profile version not found");
        }
        Map<String, Object> prof = profs.get(0);
        UUID profOrg = (UUID) prof.get("organization_id");
        if (profOrg != null && !profOrg.equals(orgId)) {
            throw new AccessDeniedException("access denied");
        }
        if (!herdSpecies.equals(prof.get("species_key"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "species profile does not match herd species: " + herdSpecies);
        }
        if ("pig".equalsIgnoreCase((String) prof.get("species_key"))
                || "PIG".equalsIgnoreCase((String) prof.get("code"))) {
            Map<String, Object> flags = jdbc.queryForMap(
                    "select halal_designated, allow_porcine from farms where id = ?", farmId);
            boolean halal = Boolean.TRUE.equals(flags.get("halal_designated"));
            boolean allowPorcine = Boolean.TRUE.equals(flags.get("allow_porcine"));
            if (halal) {
                throw new ConflictException("HALAL_ESTATE_PORCINE_FORBIDDEN: PIG profile cannot be assigned on a Halal-designated farm");
            }
            if (!allowPorcine) {
                throw new ConflictException("PORCINE_NOT_ALLOWED_ON_FARM: farm must explicitly enable allow_porcine before assigning a PIG profile");
            }
        }

        UUID id = jdbc.queryForObject("""
                insert into herd_profile_assignments (farm_id, group_id, species_profile_version_id, effective_from, created_by)
                values (?, ?, ?, ?, ?)
                returning id
                """, UUID.class, farmId, groupId, r.speciesProfileVersionId(), Date.valueOf(r.effectiveFrom()), user);
        Timestamp createdAt = jdbc.queryForObject(
                "select created_at from herd_profile_assignments where id = ?", Timestamp.class, id);

        enqueueRecalc(farmId, groupId, r.effectiveFrom());

        return new HerdProfileAssignmentDto(id, groupId, r.speciesProfileVersionId(),
                (String) prof.get("code"), r.effectiveFrom(),
                createdAt.toInstant().atOffset(ZoneOffset.UTC));
    }

    private void enqueueRecalc(UUID farmId, UUID groupId, LocalDate from) {
        ZoneId tz = ZoneId.of(jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId));
        LocalDate today = LocalDate.now(clock.withZone(tz));
        if (from.isAfter(today)) return;
        LocalDate last = from.plusDays(maxCascadeDays);
        LocalDate end = last.isBefore(today) ? last : today;
        for (LocalDate d = from; !d.isAfter(end); d = d.plusDays(1)) {
            queue.enqueue(new JobRequest(farmId, FaunaRationModule.KEY, "herd", groupId, d, from, "manual"));
            for (UUID pen : occupancy.pensFrom(farmId, groupId, d)) {
                queue.enqueue(new JobRequest(farmId, FaunaThiModule.KEY, "herd_pen", pen, d, from, "manual"));
                queue.enqueue(new JobRequest(farmId, FaunaStockingModule.KEY, "herd_pen", pen, d, from, "manual"));
            }
        }
    }
}
