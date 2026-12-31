package com.bumi.agropastura.gis.mapper;

import com.bumi.agropastura.gis.dto.GisDtos.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * PostGIS SQL repository using JdbcTemplate for geometry transforms, validation, metric calc,
 * spatial indexing, GeoJSON assembly, and native MVT vector tile generation.
 * Every query strictly filters by farm_id.
 */
@Repository
@RequiredArgsConstructor
public class SpatialQueryDao {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    // ------------------------------------------------------------------ validation & version writes

    /** Checks PostGIS ST_IsValid after transforming sourceSrid -> 4326. Returns null if valid, or reason string. */
    public String checkPostGisValidity(String geoJson, int sourceSrid) {
        return jdbc.queryForObject("""
                with g as (
                    select ST_Transform(ST_SetSRID(ST_GeomFromGeoJSON(?::text), ?), 4326) as geom
                )
                select case
                    when ST_IsEmpty(geom) then 'geometry is empty'
                    when not ST_IsValid(geom) then ST_IsValidReason(geom)
                    else null
                end from g
                """, String.class, geoJson, sourceSrid);
    }

    /** Returns true if the proposed zone polygon overlaps the interior of any other current zone polygon in the farm. */
    public boolean hasOverlappingZone(UUID farmId, UUID excludeSubjectId, String geoJson, int sourceSrid) {
        Boolean overlaps = jdbc.queryForObject("""
                select exists (
                    select 1
                      from spatial_feature_versions sfv
                     where sfv.farm_id = ?
                       and sfv.subject_type = 'zone'
                       and sfv.is_current = true
                       and sfv.subject_id <> ?
                       and ST_Relate(sfv.geom, ST_Transform(ST_SetSRID(ST_GeomFromGeoJSON(?::text), ?), 4326), '2********')
                )
                """, Boolean.class, farmId, excludeSubjectId, geoJson, sourceSrid);
        return Boolean.TRUE.equals(overlaps);
    }

    public int nextVersion(UUID farmId, String subjectType, UUID subjectId) {
        Integer max = jdbc.queryForObject("""
                select coalesce(max(version), 0)
                  from spatial_feature_versions
                 where farm_id = ? and subject_type = ? and subject_id = ?
                """, Integer.class, farmId, subjectType, subjectId);
        return (max == null ? 0 : max) + 1;
    }

    /**
     * Atomically demotes the current geometry version (if any) and closes its valid_during upper bound.
     * Returns the exact timestamp to use as the new version's lower bound so ranges stay contiguous and non-empty.
     */
    public OffsetDateTime demoteCurrentVersion(UUID farmId, String subjectType, UUID subjectId) {
        List<OffsetDateTime> closed = jdbc.query("""
                update spatial_feature_versions
                   set is_current = false,
                       valid_during = tstzrange(
                           lower(valid_during),
                           greatest(clock_timestamp(), lower(valid_during) + interval '1 millisecond'),
                           '[)'
                       )
                 where farm_id = ? and subject_type = ? and subject_id = ? and is_current = true
                returning upper(valid_during)
                """, (rs, i) -> rs.getObject(1, OffsetDateTime.class), farmId, subjectType, subjectId);
        return closed.isEmpty() ? OffsetDateTime.now(ZoneOffset.UTC) : closed.get(0);
    }

    public FeatureVersionDto insertFeatureVersion(
            UUID farmId,
            String subjectType,
            UUID subjectId,
            int version,
            OffsetDateTime validFrom,
            String geoJson,
            int sourceSrid,
            Integer farmUtmSrid,
            String sourceType,
            UUID importId,
            String changeReason,
            UUID createdBy
    ) {
        UUID id = UUID.randomUUID();
        String sql = """
                with raw_in as (
                    select ST_Transform(ST_SetSRID(ST_GeomFromGeoJSON(?::text), ?), 4326) as g4326
                ),
                calc as (
                    select
                        g4326,
                        case
                            when (ST_XMax(g4326) - ST_XMin(g4326)) > 6.0 then null
                            else coalesce(?::int, utm_srid_for_point(ST_X(ST_Centroid(g4326)), ST_Y(ST_Centroid(g4326))))
                        end as calc_srid
                    from raw_in
                )
                insert into spatial_feature_versions (
                    id, farm_id, subject_type, subject_id, version, is_current, valid_during,
                    geom, geom_type, source_srid, calc_srid,
                    area_m2, perimeter_m, length_m, centroid_lon, centroid_lat,
                    source_type, import_id, change_reason, created_by
                )
                select
                    ?, ?, ?, ?, ?, true, tstzrange(?::timestamptz, null, '[)'),
                    g4326,
                    replace(ST_GeometryType(g4326), 'ST_', ''),
                    ?,
                    calc_srid,
                    case when ST_Dimension(g4326) = 2 then round((
                        case when calc_srid is not null then ST_Area(ST_Transform(g4326, calc_srid))
                             else ST_Area(g4326::geography) end
                    )::numeric, 2) else null end,
                    case when ST_Dimension(g4326) = 2 then round((
                        case when calc_srid is not null then ST_Perimeter(ST_Transform(g4326, calc_srid))
                             else ST_Perimeter(g4326::geography) end
                    )::numeric, 2) else null end,
                    case when ST_Dimension(g4326) = 1 then round((
                        case when calc_srid is not null then ST_Length(ST_Transform(g4326, calc_srid))
                             else ST_Length(g4326::geography) end
                    )::numeric, 2) else null end,
                    round(ST_X(ST_Centroid(g4326))::numeric, 6),
                    round(ST_Y(ST_Centroid(g4326))::numeric, 6),
                    ?, ?, ?, ?
                from calc
                returning id, farm_id, subject_type, subject_id, version, is_current,
                          valid_during::text, ST_AsGeoJSON(geom), geom_type, source_srid, calc_srid,
                          area_m2, perimeter_m, length_m, centroid_lon, centroid_lat,
                          source_type, import_id, change_reason, created_by, created_at
                """;
        return jdbc.queryForObject(sql, (rs, i) -> mapFeatureVersion(rs, null),
                geoJson, sourceSrid, farmUtmSrid,
                id, farmId, subjectType, subjectId, version, validFrom,
                sourceSrid, sourceType, importId, changeReason, createdBy);
    }

    public List<FeatureVersionDto> getFeatureHistory(UUID farmId, String subjectType, UUID subjectId) {
        return jdbc.query("""
                select id, farm_id, subject_type, subject_id, version, is_current,
                       valid_during::text, ST_AsGeoJSON(geom), geom_type, source_srid, calc_srid,
                       area_m2, perimeter_m, length_m, centroid_lon, centroid_lat,
                       source_type, import_id, change_reason, created_by, created_at
                  from spatial_feature_versions
                 where farm_id = ? and subject_type = ? and subject_id = ?
                 order by version desc
                """, (rs, i) -> mapFeatureVersion(rs, null), farmId, subjectType, subjectId);
    }

    public Optional<FeatureVersionDto> findCurrentVersion(UUID farmId, String subjectType, UUID subjectId) {
        List<FeatureVersionDto> list = jdbc.query("""
                select id, farm_id, subject_type, subject_id, version, is_current,
                       valid_during::text, ST_AsGeoJSON(geom), geom_type, source_srid, calc_srid,
                       area_m2, perimeter_m, length_m, centroid_lon, centroid_lat,
                       source_type, import_id, change_reason, created_by, created_at
                  from spatial_feature_versions
                 where farm_id = ? and subject_type = ? and subject_id = ? and is_current = true
                """, (rs, i) -> mapFeatureVersion(rs, null), farmId, subjectType, subjectId);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    public Optional<FeatureVersionDto> findVersionByNumber(UUID farmId, String subjectType, UUID subjectId, int version) {
        List<FeatureVersionDto> list = jdbc.query("""
                select id, farm_id, subject_type, subject_id, version, is_current,
                       valid_during::text, ST_AsGeoJSON(geom), geom_type, source_srid, calc_srid,
                       area_m2, perimeter_m, length_m, centroid_lon, centroid_lat,
                       source_type, import_id, change_reason, created_by, created_at
                  from spatial_feature_versions
                 where farm_id = ? and subject_type = ? and subject_id = ? and version = ?
                """, (rs, i) -> mapFeatureVersion(rs, null), farmId, subjectType, subjectId, version);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    /** Used by Flora RunService for spatial provenance tracking (non-breaking: returns empty if zone has no polygon). */
    public Optional<UUID> findZoneVersionIdForDate(UUID farmId, UUID zoneId, LocalDate date) {
        OffsetDateTime asOf = date.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC).minusSeconds(1);
        List<UUID> ids = jdbc.query("""
                select id
                  from spatial_feature_versions
                 where farm_id = ? and subject_type = 'zone' and subject_id = ?
                   and valid_during @> ?::timestamptz
                 order by version desc
                 limit 1
                """, (rs, i) -> rs.getObject(1, UUID.class), farmId, zoneId, asOf);
        return ids.isEmpty() ? Optional.empty() : Optional.of(ids.get(0));
    }

    public List<FeatureVersionDto> findCurrentVersionsByImport(UUID farmId, UUID importId) {
        return jdbc.query("""
                select id, farm_id, subject_type, subject_id, version, is_current,
                       valid_during::text, ST_AsGeoJSON(geom), geom_type, source_srid, calc_srid,
                       area_m2, perimeter_m, length_m, centroid_lon, centroid_lat,
                       source_type, import_id, change_reason, created_by, created_at
                  from spatial_feature_versions
                 where farm_id = ? and import_id = ? and is_current = true
                """, (rs, i) -> mapFeatureVersion(rs, null), farmId, importId);
    }

    // ------------------------------------------------------------------ GeoJSON / CSV queries

    public Map<String, Object> queryFeaturesGeoJson(
            UUID farmId, String subjectType, double[] bbox, OffsetDateTime asOf, Double simplifyTolerance
    ) {
        List<Object> args = new ArrayList<>();
        String geomExpr = simplifyTolerance != null && simplifyTolerance > 0
                ? "ST_AsGeoJSON(ST_SimplifyPreserveTopology(sfv.geom, ?))"
                : "ST_AsGeoJSON(sfv.geom)";
        if (simplifyTolerance != null && simplifyTolerance > 0) args.add(simplifyTolerance);

        StringBuilder sql = new StringBuilder("""
                select sfv.id, sfv.subject_type, sfv.subject_id, sfv.version, sfv.is_current,
                       sfv.geom_type, sfv.source_srid, sfv.calc_srid,
                       sfv.area_m2, sfv.perimeter_m, sfv.length_m, sfv.centroid_lon, sfv.centroid_lat,
                       sfv.source_type, sfv.change_reason, sfv.created_at,
                       coalesce(f.code, b.code, z.code, hn.code, sa.code) as code,
                       coalesce(f.name, b.name, z.name, hn.name, sa.name) as name,
                       coalesce(z.zone_type, hn.node_type, sa.asset_category) as category,
                """).append(geomExpr).append(" as geojson\n").append("""
                  from spatial_feature_versions sfv
                  left join farms f on sfv.subject_type = 'farm' and f.id = sfv.subject_id and f.id = sfv.farm_id
                  left join blocks b on sfv.subject_type = 'block' and b.id = sfv.subject_id and b.farm_id = sfv.farm_id
                  left join zones z on sfv.subject_type = 'zone' and z.id = sfv.subject_id and z.farm_id = sfv.farm_id
                  left join spatial_hierarchy_nodes hn on sfv.subject_type = 'hierarchy_node' and hn.id = sfv.subject_id and hn.farm_id = sfv.farm_id
                  left join spatial_assets sa on sfv.subject_type = 'spatial_asset' and sa.id = sfv.subject_id and sa.farm_id = sfv.farm_id
                 where sfv.farm_id = ?
                """);
        args.add(farmId);

        if (asOf != null) {
            sql.append(" and sfv.valid_during @> ?::timestamptz ");
            args.add(asOf);
        } else {
            sql.append(" and sfv.is_current = true ");
        }
        if (subjectType != null && !subjectType.isBlank()) {
            sql.append(" and sfv.subject_type = ? ");
            args.add(subjectType);
        }
        if (bbox != null) {
            sql.append(" and sfv.geom && ST_MakeEnvelope(?, ?, ?, ?, 4326) ");
            args.add(bbox[0]); args.add(bbox[1]); args.add(bbox[2]); args.add(bbox[3]);
        }
        sql.append(" order by sfv.subject_type, code nulls last ");

        List<Map<String, Object>> features = jdbc.query(sql.toString(), (rs, i) -> {
            Map<String, Object> props = new LinkedHashMap<>();
            props.put("featureVersionId", rs.getObject("id", UUID.class));
            props.put("subjectType", rs.getString("subject_type"));
            props.put("subjectId", rs.getObject("subject_id", UUID.class));
            props.put("version", rs.getInt("version"));
            props.put("current", rs.getBoolean("is_current"));
            props.put("code", rs.getString("code"));
            props.put("name", rs.getString("name"));
            props.put("category", rs.getString("category"));
            props.put("sourceSrid", rs.getInt("source_srid"));
            props.put("calcSrid", rs.getObject("calc_srid", Integer.class));
            props.put("areaM2", rs.getBigDecimal("area_m2"));
            props.put("perimeterM", rs.getBigDecimal("perimeter_m"));
            props.put("lengthM", rs.getBigDecimal("length_m"));
            props.put("centroidLon", rs.getBigDecimal("centroid_lon"));
            props.put("centroidLat", rs.getBigDecimal("centroid_lat"));
            props.put("sourceType", rs.getString("source_type"));
            props.put("changeReason", rs.getString("change_reason"));
            props.put("createdAt", rs.getObject("created_at", OffsetDateTime.class));

            Map<String, Object> feature = new LinkedHashMap<>();
            feature.put("type", "Feature");
            feature.put("id", rs.getObject("subject_id", UUID.class).toString());
            feature.put("geometry", parseJsonMap(rs.getString("geojson")));
            feature.put("properties", props);
            return feature;
        }, args.toArray());

        Map<String, Object> fc = new LinkedHashMap<>();
        fc.put("type", "FeatureCollection");
        fc.put("features", features);
        return fc;
    }

    public List<Map<String, Object>> queryFeaturesForCsvExport(UUID farmId, String subjectType, OffsetDateTime asOf) {
        List<Object> args = new ArrayList<>();
        StringBuilder sql = new StringBuilder("""
                select sfv.subject_type, sfv.subject_id,
                       coalesce(f.code, b.code, z.code, hn.code, sa.code) as code,
                       coalesce(f.name, b.name, z.name, hn.name, sa.name) as name,
                       sfv.version, sfv.source_srid, sfv.calc_srid,
                       sfv.area_m2, sfv.perimeter_m, sfv.length_m,
                       sfv.centroid_lon, sfv.centroid_lat,
                       ST_AsText(sfv.geom) as wkt
                  from spatial_feature_versions sfv
                  left join farms f on sfv.subject_type = 'farm' and f.id = sfv.subject_id and f.id = sfv.farm_id
                  left join blocks b on sfv.subject_type = 'block' and b.id = sfv.subject_id and b.farm_id = sfv.farm_id
                  left join zones z on sfv.subject_type = 'zone' and z.id = sfv.subject_id and z.farm_id = sfv.farm_id
                  left join spatial_hierarchy_nodes hn on sfv.subject_type = 'hierarchy_node' and hn.id = sfv.subject_id and hn.farm_id = sfv.farm_id
                  left join spatial_assets sa on sfv.subject_type = 'spatial_asset' and sa.id = sfv.subject_id and sa.farm_id = sfv.farm_id
                 where sfv.farm_id = ?
                """);
        args.add(farmId);
        if (asOf != null) {
            sql.append(" and sfv.valid_during @> ?::timestamptz ");
            args.add(asOf);
        } else {
            sql.append(" and sfv.is_current = true ");
        }
        if (subjectType != null && !subjectType.isBlank()) {
            sql.append(" and sfv.subject_type = ? ");
            args.add(subjectType);
        }
        sql.append(" order by sfv.subject_type, code nulls last ");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    // ------------------------------------------------------------------ MVT vector tiles

    public byte[] generateMvtTile(UUID farmId, String layerCode, int z, int x, int y) {
        String typeFilter = switch (layerCode) {
            case "farms" -> " and sfv.subject_type = 'farm' ";
            case "blocks" -> " and sfv.subject_type = 'block' ";
            case "zones" -> " and sfv.subject_type = 'zone' ";
            case "assets" -> " and sfv.subject_type = 'spatial_asset' ";
            case "irrigation" -> " and sfv.subject_type = 'spatial_asset' and sa.asset_category in (" +
                    "'water_source','reservoir','water_storage','irrigation_canal','pipeline','pump_station'," +
                    "'manifold_node','irrigation_line','irrigation_outlet','irrigation_zone','drainage_channel') ";
            case "all" -> "";
            default -> throw new IllegalArgumentException("unsupported MVT layer code: " + layerCode);
        };
        String sql = """
                select ST_AsMVT(q, ?, 4096, 'geom') from (
                    select sfv.subject_id::text as id,
                           sfv.subject_type,
                           coalesce(f.code, b.code, z.code, hn.code, sa.code) as code,
                           coalesce(f.name, b.name, z.name, hn.name, sa.name) as name,
                           coalesce(z.zone_type, hn.node_type, sa.asset_category) as category,
                           sfv.area_m2::float8 as area_m2,
                           sfv.version,
                           ST_AsMVTGeom(
                               ST_Transform(sfv.geom, 3857),
                               ST_TileEnvelope(?, ?, ?),
                               4096, 256, true
                           ) as geom
                      from spatial_feature_versions sfv
                      left join farms f on sfv.subject_type = 'farm' and f.id = sfv.subject_id and f.id = sfv.farm_id
                      left join blocks b on sfv.subject_type = 'block' and b.id = sfv.subject_id and b.farm_id = sfv.farm_id
                      left join zones z on sfv.subject_type = 'zone' and z.id = sfv.subject_id and z.farm_id = sfv.farm_id
                      left join spatial_hierarchy_nodes hn on sfv.subject_type = 'hierarchy_node' and hn.id = sfv.subject_id and hn.farm_id = sfv.farm_id
                      left join spatial_assets sa on sfv.subject_type = 'spatial_asset' and sa.id = sfv.subject_id and sa.farm_id = sfv.farm_id
                     where sfv.farm_id = ?
                       and sfv.is_current = true
                       and sfv.geom && ST_Transform(ST_TileEnvelope(?, ?, ?), 4326)
                """ + typeFilter + """
                ) q where q.geom is not null
                """;
        return jdbc.query(sql,
                rs -> rs.next() ? rs.getBytes(1) : null,
                layerCode, z, x, y, farmId, z, x, y);
    }

    // ------------------------------------------------------------------ measure, search, summary

    public MeasureResultDto measureGeometry(Integer farmUtmSrid, String geoJson, int sourceSrid) {
        String sql = """
                with raw_in as (
                    select ST_Transform(ST_SetSRID(ST_GeomFromGeoJSON(?::text), ?), 4326) as g4326
                ),
                calc as (
                    select
                        g4326,
                        case
                            when (ST_XMax(g4326) - ST_XMin(g4326)) > 6.0 then null
                            else coalesce(?::int, utm_srid_for_point(ST_X(ST_Centroid(g4326)), ST_Y(ST_Centroid(g4326))))
                        end as calc_srid
                    from raw_in
                )
                select
                    replace(ST_GeometryType(g4326), 'ST_', '') as geom_type,
                    calc_srid,
                    case when calc_srid is not null then 'utm' else 'geodetic' end as method,
                    case when ST_Dimension(g4326) = 2 then round((
                        case when calc_srid is not null then ST_Area(ST_Transform(g4326, calc_srid))
                             else ST_Area(g4326::geography) end
                    )::numeric, 2) else null end as area_m2,
                    case when ST_Dimension(g4326) = 2 then round((
                        case when calc_srid is not null then ST_Perimeter(ST_Transform(g4326, calc_srid))
                             else ST_Perimeter(g4326::geography) end
                    )::numeric, 2) else null end as perimeter_m,
                    case when ST_Dimension(g4326) = 1 then round((
                        case when calc_srid is not null then ST_Length(ST_Transform(g4326, calc_srid))
                             else ST_Length(g4326::geography) end
                    )::numeric, 2) else null end as length_m
                from calc
                """;
        return jdbc.queryForObject(sql, (rs, i) -> {
            BigDecimal areaM2 = rs.getBigDecimal("area_m2");
            BigDecimal areaHa = areaM2 == null ? null : areaM2.divide(new BigDecimal("10000"), 4, RoundingMode.HALF_UP);
            return new MeasureResultDto(
                    rs.getString("geom_type"),
                    rs.getObject("calc_srid", Integer.class),
                    rs.getString("method"),
                    areaM2,
                    areaHa,
                    rs.getBigDecimal("perimeter_m"),
                    rs.getBigDecimal("length_m")
            );
        }, geoJson, sourceSrid, farmUtmSrid);
    }

    public List<SpatialSearchResultDto> searchFeatures(UUID farmId, String q, Double lat, Double lon, int limit) {
        List<Object> args = new ArrayList<>();
        StringBuilder sql = new StringBuilder("""
                select sfv.subject_type, sfv.subject_id,
                       coalesce(f.code, b.code, z.code, hn.code, sa.code) as code,
                       coalesce(f.name, b.name, z.name, hn.name, sa.name) as name,
                       coalesce(z.zone_type, hn.node_type, sa.asset_category) as category,
                       sfv.centroid_lon, sfv.centroid_lat, sfv.area_m2
                  from spatial_feature_versions sfv
                  left join farms f on sfv.subject_type = 'farm' and f.id = sfv.subject_id and f.id = sfv.farm_id
                  left join blocks b on sfv.subject_type = 'block' and b.id = sfv.subject_id and b.farm_id = sfv.farm_id
                  left join zones z on sfv.subject_type = 'zone' and z.id = sfv.subject_id and z.farm_id = sfv.farm_id
                  left join spatial_hierarchy_nodes hn on sfv.subject_type = 'hierarchy_node' and hn.id = sfv.subject_id and hn.farm_id = sfv.farm_id
                  left join spatial_assets sa on sfv.subject_type = 'spatial_asset' and sa.id = sfv.subject_id and sa.farm_id = sfv.farm_id
                 where sfv.farm_id = ? and sfv.is_current = true
                """);
        args.add(farmId);

        if (q != null && !q.isBlank()) {
            String like = "%" + q.trim() + "%";
            sql.append("""
                    and (coalesce(f.code, b.code, z.code, hn.code, sa.code, '') ilike ?
                         or coalesce(f.name, b.name, z.name, hn.name, sa.name, '') ilike ?)
                    """);
            args.add(like); args.add(like);
        }
        if (lat != null && lon != null) {
            sql.append(" and ST_Covers(sfv.geom, ST_SetSRID(ST_MakePoint(?, ?), 4326)) ");
            args.add(lon); args.add(lat);
        }
        sql.append(" order by sfv.subject_type, code nulls last limit ? ");
        args.add(Math.max(1, Math.min(limit, 100)));

        return jdbc.query(sql.toString(), (rs, i) -> new SpatialSearchResultDto(
                rs.getString("subject_type"),
                rs.getObject("subject_id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("category"),
                rs.getBigDecimal("centroid_lon"),
                rs.getBigDecimal("centroid_lat"),
                rs.getBigDecimal("area_m2")
        ), args.toArray());
    }

    public List<Double> farmBbox(UUID farmId) {
        return jdbc.query("""
                select ST_XMin(ext), ST_YMin(ext), ST_XMax(ext), ST_YMax(ext)
                  from (select ST_Extent(geom) as ext from spatial_feature_versions where farm_id = ? and is_current = true) s
                 where ext is not null
                """, rs -> {
            if (!rs.next()) return null;
            return List.of(rs.getDouble(1), rs.getDouble(2), rs.getDouble(3), rs.getDouble(4));
        }, farmId);
    }

    public Map<String, Long> featureCounts(UUID farmId) {
        Map<String, Long> out = new LinkedHashMap<>();
        jdbc.query("""
                select subject_type, count(*)::bigint
                  from spatial_feature_versions
                 where farm_id = ? and is_current = true
                 group by subject_type
                 order by subject_type
                """, rs -> {
            out.put(rs.getString(1), rs.getLong(2));
        }, farmId);
        return out;
    }

    // ------------------------------------------------------------------ mapping helpers

    private FeatureVersionDto mapFeatureVersion(ResultSet rs, BigDecimal areaDiscrepancyPct) throws SQLException {
        return new FeatureVersionDto(
                rs.getObject(1, UUID.class),
                rs.getObject(2, UUID.class),
                rs.getString(3),
                rs.getObject(4, UUID.class),
                rs.getInt(5),
                rs.getBoolean(6),
                rs.getString(7),
                parseJsonMap(rs.getString(8)),
                rs.getString(9),
                rs.getInt(10),
                rs.getObject(11, Integer.class),
                rs.getBigDecimal(12),
                rs.getBigDecimal(13),
                rs.getBigDecimal(14),
                rs.getBigDecimal(15),
                rs.getBigDecimal(16),
                rs.getString(17),
                rs.getObject(18, UUID.class),
                rs.getString(19),
                rs.getObject(20, UUID.class),
                rs.getObject(21, OffsetDateTime.class),
                areaDiscrepancyPct
        );
    }

    private Map<String, Object> parseJsonMap(String raw) {
        if (raw == null || raw.isBlank()) return Map.of();
        try {
            return json.readValue(raw, MAP_TYPE);
        } catch (Exception e) {
            throw new IllegalStateException("failed to parse GeoJSON from PostGIS", e);
        }
    }

    // ------------------------------------------------------------------ Phase 3: hydraulics & Flora spatial

    public boolean existsInFarmTable(UUID farmId, String table, UUID id) {
        if (!"pumps".equals(table) && !"manifolds".equals(table)) {
            throw new IllegalArgumentException("unsupported lookup table: " + table);
        }
        Integer count = jdbc.queryForObject(
                "select count(*) from " + table + " where id = ? and farm_id = ?",
                Integer.class, id, farmId);
        return count != null && count > 0;
    }

    public Map<UUID, SubjectGeometry> queryCurrentGeometriesForSubjects(
            UUID farmId, String subjectType, Collection<UUID> subjectIds
    ) {
        if (subjectIds == null || subjectIds.isEmpty()) return Map.of();
        List<UUID> ids = new ArrayList<>(subjectIds);
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        args.add(subjectType);
        args.addAll(ids);

        String sql = """
                select subject_id, ST_AsGeoJSON(geom) as geojson, centroid_lon, centroid_lat
                  from spatial_feature_versions
                 where farm_id = ? and subject_type = ? and is_current = true
                   and subject_id in (""" + placeholders + ")";

        Map<UUID, SubjectGeometry> out = new HashMap<>();
        jdbc.query(sql, rs -> {
            UUID sid = rs.getObject(1, UUID.class);
            out.put(sid, new SubjectGeometry(
                    parseJsonMap(rs.getString(2)),
                    rs.getBigDecimal(3),
                    rs.getBigDecimal(4)
            ));
        }, args.toArray());
        return out;
    }

    /**
     * Joins farm zones with their current (or asOfDate-effective) spatial geometry and
     * Flora water_balance_snapshots. NEVER recalculates Flora water-balance equations.
     */
    public List<FloraZoneRow> queryFloraZoneSpatialRows(UUID farmId, LocalDate asOfDate) {
        String sql;
        Object[] args;
        if (asOfDate != null) {
            OffsetDateTime asOfTs = asOfDate.atStartOfDay().atOffset(ZoneOffset.UTC);
            sql = """
                    select z.id, z.code, z.name, z.area_m2,
                           sfv.id as sfv_id, sfv.area_m2 as gis_area_m2,
                           sfv.centroid_lon, sfv.centroid_lat,
                           ST_AsGeoJSON(sfv.geom) as geojson,
                           snap.id as snap_id, snap.run_id as snap_run_id, snap.snapshot_date, snap.water_status,
                           snap.opening_mm, snap.closing_mm,
                           snap.planned_irrigation_mm, snap.actual_irrigation_mm, snap.effective_irrigation_mm
                      from zones z
                      left join lateral (
                          select id, area_m2, centroid_lon, centroid_lat, geom
                            from spatial_feature_versions v
                           where v.farm_id = z.farm_id and v.subject_type = 'zone' and v.subject_id = z.id
                             and v.valid_during @> ?::timestamptz
                           order by v.version desc
                           limit 1
                      ) sfv on true
                      left join lateral (
                          select id, run_id, snapshot_date, water_status, opening_mm, closing_mm,
                                 planned_irrigation_mm, actual_irrigation_mm, effective_irrigation_mm
                            from water_balance_snapshots w
                           where w.farm_id = z.farm_id and w.zone_id = z.id
                             and w.is_latest_accepted = true and w.snapshot_date = ?
                           limit 1
                      ) snap on true
                     where z.farm_id = ?
                     order by z.code
                    """;
            args = new Object[]{asOfTs, asOfDate, farmId};
        } else {
            sql = """
                    select z.id, z.code, z.name, z.area_m2,
                           sfv.id as sfv_id, sfv.area_m2 as gis_area_m2,
                           sfv.centroid_lon, sfv.centroid_lat,
                           ST_AsGeoJSON(sfv.geom) as geojson,
                           snap.id as snap_id, snap.run_id as snap_run_id, snap.snapshot_date, snap.water_status,
                           snap.opening_mm, snap.closing_mm,
                           snap.planned_irrigation_mm, snap.actual_irrigation_mm, snap.effective_irrigation_mm
                      from zones z
                      left join spatial_feature_versions sfv
                        on sfv.farm_id = z.farm_id and sfv.subject_type = 'zone'
                       and sfv.subject_id = z.id and sfv.is_current = true
                      left join lateral (
                          select id, run_id, snapshot_date, water_status, opening_mm, closing_mm,
                                 planned_irrigation_mm, actual_irrigation_mm, effective_irrigation_mm
                            from water_balance_snapshots w
                           where w.farm_id = z.farm_id and w.zone_id = z.id
                             and w.is_latest_accepted = true
                           order by w.snapshot_date desc
                           limit 1
                      ) snap on true
                     where z.farm_id = ?
                     order by z.code
                    """;
            args = new Object[]{farmId};
        }

        return jdbc.query(sql, (rs, i) -> {
            String rawGeo = rs.getString("geojson");
            java.sql.Date snapDate = rs.getDate("snapshot_date");
            return new FloraZoneRow(
                    rs.getObject("id", UUID.class),
                    rs.getString("code"),
                    rs.getString("name"),
                    rs.getBigDecimal("area_m2"),
                    rs.getBigDecimal("gis_area_m2"),
                    rs.getObject("sfv_id", UUID.class),
                    rs.getBigDecimal("centroid_lon"),
                    rs.getBigDecimal("centroid_lat"),
                    rawGeo != null ? parseJsonMap(rawGeo) : null,
                    rs.getObject("snap_id", UUID.class),
                    rs.getObject("snap_run_id", UUID.class),
                    snapDate != null ? snapDate.toLocalDate() : null,
                    rs.getString("water_status"),
                    rs.getBigDecimal("opening_mm"),
                    rs.getBigDecimal("closing_mm"),
                    rs.getBigDecimal("planned_irrigation_mm"),
                    rs.getBigDecimal("actual_irrigation_mm"),
                    rs.getBigDecimal("effective_irrigation_mm")
            );
        }, args);
    }

    public record SubjectGeometry(Map<String, Object> geometry, BigDecimal centroidLon, BigDecimal centroidLat) {}

    public record FloraZoneRow(
            UUID zoneId,
            String code,
            String name,
            BigDecimal areaM2,
            BigDecimal gisAreaM2,
            UUID featureVersionId,
            BigDecimal centroidLon,
            BigDecimal centroidLat,
            Map<String, Object> geometry,
            UUID snapshotId,
            UUID runId,
            LocalDate snapshotDate,
            String waterStatus,
            BigDecimal openingMm,
            BigDecimal closingMm,
            BigDecimal plannedIrrigationMm,
            BigDecimal actualIrrigationMm,
            BigDecimal effectiveIrrigationMm
    ) {}

    // ------------------------------------------------------------------ Phase 4: terrain intelligence

    public void updateTerrainDatasetBbox(UUID datasetId, double minLon, double minLat, double maxLon, double maxLat) {
        jdbc.update("""
                update terrain_datasets
                   set bbox_geom = ST_MakeEnvelope(?, ?, ?, ?, 4326)
                 where id = ?
                """, minLon, minLat, maxLon, maxLat, datasetId);
    }

    public List<ZoneTerrainGeometry> queryZoneGeometriesForTerrain(UUID farmId) {
        return jdbc.query("""
                select z.id, z.code, z.name, sfv.id as sfv_id,
                       ST_AsText(sfv.geom) as wkt, sfv.centroid_lon, sfv.centroid_lat
                  from zones z
                  join spatial_feature_versions sfv
                    on sfv.farm_id = z.farm_id and sfv.subject_type = 'zone'
                   and sfv.subject_id = z.id and sfv.is_current = true
                 where z.farm_id = ?
                 order by z.code
                """, (rs, i) -> new ZoneTerrainGeometry(
                rs.getObject("id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getObject("sfv_id", UUID.class),
                rs.getString("wkt"),
                rs.getBigDecimal("centroid_lon"),
                rs.getBigDecimal("centroid_lat")
        ), farmId);
    }

    public void demoteCurrentZoneTerrainStat(UUID farmId, UUID zoneId) {
        jdbc.update("""
                update zone_terrain_stats
                   set is_current = false
                 where farm_id = ? and zone_id = ? and is_current = true
                """, farmId, zoneId);
    }

    public Optional<ClaimedRun> claimNextQueuedTerrainRun() {
        return jdbc.query("""
                select id, farm_id
                  from spatial_processing_runs
                 where pipeline_key = 'terrain_zonal_v1'
                   and (
                       status = 'queued'
                       or (status = 'running' and coalesce(started_at, updated_at, created_at) < now() - interval '15 minutes')
                   )
                   and attempt_count < max_attempts
                 order by created_at asc
                 for update skip locked
                 limit 1
                """, rs -> rs.next()
                ? Optional.of(new ClaimedRun(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)))
                : Optional.empty());
    }

    public record ZoneTerrainGeometry(
            UUID zoneId,
            String code,
            String name,
            UUID featureVersionId,
            String wkt,
            BigDecimal centroidLon,
            BigDecimal centroidLat
    ) {}

    public record ClaimedRun(UUID runId, UUID farmId) {}

    // ------------------------------------------------------------------ Phase 5: satellite & vegetation indices

    public void demoteLatestVegetationIndex(UUID farmId, UUID zoneId, LocalDate observationDate) {
        jdbc.update("""
                update vegetation_index_results
                   set is_latest = false
                 where farm_id = ? and zone_id = ? and observation_date = ? and is_latest = true
                """, farmId, zoneId, observationDate);
    }

    public Optional<ClaimedRun> claimNextQueuedSatelliteRun() {
        return jdbc.query("""
                select id, farm_id
                  from spatial_processing_runs
                 where pipeline_key = 'sentinel2_indices_v1'
                   and (
                       status = 'queued'
                       or (status = 'running' and coalesce(started_at, updated_at, created_at) < now() - interval '15 minutes')
                   )
                   and attempt_count < max_attempts
                 order by created_at asc
                 for update skip locked
                 limit 1
                """, rs -> rs.next()
                ? Optional.of(new ClaimedRun(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)))
                : Optional.empty());
    }

    public List<LocalDate> listAvailableSatelliteDates(UUID farmId) {
        return jdbc.query("""
                select distinct observation_date
                  from vegetation_index_results
                 where farm_id = ? and is_latest = true
                 order by observation_date desc
                """, (rs, i) -> rs.getDate(1).toLocalDate(), farmId);
    }

    // ------------------------------------------------------------------ Phase 6: Farm Digital Twin

    public List<DigitalTwinZoneRow> queryDigitalTwinZoneSnapshots(UUID farmId, LocalDate asOfDate) {
        OffsetDateTime asOfEndTs = asOfDate.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC).minusNanos(1000);
        String sql = """
                select z.id as zone_id, z.code, z.name, b.code as block_code, z.area_m2,
                       sfv.id as sfv_id, sfv.version as geom_version, sfv.area_m2 as gis_area_m2,
                       sfv.centroid_lon, sfv.centroid_lat, ST_AsGeoJSON(sfv.geom) as geojson,
                       bat.crop_code, bat.stage as crop_stage, bat.status as batch_status,
                       snap.run_id as snap_run_id, snap.snapshot_date, snap.water_status, snap.opening_mm, snap.closing_mm,
                       snap.planned_irrigation_mm, snap.actual_irrigation_mm, snap.effective_irrigation_mm,
                       fr.rainfall_mm, fr.temp_max_c, fr.et0_mm,
                       coalesce(al.alert_count, 0) as active_alert_count,
                       ter.elevation_mean_m, ter.slope_mean_deg, ter.slope_class,
                       ter.drainage_class, ter.runoff_risk_class,
                       sat.observation_date as sat_date, sat.observation_quality as sat_quality,
                       sat.ndvi_mean, sat.ndwi_mean, sat.evi_mean, sat.suggested_f_cover,
                       coalesce(dev.device_count, 0) as attached_device_count
                  from zones z
                  left join blocks b on b.id = z.block_id and b.farm_id = z.farm_id
                  left join lateral (
                      select id, version, area_m2, centroid_lon, centroid_lat, geom
                        from spatial_feature_versions v
                       where v.farm_id = z.farm_id and v.subject_type = 'zone' and v.subject_id = z.id
                         and v.valid_during @> ?::timestamptz
                       order by v.version desc
                       limit 1
                  ) sfv on true
                  left join lateral (
                      select cp.code as crop_code, bt.stage, bt.status
                        from batches bt
                        join crop_profile_versions cpv on cpv.id = bt.crop_profile_version_id
                        join crop_profiles cp on cp.id = cpv.crop_profile_id
                       where bt.farm_id = z.farm_id and bt.zone_id = z.id
                         and bt.status in ('active', 'closed')
                         and bt.period @> ?::date
                       order by bt.start_date desc
                       limit 1
                  ) bat on true
                  left join lateral (
                      select run_id, snapshot_date, water_status, opening_mm, closing_mm,
                             planned_irrigation_mm, actual_irrigation_mm, effective_irrigation_mm
                        from water_balance_snapshots w
                       where w.farm_id = z.farm_id and w.zone_id = z.id
                         and w.is_latest_accepted = true
                         and w.snapshot_date <= ?::date
                       order by w.snapshot_date desc
                       limit 1
                  ) snap on true
                  left join lateral (
                      select rainfall_mm, temp_max_c, et0_mm
                        from field_readings r
                       where r.farm_id = z.farm_id and r.zone_id = z.id
                         and r.is_current = true
                         and r.reading_date <= ?::date
                       order by r.reading_date desc
                       limit 1
                  ) fr on true
                  left join lateral (
                      select count(*)::int as alert_count
                        from anomaly_alerts a
                       where a.farm_id = z.farm_id and a.zone_id = z.id
                         and a.code not like 'HARVEST\\_%'
                         and a.first_seen_date <= ?::date
                         and (a.status in ('OPEN', 'ACKNOWLEDGED') or a.last_seen_date >= ?::date)
                  ) al on true
                  left join lateral (
                      select t.elevation_mean_m, t.slope_mean_deg, t.slope_class, t.drainage_class, t.runoff_risk_class
                        from zone_terrain_stats t
                        join spatial_processing_runs r on r.id = t.run_id and r.farm_id = t.farm_id
                       where t.farm_id = z.farm_id and t.zone_id = z.id
                         and coalesce(r.finished_at, t.created_at) <= ?::timestamptz
                       order by coalesce(r.finished_at, t.created_at) desc, t.created_at desc
                       limit 1
                  ) ter on true
                  left join lateral (
                      select observation_date, observation_quality, ndvi_mean, ndwi_mean, evi_mean, suggested_f_cover
                        from vegetation_index_results v
                       where v.farm_id = z.farm_id and v.zone_id = z.id
                         and v.is_latest = true
                         and v.observation_date <= ?::date
                       order by v.observation_date desc
                       limit 1
                  ) sat on true
                  left join lateral (
                      select count(distinct da.device_id)::int as device_count
                        from device_attachments da
                        join devices d on d.id = da.device_id and d.farm_id = da.farm_id
                       where da.farm_id = z.farm_id
                         and da.target_type = 'zone'
                         and da.target_id = z.id
                         and d.status = 'active'
                         and da.valid_during @> ?::timestamptz
                  ) dev on true
                 where z.farm_id = ?
                 order by z.code
                """;

        return jdbc.query(sql, (rs, i) -> {
            String rawGeo = rs.getString("geojson");
            java.sql.Date snapDate = rs.getDate("snapshot_date");
            java.sql.Date satDate = rs.getDate("sat_date");
            return new DigitalTwinZoneRow(
                    rs.getObject("zone_id", UUID.class),
                    rs.getString("code"),
                    rs.getString("name"),
                    rs.getString("block_code"),
                    rs.getBigDecimal("area_m2"),
                    rs.getBigDecimal("gis_area_m2"),
                    rs.getObject("sfv_id", UUID.class),
                    rs.getObject("geom_version", Integer.class),
                    rs.getBigDecimal("centroid_lon"),
                    rs.getBigDecimal("centroid_lat"),
                    rawGeo != null ? parseJsonMap(rawGeo) : null,
                    rs.getString("crop_code"),
                    rs.getString("crop_stage"),
                    rs.getString("batch_status"),
                    rs.getObject("snap_run_id", UUID.class),
                    snapDate != null ? snapDate.toLocalDate() : null,
                    rs.getString("water_status"),
                    rs.getBigDecimal("opening_mm"),
                    rs.getBigDecimal("closing_mm"),
                    rs.getBigDecimal("planned_irrigation_mm"),
                    rs.getBigDecimal("actual_irrigation_mm"),
                    rs.getBigDecimal("effective_irrigation_mm"),
                    rs.getBigDecimal("rainfall_mm"),
                    rs.getBigDecimal("temp_max_c"),
                    rs.getBigDecimal("et0_mm"),
                    rs.getInt("active_alert_count"),
                    rs.getBigDecimal("elevation_mean_m"),
                    rs.getBigDecimal("slope_mean_deg"),
                    rs.getString("slope_class"),
                    rs.getString("drainage_class"),
                    rs.getString("runoff_risk_class"),
                    satDate != null ? satDate.toLocalDate() : null,
                    rs.getString("sat_quality"),
                    rs.getBigDecimal("ndvi_mean"),
                    rs.getBigDecimal("ndwi_mean"),
                    rs.getBigDecimal("evi_mean"),
                    rs.getBigDecimal("suggested_f_cover"),
                    rs.getInt("attached_device_count")
            );
        }, asOfEndTs, asOfDate, asOfDate, asOfDate, asOfDate, asOfDate, asOfEndTs, asOfDate, asOfEndTs, farmId);
    }

    public List<DigitalTwinTimelineEventDto> queryDigitalTwinTimeline(UUID farmId) {
        String sql = """
                select event_date, category, subject_code, event_code, detail from (
                    select (lower(v.valid_during) at time zone 'UTC')::date as event_date,
                           'geometry' as category,
                           coalesce(z.code, v.subject_type) as subject_code,
                           v.source_type as event_code,
                           ('v' || v.version || ' ' || v.geom_type) as detail
                      from spatial_feature_versions v
                      left join zones z on v.subject_type = 'zone' and z.id = v.subject_id and z.farm_id = v.farm_id
                     where v.farm_id = ?
                    union all
                    select b.start_date, 'crop', z.code, b.status,
                           (cp.code || ' (' || b.stage || ')')
                      from batches b
                      join zones z on z.id = b.zone_id and z.farm_id = b.farm_id
                      join crop_profile_versions cpv on cpv.id = b.crop_profile_version_id
                      join crop_profiles cp on cp.id = cpv.crop_profile_id
                     where b.farm_id = ?
                    union all
                    select w.snapshot_date, 'flora', z.code, coalesce(w.water_status, 'incomplete'),
                           coalesce(w.closing_mm::text || ' mm', 'missing')
                      from water_balance_snapshots w
                      join zones z on z.id = w.zone_id and z.farm_id = w.farm_id
                     where w.farm_id = ? and w.is_latest_accepted = true
                    union all
                    select s.observation_date, 'satellite', s.scene_id, s.processing_status,
                           (s.satellite || ' ' || coalesce(s.cloud_cover_pct::text || '% cloud', ''))
                      from satellite_observations s
                     where s.farm_id = ?
                    union all
                    select (r.finished_at at time zone 'UTC')::date, 'terrain', r.pipeline_key, r.status,
                           coalesce(r.result_summary->>'datasetCode', '')
                      from spatial_processing_runs r
                     where r.farm_id = ? and r.pipeline_key = 'terrain_zonal_v1' and r.status = 'completed'
                       and r.finished_at is not null
                    union all
                    select a.first_seen_date, 'alert', z.code, a.code, a.severity
                      from anomaly_alerts a
                      join zones z on z.id = a.zone_id and z.farm_id = a.farm_id
                     where a.farm_id = ? and a.code not like 'HARVEST\\_%'
                ) ev
                where event_date is not null
                order by event_date desc, category asc, subject_code asc
                limit 60
                """;
        return jdbc.query(sql, (rs, i) -> new DigitalTwinTimelineEventDto(
                rs.getDate(1).toLocalDate(),
                rs.getString(2),
                rs.getString(3),
                rs.getString(4),
                rs.getString(5)
        ), farmId, farmId, farmId, farmId, farmId, farmId);
    }

    public record DigitalTwinZoneRow(
            UUID zoneId,
            String code,
            String name,
            String blockCode,
            BigDecimal areaM2,
            BigDecimal gisAreaM2,
            UUID featureVersionId,
            Integer geometryVersion,
            BigDecimal centroidLon,
            BigDecimal centroidLat,
            Map<String, Object> geometry,
            String cropCode,
            String cropStage,
            String batchStatus,
            UUID runId,
            LocalDate snapshotDate,
            String waterStatus,
            BigDecimal openingMm,
            BigDecimal closingMm,
            BigDecimal plannedIrrigationMm,
            BigDecimal actualIrrigationMm,
            BigDecimal effectiveIrrigationMm,
            BigDecimal rainfallMm,
            BigDecimal tempMaxC,
            BigDecimal et0Mm,
            int activeAlertCount,
            BigDecimal elevationMeanM,
            BigDecimal slopeMeanDeg,
            String slopeClass,
            String drainageClass,
            String runoffRiskClass,
            LocalDate satelliteDate,
            String satelliteQuality,
            BigDecimal ndviMean,
            BigDecimal ndwiMean,
            BigDecimal eviMean,
            BigDecimal suggestedFCover,
            int attachedDeviceCount
    ) {}
}
