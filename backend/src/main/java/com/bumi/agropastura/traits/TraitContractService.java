package com.bumi.agropastura.traits;

import com.bumi.agropastura.entity.CalcConfigVersion;
import com.bumi.agropastura.platform.ConfigResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Array;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reads the profile tables of each engine into one trait shape. Nothing is derived from a code or species name and
 * nothing is filled in: a column an engine does not have stays null.
 *
 * <p>An organization sees the global profiles and its own copies side by side; a copy does not hide its source. The
 * version is the newest one, except where the table dates its versions (aquaculture), then the newest in force.
 */
@Service
@RequiredArgsConstructor
public class TraitContractService {

    private static final String HEAD = "select distinct on (p.id) p.id as profile_id, v.id as version_id, p.code,"
            + " p.name, p.organization_id, ";
    private static final String TAIL = " where p.organization_id is null or p.organization_id = ?";

    /** Every query yields the same columns, with typed nulls for what its engine does not have. */
    private static final Map<String, String> QUERIES = Map.of(
            "crop_plantation", HEAD + "v.version as version_no, p.category, null::text as purpose,"
                    + " null::text as tracking_mode, null::text as tracking_unit, null::text as capacity_basis,"
                    + " null::boolean as uses_feed, null::text as feed_mode, null::text as harvest_mode,"
                    + " null::text[] as output_types, null::text[] as enabled_calc_modules"
                    + " from crop_profiles p left join crop_profile_versions v on v.crop_profile_id = p.id"
                    + TAIL + " order by p.id, v.version desc",
            "livestock", HEAD + "v.version as version_no, p.species_key as category, p.purpose,"
                    + " v.tracking_mode, v.tracking_unit, null::text as capacity_basis, v.uses_feed, v.feed_mode,"
                    + " v.harvest_mode, v.output_types, v.enabled_calc_modules"
                    + " from species_profiles p left join species_profile_versions v on v.species_profile_id = p.id"
                    + TAIL + " order by p.id, v.version desc",
            "aquaculture", HEAD + "v.version_no, p.commodity_group as category, null::text as purpose,"
                    + " null::text as tracking_mode, null::text as tracking_unit, v.stocking_unit as capacity_basis,"
                    + " p.uses_feed, null::text as feed_mode, null::text as harvest_mode,"
                    + " null::text[] as output_types, null::text[] as enabled_calc_modules"
                    + " from aqua_profiles p left join aqua_profile_versions v on v.aqua_profile_id = p.id"
                    + " and v.effective_from <= ?" + TAIL + " order by p.id, v.effective_from desc, v.version_no desc",
            "bioconversion_substrate", HEAD + "v.version_no, p.category, null::text as purpose,"
                    + " null::text as tracking_mode, v.tracking_unit, null::text as capacity_basis,"
                    + " null::boolean as uses_feed, null::text as feed_mode, v.harvest_mode,"
                    + " case when v.id is null then null"
                    + "      else array_prepend(v.primary_output_type, v.byproduct_output_types) end as output_types,"
                    + " null::text[] as enabled_calc_modules"
                    + " from bioconversion_profiles p"
                    + " left join bioconversion_profile_versions v on v.profile_id = p.id"
                    + TAIL + " order by p.id, v.version_no desc");

    private final JdbcTemplate jdbc;
    private final ConfigResolver configs;

    @Transactional(readOnly = true)
    public List<TraitProfileDto> list(String engine, UUID orgId, LocalDate asOf) {
        Object[] args = "aquaculture".equals(engine)
                ? new Object[]{Date.valueOf(asOf), orgId} : new Object[]{orgId};
        // one lookup per distinct module key, not per profile
        Map<String, Integer> versions = new LinkedHashMap<>();
        List<TraitProfileDto> rows = new ArrayList<>(jdbc.query(QUERIES.get(engine),
                (rs, i) -> read(engine, rs, orgId, asOf, versions), args));
        rows.sort(java.util.Comparator.comparing(TraitProfileDto::code).thenComparing(TraitProfileDto::source));
        return rows;
    }

    private TraitProfileDto read(String engine, ResultSet rs, UUID orgId, LocalDate asOf,
                                 Map<String, Integer> versions) throws SQLException {
        List<String> keys = strings(rs.getArray("enabled_calc_modules"));
        List<TraitProfileDto.CalcModule> modules = keys == null ? null : keys.stream().map(key -> {
            if (!versions.containsKey(key)) {
                versions.put(key, configs.resolveOptional(key, asOf, orgId)
                        .map(CalcConfigVersion::getModuleVersion).orElse(null));
            }
            return new TraitProfileDto.CalcModule(key, versions.get(key));
        }).toList();

        Map<String, Object> traits = new LinkedHashMap<>();
        traits.put("purpose", rs.getString("purpose"));
        traits.put("trackingMode", rs.getString("tracking_mode"));
        traits.put("trackingUnit", rs.getString("tracking_unit"));
        traits.put("capacityBasis", rs.getString("capacity_basis"));
        traits.put("usesFeed", rs.getObject("uses_feed", Boolean.class));
        traits.put("feedMode", rs.getString("feed_mode"));
        traits.put("harvestMode", rs.getString("harvest_mode"));
        traits.put("outputTypes", strings(rs.getArray("output_types")));
        traits.put("enabledCalcModules", modules);
        List<String> missing = traits.entrySet().stream()
                .filter(e -> e.getValue() == null).map(Map.Entry::getKey).toList();

        return new TraitProfileDto(engine,
                rs.getObject("profile_id", UUID.class), rs.getObject("version_id", UUID.class),
                rs.getString("code"), rs.getString("name"),
                rs.getObject("organization_id") == null ? "global" : "org",
                rs.getObject("version_no", Integer.class), rs.getString("category"),
                (String) traits.get("purpose"), (String) traits.get("trackingMode"),
                (String) traits.get("trackingUnit"), (String) traits.get("capacityBasis"),
                (Boolean) traits.get("usesFeed"), (String) traits.get("feedMode"),
                (String) traits.get("harvestMode"), strings(rs.getArray("output_types")),
                modules, missing, asOf);
    }

    private static List<String> strings(Array array) throws SQLException {
        return array == null ? null : List.of((String[]) array.getArray());
    }
}
