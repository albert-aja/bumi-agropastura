package com.bumi.agropastura.horticulture;

import com.bumi.agropastura.horticulture.HorticultureDtos.*;
import com.bumi.agropastura.service.ConflictException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Manages growing medium profiles/versions, short garden and hydroponic crop cycles, and
 * append-only nutrient/reservoir readings with advisory target-range flags.
 */
@Service
@RequiredArgsConstructor
public class HorticultureService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public List<GrowingMediumDto> listMedia(UUID organizationId) {
        return jdbc.query("""
                select p.id as profile_id, v.id as version_id, p.organization_id, p.code, p.name,
                       p.medium_kind, v.version, v.params::text as params_text, v.notes
                  from growing_medium_profiles p
                  join lateral (
                      select id, version, params, notes
                        from growing_medium_profile_versions v2
                       where v2.growing_medium_profile_id = p.id
                       order by v2.version desc
                       limit 1
                  ) v on true
                 where p.organization_id is null or p.organization_id = ?
                 order by (p.organization_id is null) desc, p.code
                """, (rs, i) -> {
            Map<String, Object> params = parseParams(rs.getString("params_text"));
            return new GrowingMediumDto(
                    rs.getObject("profile_id", UUID.class),
                    rs.getObject("version_id", UUID.class),
                    rs.getObject("organization_id", UUID.class),
                    rs.getString("code"),
                    rs.getString("name"),
                    rs.getString("medium_kind"),
                    rs.getInt("version"),
                    num(params, "targetEcMin"),
                    num(params, "targetEcMax"),
                    num(params, "targetPhMin"),
                    num(params, "targetPhMax"),
                    num(params, "targetTempMinC"),
                    num(params, "targetTempMaxC"),
                    rs.getString("notes"));
        }, organizationId);
    }

    @Transactional
    public GrowingMediumDto createMedium(UUID organizationId, MediumCreateRequest req) {
        validateRange(req.targetEcMin(), req.targetEcMax(), "targetEcMax must be >= targetEcMin");
        validateRange(req.targetPhMin(), req.targetPhMax(), "targetPhMax must be >= targetPhMin");
        validateRange(req.targetTempMinC(), req.targetTempMaxC(), "targetTempMaxC must be >= targetTempMinC");
        String code = req.code().trim();
        UUID profileId;
        try {
            profileId = jdbc.queryForObject(
                    "insert into growing_medium_profiles (organization_id, code, name, medium_kind)"
                            + " values (?, ?, ?, ?) returning id",
                    UUID.class, organizationId, code, req.name().trim(), req.mediumKind());
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("growing medium code already exists: " + code);
        }
        Map<String, Object> params = new LinkedHashMap<>();
        if (req.targetEcMin() != null) params.put("targetEcMin", req.targetEcMin());
        if (req.targetEcMax() != null) params.put("targetEcMax", req.targetEcMax());
        if (req.targetPhMin() != null) params.put("targetPhMin", req.targetPhMin());
        if (req.targetPhMax() != null) params.put("targetPhMax", req.targetPhMax());
        if (req.targetTempMinC() != null) params.put("targetTempMinC", req.targetTempMinC());
        if (req.targetTempMaxC() != null) params.put("targetTempMaxC", req.targetTempMaxC());
        String paramsJson = writeJson(params);
        UUID versionId = jdbc.queryForObject(
                "insert into growing_medium_profile_versions (growing_medium_profile_id, version, params, notes)"
                        + " values (?, 1, ?::jsonb, ?) returning id",
                UUID.class, profileId, paramsJson, blankToNull(req.notes()));
        return listMedia(organizationId).stream()
                .filter(m -> versionId.equals(m.versionId())).findFirst().orElseThrow();
    }

    public List<HortCycleDto> listCycles(UUID farmId, UUID zoneId, String status) {
        StringBuilder sql = new StringBuilder("""
                select c.id, c.farm_id, c.zone_id, z.code as zone_code, z.name as zone_name,
                       c.cycle_code, c.crop_name, c.variety, c.system_kind,
                       c.growing_medium_version_id, mp.name as medium_name, c.medium_label,
                       c.sown_on, c.transplanted_on, c.expected_harvest_on, c.harvested_on,
                       c.plant_count, c.target_ec_min, c.target_ec_max, c.target_ph_min, c.target_ph_max,
                       c.status, c.yield_kg, c.notes,
                       lr.ec_ms_cm as latest_ec, lr.ph as latest_ph, lr.observed_at as latest_at
                  from hort_cycles c
                  join zones z on z.id = c.zone_id and z.farm_id = c.farm_id
                  left join growing_medium_profile_versions mv on mv.id = c.growing_medium_version_id
                  left join growing_medium_profiles mp on mp.id = mv.growing_medium_profile_id
                  left join lateral (
                      select ec_ms_cm, ph, observed_at
                        from current_hort_nutrient_readings r
                       where r.farm_id = c.farm_id and r.cycle_id = c.id
                       order by r.observed_at desc, r.created_at desc
                       limit 1
                  ) lr on true
                 where c.farm_id = ?
                """);
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        if (zoneId != null) { sql.append(" and c.zone_id = ?"); args.add(zoneId); }
        if (status != null && !status.isBlank()) { sql.append(" and c.status = ?"); args.add(status.trim()); }
        sql.append(" order by c.sown_on desc, c.cycle_code");

        List<String> tzRows = jdbc.queryForList("select timezone from farms where id = ?", String.class, farmId);
        String tz = (!tzRows.isEmpty() && tzRows.get(0) != null && !tzRows.get(0).isBlank())
                ? tzRows.get(0).trim()
                : "Asia/Jakarta";
        LocalDate today = LocalDate.now(java.time.ZoneId.of(tz));
        return jdbc.query(sql.toString(), (rs, i) -> {
            LocalDate sown = rs.getObject("sown_on", LocalDate.class);
            LocalDate harvested = rs.getObject("harvested_on", LocalDate.class);
            LocalDate end = harvested != null ? harvested : today;
            long days = Math.max(0L, ChronoUnit.DAYS.between(sown, end));
            BigDecimal ecMin = rs.getBigDecimal("target_ec_min");
            BigDecimal ecMax = rs.getBigDecimal("target_ec_max");
            BigDecimal phMin = rs.getBigDecimal("target_ph_min");
            BigDecimal phMax = rs.getBigDecimal("target_ph_max");
            BigDecimal latestEc = rs.getBigDecimal("latest_ec");
            BigDecimal latestPh = rs.getBigDecimal("latest_ph");
            boolean oor = isOutOfRange(latestEc, ecMin, ecMax) || isOutOfRange(latestPh, phMin, phMax);
            Timestamp latestTs = rs.getTimestamp("latest_at");
            return new HortCycleDto(
                    rs.getObject("id", UUID.class),
                    rs.getObject("farm_id", UUID.class),
                    rs.getObject("zone_id", UUID.class),
                    rs.getString("zone_code"),
                    rs.getString("zone_name"),
                    rs.getString("cycle_code"),
                    rs.getString("crop_name"),
                    rs.getString("variety"),
                    rs.getString("system_kind"),
                    rs.getObject("growing_medium_version_id", UUID.class),
                    rs.getString("medium_name"),
                    rs.getString("medium_label"),
                    sown,
                    rs.getObject("transplanted_on", LocalDate.class),
                    rs.getObject("expected_harvest_on", LocalDate.class),
                    harvested,
                    rs.getObject("plant_count", Integer.class),
                    ecMin, ecMax, phMin, phMax,
                    rs.getString("status"),
                    rs.getBigDecimal("yield_kg"),
                    rs.getString("notes"),
                    days,
                    latestEc,
                    latestPh,
                    latestTs == null ? null : latestTs.toInstant().atOffset(ZoneOffset.UTC),
                    oor);
        }, args.toArray());
    }

    @Transactional
    public HortCycleDto createCycle(UUID farmId, UUID organizationId, CycleCreateRequest req, UUID userId) {
        requireZoneInFarm(farmId, req.zoneId());
        if (req.expectedHarvestOn() != null && req.expectedHarvestOn().isBefore(req.sownOn())) {
            throw new IllegalArgumentException("expectedHarvestOn must not be before sownOn");
        }
        BigDecimal ecMin = req.targetEcMin();
        BigDecimal ecMax = req.targetEcMax();
        BigDecimal phMin = req.targetPhMin();
        BigDecimal phMax = req.targetPhMax();

        if (req.growingMediumVersionId() != null) {
            List<String> paramRows = jdbc.query("""
                    select v.params::text
                      from growing_medium_profile_versions v
                      join growing_medium_profiles p on p.id = v.growing_medium_profile_id
                     where v.id = ? and (p.organization_id is null or p.organization_id = ?)
                    """, (rs, i) -> rs.getString(1), req.growingMediumVersionId(), organizationId);
            if (paramRows.isEmpty()) {
                throw new IllegalArgumentException("growingMediumVersionId not found for organization");
            }
            Map<String, Object> defaults = parseParams(paramRows.get(0));
            if (ecMin == null) ecMin = num(defaults, "targetEcMin");
            if (ecMax == null) ecMax = num(defaults, "targetEcMax");
            if (phMin == null) phMin = num(defaults, "targetPhMin");
            if (phMax == null) phMax = num(defaults, "targetPhMax");
        }

        validateRange(ecMin, ecMax, "targetEcMax must be >= targetEcMin");
        validateRange(phMin, phMax, "targetPhMax must be >= targetPhMin");
        String status = blankToNull(req.status()) == null ? "active" : req.status().trim();
        UUID id;
        try {
            id = jdbc.queryForObject("""
                    insert into hort_cycles (
                        farm_id, zone_id, cycle_code, crop_name, variety, system_kind,
                        growing_medium_version_id, medium_label, sown_on, transplanted_on,
                        expected_harvest_on, plant_count, target_ec_min, target_ec_max,
                        target_ph_min, target_ph_max, status, notes, created_by)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    returning id
                    """, UUID.class,
                    farmId, req.zoneId(), req.cycleCode().trim(), req.cropName().trim(), blankToNull(req.variety()),
                    req.systemKind(), req.growingMediumVersionId(), blankToNull(req.mediumLabel()),
                    Date.valueOf(req.sownOn()), req.transplantedOn() == null ? null : Date.valueOf(req.transplantedOn()),
                    req.expectedHarvestOn() == null ? null : Date.valueOf(req.expectedHarvestOn()),
                    req.plantCount(), ecMin, ecMax, phMin, phMax, status, blankToNull(req.notes()), userId);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("cycle code already exists or invalid reference");
        }
        return findCycle(farmId, id);
    }

    @Transactional
    public HortCycleDto updateCycle(UUID farmId, UUID cycleId, CycleUpdateRequest req) {
        LocalDate sownOn = jdbc.query("select sown_on from hort_cycles where farm_id = ? and id = ?",
                (rs, i) -> rs.getObject("sown_on", LocalDate.class), farmId, cycleId)
                .stream().findFirst().orElseThrow(() -> new IllegalArgumentException("cycle not found"));
        if (req.expectedHarvestOn() != null && req.expectedHarvestOn().isBefore(sownOn)) {
            throw new IllegalArgumentException("expectedHarvestOn must not be before sownOn");
        }
        if (req.harvestedOn() != null && req.harvestedOn().isBefore(sownOn)) {
            throw new IllegalArgumentException("harvestedOn must not be before sownOn");
        }
        List<String> sets = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        if (req.status() != null) { sets.add("status = ?"); args.add(req.status().trim()); }
        if (req.transplantedOn() != null) { sets.add("transplanted_on = ?"); args.add(Date.valueOf(req.transplantedOn())); }
        if (req.expectedHarvestOn() != null) { sets.add("expected_harvest_on = ?"); args.add(Date.valueOf(req.expectedHarvestOn())); }
        if (req.harvestedOn() != null) { sets.add("harvested_on = ?"); args.add(Date.valueOf(req.harvestedOn())); }
        if (req.plantCount() != null) { sets.add("plant_count = ?"); args.add(req.plantCount()); }
        if (req.yieldKg() != null) { sets.add("yield_kg = ?"); args.add(req.yieldKg()); }
        if (req.notes() != null) { sets.add("notes = ?"); args.add(blankToNull(req.notes())); }
        if (!sets.isEmpty()) {
            sets.add("updated_at = now()");
            args.add(farmId);
            args.add(cycleId);
            jdbc.update("update hort_cycles set " + String.join(", ", sets) + " where farm_id = ? and id = ?",
                    args.toArray());
        }
        return findCycle(farmId, cycleId);
    }

    public List<NutrientReadingDto> listReadings(UUID farmId, UUID zoneId, UUID cycleId, LocalDate from, LocalDate to) {
        StringBuilder sql = new StringBuilder("""
                select r.id, r.farm_id, r.zone_id, z.code as zone_code, r.cycle_id, c.cycle_code,
                       r.observed_at, r.ec_ms_cm, r.ph, r.water_temp_c, r.do_mg_l,
                       r.reservoir_action, r.solution_volume_l, r.note, r.corrects_id, r.voided,
                       c.target_ec_min, c.target_ec_max, c.target_ph_min, c.target_ph_max
                  from current_hort_nutrient_readings r
                  join zones z on z.id = r.zone_id and z.farm_id = r.farm_id
                  left join hort_cycles c on c.id = r.cycle_id and c.farm_id = r.farm_id
                 where r.farm_id = ?
                """);
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        if (zoneId != null) { sql.append(" and r.zone_id = ?"); args.add(zoneId); }
        if (cycleId != null) { sql.append(" and r.cycle_id = ?"); args.add(cycleId); }
        if (from != null) { sql.append(" and r.observed_at >= ?"); args.add(Timestamp.from(from.atStartOfDay().toInstant(ZoneOffset.UTC))); }
        if (to != null) { sql.append(" and r.observed_at < ?"); args.add(Timestamp.from(to.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC))); }
        sql.append(" order by r.observed_at desc, r.created_at desc limit 500");

        return jdbc.query(sql.toString(), (rs, i) -> {
            BigDecimal ec = rs.getBigDecimal("ec_ms_cm");
            BigDecimal ph = rs.getBigDecimal("ph");
            return new NutrientReadingDto(
                    rs.getObject("id", UUID.class),
                    rs.getObject("farm_id", UUID.class),
                    rs.getObject("zone_id", UUID.class),
                    rs.getString("zone_code"),
                    rs.getObject("cycle_id", UUID.class),
                    rs.getString("cycle_code"),
                    rs.getTimestamp("observed_at").toInstant().atOffset(ZoneOffset.UTC),
                    ec, ph,
                    rs.getBigDecimal("water_temp_c"),
                    rs.getBigDecimal("do_mg_l"),
                    rs.getString("reservoir_action"),
                    rs.getBigDecimal("solution_volume_l"),
                    rs.getString("note"),
                    rs.getObject("corrects_id", UUID.class),
                    rs.getBoolean("voided"),
                    isOutOfRange(ec, rs.getBigDecimal("target_ec_min"), rs.getBigDecimal("target_ec_max")),
                    isOutOfRange(ph, rs.getBigDecimal("target_ph_min"), rs.getBigDecimal("target_ph_max")));
        }, args.toArray());
    }

    @Transactional
    public NutrientReadingDto recordReading(UUID farmId, NutrientReadingRequest req, UUID userId) {
        requireZoneInFarm(farmId, req.zoneId());
        if (req.cycleId() != null) {
            List<UUID> cycleZones = jdbc.query(
                    "select zone_id from hort_cycles where farm_id = ? and id = ?",
                    (rs, i) -> rs.getObject("zone_id", UUID.class), farmId, req.cycleId());
            if (cycleZones.isEmpty()) throw new IllegalArgumentException("cycle not found in farm");
            if (!cycleZones.get(0).equals(req.zoneId())) {
                throw new IllegalArgumentException("cycle does not belong to zone");
            }
        }
        if (req.correctsId() != null) {
            Integer exists = jdbc.queryForObject(
                    "select count(*) from hort_nutrient_readings where farm_id = ? and id = ?",
                    Integer.class, farmId, req.correctsId());
            if (exists == null || exists == 0) {
                throw new IllegalArgumentException("correctsId not found in farm");
            }
        }
        boolean voided = Boolean.TRUE.equals(req.voided());
        String action = blankToNull(req.reservoirAction()) == null ? "reading" : req.reservoirAction().trim();
        boolean hasMetric = req.ecMsCm() != null || req.ph() != null || req.waterTempC() != null || req.doMgL() != null;
        if (!voided && !hasMetric && "reading".equals(action)) {
            throw new IllegalArgumentException("provide at least one reading value or reservoir action");
        }
        UUID id = req.id() != null ? req.id() : UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into hort_nutrient_readings (
                        id, farm_id, zone_id, cycle_id, observed_at, ec_ms_cm, ph,
                        water_temp_c, do_mg_l, reservoir_action, solution_volume_l,
                        note, recorded_by, corrects_id, voided)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, farmId, req.zoneId(), req.cycleId(), Timestamp.from(req.observedAt().toInstant()),
                    req.ecMsCm(), req.ph(), req.waterTempC(), req.doMgL(), action, req.solutionVolumeL(),
                    blankToNull(req.note()), userId, req.correctsId(), voided);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("reading id or correctsId already used");
        }
        if (voided) {
            return new NutrientReadingDto(id, farmId, req.zoneId(), null, req.cycleId(), null,
                    req.observedAt(), req.ecMsCm(), req.ph(), req.waterTempC(), req.doMgL(),
                    action, req.solutionVolumeL(), blankToNull(req.note()), req.correctsId(), true, false, false);
        }
        return listReadings(farmId, req.zoneId(), req.cycleId(), null, null).stream()
                .filter(r -> id.equals(r.id())).findFirst().orElseThrow();
    }

    public HortSummaryDto summary(UUID farmId) {
        Integer activeCycles = jdbc.queryForObject(
                "select count(*) from hort_cycles where farm_id = ? and status in ('planned', 'seeding', 'active', 'harvesting')",
                Integer.class, farmId);
        Integer completedCycles = jdbc.queryForObject(
                "select count(*) from hort_cycles where farm_id = ? and status = 'completed'",
                Integer.class, farmId);
        Integer activePlants = jdbc.queryForObject(
                "select coalesce(sum(plant_count), 0) from hort_cycles where farm_id = ? and status in ('seeding', 'active', 'harvesting')",
                Integer.class, farmId);
        BigDecimal totalYield = jdbc.queryForObject(
                "select coalesce(sum(yield_kg), 0) from hort_cycles where farm_id = ?",
                BigDecimal.class, farmId);
        Timestamp cutoff = Timestamp.from(Instant.now().minus(30, ChronoUnit.DAYS));
        Integer readings30d = jdbc.queryForObject(
                "select count(*) from current_hort_nutrient_readings where farm_id = ? and observed_at >= ?",
                Integer.class, farmId, cutoff);
        Integer outOfRange30d = jdbc.queryForObject("""
                select count(*)
                  from current_hort_nutrient_readings r
                  join hort_cycles c on c.id = r.cycle_id and c.farm_id = r.farm_id
                 where r.farm_id = ? and r.observed_at >= ?
                   and (
                       (r.ec_ms_cm is not null and ((c.target_ec_min is not null and r.ec_ms_cm < c.target_ec_min)
                                                 or (c.target_ec_max is not null and r.ec_ms_cm > c.target_ec_max)))
                    or (r.ph is not null and ((c.target_ph_min is not null and r.ph < c.target_ph_min)
                                           or (c.target_ph_max is not null and r.ph > c.target_ph_max)))
                   )
                """, Integer.class, farmId, cutoff);
        return new HortSummaryDto(
                activeCycles == null ? 0 : activeCycles,
                completedCycles == null ? 0 : completedCycles,
                activePlants == null ? 0 : activePlants,
                readings30d == null ? 0 : readings30d,
                outOfRange30d == null ? 0 : outOfRange30d,
                totalYield == null ? BigDecimal.ZERO : totalYield);
    }

    private HortCycleDto findCycle(UUID farmId, UUID cycleId) {
        return listCycles(farmId, null, null).stream()
                .filter(c -> cycleId.equals(c.id())).findFirst().orElseThrow();
    }

    private void requireZoneInFarm(UUID farmId, UUID zoneId) {
        Integer n = jdbc.queryForObject("select count(*) from zones where farm_id = ? and id = ?",
                Integer.class, farmId, zoneId);
        if (n == null || n == 0) throw new IllegalArgumentException("zone not found in farm");
    }

    private static boolean isOutOfRange(BigDecimal value, BigDecimal min, BigDecimal max) {
        if (value == null) return false;
        if (min != null && value.compareTo(min) < 0) return true;
        return max != null && value.compareTo(max) > 0;
    }

    private static void validateRange(BigDecimal min, BigDecimal max, String message) {
        if (min != null && max != null && max.compareTo(min) < 0) {
            throw new IllegalArgumentException(message);
        }
    }

    private Map<String, Object> parseParams(String raw) {
        try {
            return raw == null ? Map.of() : json.readValue(raw, new TypeReference<Map<String, Object>>() {});
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("invalid growing medium params json", e);
        }
    }

    private String writeJson(Map<String, Object> map) {
        try {
            return json.writeValueAsString(map);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("failed to serialize growing medium params", e);
        }
    }

    private static BigDecimal num(Map<String, Object> map, String key) {
        Object v = map.get(key);
        if (v instanceof BigDecimal bd) return bd;
        if (v instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        return null;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
