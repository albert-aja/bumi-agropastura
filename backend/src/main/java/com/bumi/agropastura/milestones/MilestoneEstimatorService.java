package com.bumi.agropastura.milestones;

import com.bumi.agropastura.engine.modules.aqua.AquaGrowthModule.GrowthConfig;
import com.bumi.agropastura.entity.CalcConfigVersion;
import com.bumi.agropastura.milestones.MilestoneDtos.MilestoneEstimateDto;
import com.bumi.agropastura.platform.ConfigResolver;
import com.bumi.agropastura.service.HerdEventService;
import com.bumi.agropastura.service.ModuleConfigService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Array;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only assembler for forward harvest and milestone date estimates.
 * Bounded set-based SQL (zero N+1 loops), never reads weather_forecasts,
 * never falls back placed_on to created_at, and never guesses global poultry profiles.
 */
@Service
@RequiredArgsConstructor
public class MilestoneEstimatorService {

    private static final String PALM_PLANNER_MODULE = "plantation.harvest_planner";
    private static final String AQUA_GROWTH_MODULE = "aqua.growth";
    private static final int DEFAULT_PALM_ROTATION_DAYS = 10;
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final ConfigResolver configResolver;
    private final ModuleConfigService modules;
    private final ObjectMapper json;

    @Transactional(readOnly = true)
    public List<MilestoneEstimateDto> forAsset(
            UUID farmId, UUID orgId, String assetType, UUID assetId, LocalDate asOf) {
        if (assetType == null || assetId == null || asOf == null) {
            return List.of();
        }
        return switch (assetType) {
            case "block" -> forBlock(farmId, orgId, assetId, asOf);
            case "zone" -> forZone(farmId, assetId, asOf);
            case "herd" -> forHerd(farmId, assetId, asOf);
            case "water_unit" -> forWaterUnit(farmId, orgId, assetId, asOf);
            default -> List.of();
        };
    }

    @Transactional(readOnly = true)
    public List<MilestoneEstimateDto> forFarmForecast(
            UUID farmId, UUID orgId, LocalDate asOf, int horizonDays) {
        List<MilestoneEstimateDto> all = new ArrayList<>();
        if (modules.isEnabled(orgId, "crop_plantation")) {
            all.addAll(farmOilPalmMilestones(farmId, orgId, asOf));
            all.addAll(farmCropGddMilestones(farmId, asOf));
        }
        if (modules.isEnabled(orgId, "livestock")) {
            all.addAll(farmPoultryMilestones(farmId, asOf));
        }
        if (modules.isEnabled(orgId, "aquaculture")) {
            all.addAll(farmAquaMilestones(farmId, orgId, asOf));
        }
        return MilestoneEstimatorMath.filterAndSortForForecast(all, asOf, horizonDays);
    }

    /** Convenience helper for FloraAgronomyService: estimates harvest date for one batch. */
    @Transactional(readOnly = true)
    public MilestoneEstimateDto estimateForBatch(UUID farmId, UUID batchId, LocalDate asOf) {
        List<MilestoneEstimateDto> rows = queryCropGdd(farmId, null, batchId, asOf);
        return rows.isEmpty() ? null : rows.get(0);
    }

    // ------------------------------------------------------------------ Single-asset queries

    private List<MilestoneEstimateDto> forBlock(UUID farmId, UUID orgId, UUID blockId, LocalDate asOf) {
        PalmConfig cfg = resolvePalmConfig(asOf, orgId);
        return jdbc.query(
                "select b.id, b.code, b.name, b.target_rotation_days,"
                        + " (select max(e.harvest_date) from current_palm_harvest_entries e"
                        + "   where e.farm_id = b.farm_id and e.block_id = b.id and e.harvest_date <= ?) as last_date"
                        + " from blocks b"
                        + " where b.farm_id = ? and b.id = ?",
                (rs, i) -> {
                    Integer blockTarget = (Integer) rs.getObject("target_rotation_days");
                    int target = blockTarget != null ? blockTarget : cfg.targetRotationDays();
                    boolean placeholder = blockTarget == null && cfg.isPlaceholder();
                    return MilestoneEstimatorMath.estimateOilPalmNextRound(
                            rs.getObject("id", UUID.class),
                            rs.getString("code"),
                            rs.getString("name"),
                            localDate(rs, "last_date"),
                            target,
                            asOf,
                            placeholder);
                },
                Date.valueOf(asOf), farmId, blockId);
    }

    private List<MilestoneEstimateDto> forZone(UUID farmId, UUID zoneId, LocalDate asOf) {
        return queryCropGdd(farmId, zoneId, null, asOf);
    }

    private List<MilestoneEstimateDto> forHerd(UUID farmId, UUID groupId, LocalDate asOf) {
        List<MilestoneEstimateDto> out = new ArrayList<>();
        jdbc.query(
                "select g.id, g.code, g.name, g.species, g.placed_on, g.placed_age_days, g.hatch_set_on,"
                        + " ap.name as profile_name, ap.purpose,"
                        + " ap.point_of_lay_days, ap.peak_lay_days, ap.culling_days, ap.incubation_days,"
                        + " ap.notes as profile_notes"
                        + " from animal_groups g"
                        + " left join lateral ("
                        + "   select p.name, p.purpose, v.point_of_lay_days, v.peak_lay_days,"
                        + "          v.culling_days, v.incubation_days, v.notes"
                        + "   from herd_profile_assignments a"
                        + "   join species_profile_versions v on v.id = a.species_profile_version_id"
                        + "   join species_profiles p on p.id = v.species_profile_id"
                        + "   where a.farm_id = g.farm_id and a.group_id = g.id and a.effective_from <= ?"
                        + "   order by a.effective_from desc, a.created_at desc, a.id desc"
                        + "   limit 1"
                        + " ) ap on true"
                        + " where g.farm_id = ? and g.id = ? and lower(g.species) = 'poultry'",
                rs -> {
                    out.addAll(MilestoneEstimatorMath.estimatePoultryMilestones(
                            rs.getObject("id", UUID.class),
                            rs.getString("code"),
                            rs.getString("name"),
                            rs.getString("profile_name"),
                            rs.getString("purpose"),
                            localDate(rs, "placed_on"),
                            (Integer) rs.getObject("placed_age_days"),
                            localDate(rs, "hatch_set_on"),
                            (Integer) rs.getObject("point_of_lay_days"),
                            (Integer) rs.getObject("peak_lay_days"),
                            (Integer) rs.getObject("culling_days"),
                            (Integer) rs.getObject("incubation_days"),
                            asOf,
                            isPlaceholderNotes(rs.getString("profile_notes")),
                            true));
                },
                Date.valueOf(asOf), farmId, groupId);
        return out;
    }

    private List<MilestoneEstimateDto> forWaterUnit(UUID farmId, UUID orgId, UUID waterUnitId, LocalDate asOf) {
        AquaCfg cfg = resolveAquaGrowthConfig(asOf, orgId);
        return queryAquaMilestones(farmId, waterUnitId, cfg, asOf);
    }

    // ------------------------------------------------------------------ Farm-wide bounded queries

    private List<MilestoneEstimateDto> farmOilPalmMilestones(UUID farmId, UUID orgId, LocalDate asOf) {
        PalmConfig cfg = resolvePalmConfig(asOf, orgId);
        return jdbc.query(
                "select b.id, b.code, b.name, b.target_rotation_days, lh.last_date"
                        + " from blocks b"
                        + " left join ("
                        + "   select block_id, max(harvest_date) as last_date"
                        + "   from current_palm_harvest_entries"
                        + "   where farm_id = ? and harvest_date <= ?"
                        + "   group by block_id"
                        + " ) lh on lh.block_id = b.id"
                        + " where b.farm_id = ?"
                        + "   and (lh.last_date is not null"
                        + "        or b.target_rotation_days is not null"
                        + "        or exists (select 1 from plantation_stands ps"
                        + "                   where ps.farm_id = b.farm_id and ps.block_id = b.id))"
                        + " order by b.code",
                (rs, i) -> {
                    Integer blockTarget = (Integer) rs.getObject("target_rotation_days");
                    int target = blockTarget != null ? blockTarget : cfg.targetRotationDays();
                    boolean placeholder = blockTarget == null && cfg.isPlaceholder();
                    return MilestoneEstimatorMath.estimateOilPalmNextRound(
                            rs.getObject("id", UUID.class),
                            rs.getString("code"),
                            rs.getString("name"),
                            localDate(rs, "last_date"),
                            target,
                            asOf,
                            placeholder);
                },
                farmId, Date.valueOf(asOf), farmId);
    }

    private List<MilestoneEstimateDto> farmCropGddMilestones(UUID farmId, LocalDate asOf) {
        return queryCropGdd(farmId, null, null, asOf);
    }

    private List<MilestoneEstimateDto> farmPoultryMilestones(UUID farmId, LocalDate asOf) {
        List<MilestoneEstimateDto> out = new ArrayList<>();
        jdbc.query(
                "select g.id, g.code, g.name, g.placed_on, g.placed_age_days, g.hatch_set_on,"
                        + " ap.name as profile_name, ap.purpose,"
                        + " ap.point_of_lay_days, ap.peak_lay_days, ap.culling_days, ap.incubation_days,"
                        + " ap.notes as profile_notes"
                        + " from animal_groups g"
                        + " left join lateral ("
                        + "   select p.name, p.purpose, v.point_of_lay_days, v.peak_lay_days,"
                        + "          v.culling_days, v.incubation_days, v.notes"
                        + "   from herd_profile_assignments a"
                        + "   join species_profile_versions v on v.id = a.species_profile_version_id"
                        + "   join species_profiles p on p.id = v.species_profile_id"
                        + "   where a.farm_id = g.farm_id and a.group_id = g.id and a.effective_from <= ?"
                        + "   order by a.effective_from desc, a.created_at desc, a.id desc"
                        + "   limit 1"
                        + " ) ap on true"
                        + " where g.farm_id = ? and lower(g.species) = 'poultry'"
                        + "   and ((" + HerdEventService.HEAD_COUNT + ") > 0 or g.hatch_set_on is not null)"
                        + " order by g.code",
                rs -> {
                    out.addAll(MilestoneEstimatorMath.estimatePoultryMilestones(
                            rs.getObject("id", UUID.class),
                            rs.getString("code"),
                            rs.getString("name"),
                            rs.getString("profile_name"),
                            rs.getString("purpose"),
                            localDate(rs, "placed_on"),
                            (Integer) rs.getObject("placed_age_days"),
                            localDate(rs, "hatch_set_on"),
                            (Integer) rs.getObject("point_of_lay_days"),
                            (Integer) rs.getObject("peak_lay_days"),
                            (Integer) rs.getObject("culling_days"),
                            (Integer) rs.getObject("incubation_days"),
                            asOf,
                            isPlaceholderNotes(rs.getString("profile_notes")),
                            false));
                },
                Date.valueOf(asOf), farmId);
        return out;
    }

    private List<MilestoneEstimateDto> farmAquaMilestones(UUID farmId, UUID orgId, LocalDate asOf) {
        AquaCfg cfg = resolveAquaGrowthConfig(asOf, orgId);
        return queryAquaMilestones(farmId, null, cfg, asOf);
    }

    // ------------------------------------------------------------------ Shared bounded SQL helpers

    private List<MilestoneEstimateDto> queryCropGdd(UUID farmId, UUID zoneIdFilter, UUID batchIdFilter, LocalDate asOf) {
        LocalDate gddCutoff = asOf.minusDays(MilestoneEstimatorMath.MAX_GDD_SAMPLE_AGE_DAYS);
        StringBuilder sql = new StringBuilder("""
                select b.id as batch_id, z.id as zone_id, z.code as zone_code, z.name as zone_name,
                       cp.name as crop_name,
                       apv.params::text as agro_params_json,
                       apv.is_placeholder as agro_placeholder,
                       lg.period_start as latest_gdd_date,
                       lg.outputs::text as latest_gdd_outputs,
                       rg.recent_gdd_days
                  from batches b
                  join zones z on z.id = b.zone_id and z.farm_id = b.farm_id
                  join crop_profile_versions cpv on cpv.id = b.crop_profile_version_id
                  join crop_profiles cp on cp.id = cpv.crop_profile_id
                  join lateral (
                    select v.params, v.is_placeholder
                      from crop_agronomy_param_versions v
                     where v.crop_profile_id = cp.id and v.effective_from <= ?
                     order by v.effective_from desc
                     limit 1
                  ) apv on true
                  left join lateral (
                    select r.period_start, r.outputs
                      from calculation_results r
                     where r.module_key = 'flora.gdd'
                       and r.subject_type = 'batch'
                       and r.subject_id = b.id
                       and r.is_latest_accepted = true
                       and r.acceptance_status = 'accepted'
                       and (r.period_start at time zone 'UTC')::date <= ?
                     order by r.period_start desc, r.created_at desc
                     limit 1
                  ) lg on true
                  left join lateral (
                    select array_agg((r.outputs->>'gddDay')::numeric order by r.period_start desc) as recent_gdd_days
                      from calculation_results r
                     where r.module_key = 'flora.gdd'
                       and r.subject_type = 'batch'
                       and r.subject_id = b.id
                       and r.is_latest_accepted = true
                       and r.acceptance_status = 'accepted'
                       and (r.period_start at time zone 'UTC')::date between ? and ?
                       and r.outputs->>'gddDay' is not null
                  ) rg on true
                 where b.farm_id = ?
                   and b.status = 'active'
                   and jsonb_exists(apv.params, 'gdd')
                """);
        List<Object> args = new ArrayList<>();
        args.add(Date.valueOf(asOf));
        args.add(Date.valueOf(asOf));
        args.add(Date.valueOf(gddCutoff));
        args.add(Date.valueOf(asOf));
        args.add(farmId);
        if (batchIdFilter == null) {
            sql.append(" and b.subarea_key = ''");
        }
        if (zoneIdFilter != null) {
            sql.append(" and b.zone_id = ?");
            args.add(zoneIdFilter);
        }
        if (batchIdFilter != null) {
            sql.append(" and b.id = ?");
            args.add(batchIdFilter);
        }
        sql.append(" order by z.code, b.start_date desc");

        return jdbc.query(sql.toString(), (rs, i) -> {
            Map<String, Object> agroParams = parseJson(rs.getString("agro_params_json"));
            Double harvestWindowGdd = nestedDouble(agroParams, "gdd", "harvest_window_gdd");
            Map<String, Object> latestOut = parseJson(rs.getString("latest_gdd_outputs"));
            BigDecimal gddCum = toBigDecimal(latestOut.get("gddCum"));
            LocalDate latestDate = tsToUtcLocalDate(rs.getTimestamp("latest_gdd_date"));
            List<BigDecimal> recentDays = readBigDecimalArray(rs.getArray("recent_gdd_days"));

            return MilestoneEstimatorMath.estimateCropHarvest(
                    rs.getObject("zone_id", UUID.class),
                    rs.getString("zone_code"),
                    rs.getString("zone_name"),
                    rs.getString("crop_name"),
                    harvestWindowGdd,
                    gddCum,
                    latestDate,
                    recentDays,
                    asOf,
                    rs.getBoolean("agro_placeholder"));
        }, args.toArray());
    }

    private List<MilestoneEstimateDto> queryAquaMilestones(
            UUID farmId, UUID waterUnitIdFilter, AquaCfg cfg, LocalDate asOf) {
        StringBuilder sql = new StringBuilder("""
                with latest_samples as (
                    select distinct on (e.cohort_id)
                           e.cohort_id,
                           (e.event_at at time zone coalesce(f.timezone, 'UTC'))::date as sampled_on,
                           e.avg_weight_g
                      from aqua_cohort_events e
                      join farms f on f.id = e.farm_id
                     where e.farm_id = ?
                       and e.event_type = 'sampling'
                       and e.avg_weight_g is not null
                       and not exists (select 1 from aqua_cohort_events n where n.corrects_event_id = e.id)
                     order by e.cohort_id, e.event_at desc, e.created_at desc
                )
                select wu.id as water_unit_id, wu.code as unit_code, wu.name as unit_name,
                       c.code as cohort_code, p.code as profile_code, p.uses_feed,
                       v.target_harvest_weight_g, v.is_placeholder as profile_placeholder,
                       ls.sampled_on, ls.avg_weight_g
                  from aqua_cohorts c
                  join water_units wu on wu.id = c.water_unit_id and wu.farm_id = c.farm_id
                  join aqua_profile_versions v on v.id = c.aqua_profile_version_id
                  join aqua_profiles p on p.id = v.aqua_profile_id
                  left join latest_samples ls on ls.cohort_id = c.id
                 where c.farm_id = ?
                   and c.status in ('active', 'quarantined')
                   and p.uses_feed = true
                """);
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        args.add(farmId);
        if (waterUnitIdFilter != null) {
            sql.append(" and c.water_unit_id = ?");
            args.add(waterUnitIdFilter);
        }
        sql.append(" order by wu.code, c.code");

        List<MilestoneEstimateDto> out = new ArrayList<>();
        jdbc.query(sql.toString(), rs -> {
            boolean placeholder = rs.getBoolean("profile_placeholder") || cfg.isPlaceholder();
            MilestoneEstimateDto dto = MilestoneEstimatorMath.estimatePondTargetSize(
                    rs.getObject("water_unit_id", UUID.class),
                    rs.getString("unit_code"),
                    rs.getString("unit_name"),
                    rs.getString("cohort_code"),
                    rs.getString("profile_code"),
                    rs.getBoolean("uses_feed"),
                    rs.getBigDecimal("target_harvest_weight_g"),
                    localDate(rs, "sampled_on"),
                    rs.getBigDecimal("avg_weight_g"),
                    cfg.config(),
                    asOf,
                    placeholder);
            if (dto != null) {
                out.add(dto);
            }
        }, args.toArray());
        return out;
    }

    // ------------------------------------------------------------------ Config helpers

    private record PalmConfig(int targetRotationDays, boolean isPlaceholder) {}

    private record AquaCfg(GrowthConfig config, boolean isPlaceholder) {}

    private PalmConfig resolvePalmConfig(LocalDate asOf, UUID orgId) {
        Optional<CalcConfigVersion> opt = configResolver.resolveOptional(PALM_PLANNER_MODULE, asOf, orgId);
        if (opt.isEmpty() || opt.get().getConfig() == null) {
            return new PalmConfig(DEFAULT_PALM_ROTATION_DAYS, true);
        }
        CalcConfigVersion row = opt.get();
        Object val = row.getConfig().get("target_rotation_days");
        int days = (val instanceof Number n && n.intValue() > 0) ? n.intValue() : DEFAULT_PALM_ROTATION_DAYS;
        return new PalmConfig(days, isPlaceholderNotes(row.getNotes()));
    }

    private AquaCfg resolveAquaGrowthConfig(LocalDate asOf, UUID orgId) {
        Optional<CalcConfigVersion> opt = configResolver.resolveOptional(AQUA_GROWTH_MODULE, asOf, orgId);
        if (opt.isEmpty() || opt.get().getConfig() == null) {
            return new AquaCfg(new GrowthConfig(30, Map.of()), false);
        }
        CalcConfigVersion row = opt.get();
        return new AquaCfg(GrowthConfig.from(row.getConfig()), isPlaceholderNotes(row.getNotes()));
    }

    // ------------------------------------------------------------------ JSON / JDBC helpers

    private Map<String, Object> parseJson(String raw) {
        if (raw == null || raw.isBlank()) {
            return Map.of();
        }
        try {
            return json.readValue(raw, MAP_TYPE);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private static Double nestedDouble(Map<String, Object> root, String objKey, String numKey) {
        if (root == null) return null;
        Object inner = root.get(objKey);
        if (!(inner instanceof Map<?, ?> m)) return null;
        Object val = m.get(numKey);
        if (val instanceof Number n) {
            double d = n.doubleValue();
            return Double.isFinite(d) ? d : null;
        }
        return null;
    }

    private static BigDecimal toBigDecimal(Object val) {
        if (val instanceof BigDecimal bd) return bd;
        if (val instanceof Number n) {
            double d = n.doubleValue();
            return Double.isFinite(d) ? BigDecimal.valueOf(d) : null;
        }
        return null;
    }

    private static List<BigDecimal> readBigDecimalArray(Array arr) throws SQLException {
        if (arr == null) return List.of();
        Object raw = arr.getArray();
        if (raw instanceof BigDecimal[] bds) {
            return Arrays.asList(bds);
        }
        if (raw instanceof Object[] objs) {
            List<BigDecimal> list = new ArrayList<>(objs.length);
            for (Object o : objs) {
                BigDecimal bd = toBigDecimal(o);
                if (bd != null) list.add(bd);
            }
            return list;
        }
        return List.of();
    }

    private static LocalDate localDate(ResultSet rs, String col) throws SQLException {
        Date d = rs.getDate(col);
        return d == null ? null : d.toLocalDate();
    }

    private static LocalDate tsToUtcLocalDate(Timestamp ts) {
        return ts == null ? null : ts.toInstant().atZone(ZoneOffset.UTC).toLocalDate();
    }

    private static boolean isPlaceholderNotes(String notes) {
        if (notes == null) return false;
        String upper = notes.toUpperCase(Locale.ROOT);
        return upper.contains("PLACEHOLDER") || upper.contains("PENDING");
    }
}
