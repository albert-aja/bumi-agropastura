package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.FarmBenchmarkDtos.FarmBenchmarkRowDto;
import com.bumi.agropastura.dto.FarmBenchmarkDtos.FarmTrendBucketDto;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Array;
import java.sql.Connection;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/**
 * Set-based SQL aggregations for multi-farm benchmarks and trends.
 * Uses PostgreSQL CTEs + {@code GROUP BY farm_id} so estates with &gt;25 farms execute in a single query.
 */
@Repository
@RequiredArgsConstructor
public class FarmBenchmarkDao {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal M2_PER_HA = BigDecimal.valueOf(10_000);
    private static final int SCALE = 2;
    private static final long STALE_AFTER_HOURS = 24;
    private static final DateTimeFormatter LABEL_FMT = DateTimeFormatter.ISO_LOCAL_DATE;

    private final JdbcTemplate jdbc;
    private final Clock clock;

    /**
     * One set-based SQL query computing normalized KPIs for all provided farms at {@code asOfDate}.
     * Zero per-farm loops: constant 1 DB round-trip whether 2 or 200 farms.
     * For the current day, sensor staleness uses the actual clock instant minus 24h (never UTC end-of-day)
     * so devices reporting in the prior evening do not falsely appear silent in the morning.
     */
    public List<FarmBenchmarkRowDto> queryBenchmark(List<UUID> farmIds, LocalDate asOfDate) {
        if (farmIds == null || farmIds.isEmpty()) return List.of();
        Instant now = clock.instant();
        LocalDate todayUtc = LocalDate.ofInstant(now, ZoneOffset.UTC);
        Instant asOfEnd = asOfDate.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant cutoffBase = asOfDate.isBefore(todayUtc) ? asOfEnd : now;
        Instant staleCutoff = cutoffBase.minusSeconds(STALE_AFTER_HOURS * 3600);

        String sql = """
                with farm_set as (
                    select f.id as farm_id, f.code as farm_code, f.name as farm_name
                      from farms f
                     where f.id = any(?::uuid[])
                ),
                zone_areas as (
                    select z.farm_id,
                           z.id as zone_id,
                           coalesce(sfv.area_m2, z.area_m2) as area_m2
                      from zones z
                      join farm_set fs on fs.farm_id = z.farm_id
                      left join lateral (
                          select v.area_m2
                            from spatial_feature_versions v
                           where v.farm_id = z.farm_id
                             and v.subject_type = 'zone'
                             and v.subject_id = z.id
                             and v.valid_during @> ?::timestamptz
                           order by v.version desc
                           limit 1
                      ) sfv on true
                ),
                zone_agg as (
                    select farm_id,
                           count(*)::int as zone_count,
                           sum(area_m2) as total_area_m2
                      from zone_areas
                     group by farm_id
                ),
                latest_snaps as (
                    select distinct on (w.farm_id, w.zone_id)
                           w.farm_id,
                           w.zone_id,
                           w.water_status,
                           w.acceptance_status
                      from water_balance_snapshots w
                      join farm_set fs on fs.farm_id = w.farm_id
                     where w.snapshot_date <= ?::date
                       and (w.is_latest_accepted = true or w.acceptance_status = 'incomplete')
                     order by w.farm_id, w.zone_id, w.snapshot_date desc,
                              (w.is_latest_accepted) desc
                ),
                snap_agg as (
                    select farm_id,
                           count(*) filter (where water_status is not null)::int as with_water_count,
                           count(*) filter (where water_status in ('STRESS', 'CRITICAL'))::int as stressed_count,
                           count(*) filter (where acceptance_status = 'accepted')::int as accepted_count
                      from latest_snaps
                     group by farm_id
                ),
                alert_agg as (
                    select a.farm_id,
                           count(*)::int as active_alerts
                      from anomaly_alerts a
                      join farm_set fs on fs.farm_id = a.farm_id
                     where a.code not like 'HARVEST\\_%'
                       and a.first_seen_date <= ?::date
                       and (a.status in ('OPEN', 'ACKNOWLEDGED') or a.last_seen_date >= ?::date)
                     group by a.farm_id
                ),
                device_last as (
                    select d.farm_id,
                           d.id as device_id,
                           max(tr.received_at) as last_received_at
                      from devices d
                      join farm_set fs on fs.farm_id = d.farm_id
                      left join telemetry_readings tr
                             on tr.farm_id = d.farm_id
                            and tr.device_id = d.id
                            and tr.received_at <= ?::timestamptz
                     where d.status = 'active'
                     group by d.farm_id, d.id
                ),
                device_agg as (
                    select farm_id,
                           count(*)::int as total_devices,
                           count(*) filter (where last_received_at is null or last_received_at < ?::timestamptz)::int as stale_devices
                      from device_last
                     group by farm_id
                )
                select fs.farm_id,
                       fs.farm_code,
                       fs.farm_name,
                       coalesce(za.zone_count, 0) as zones,
                       za.total_area_m2,
                       coalesce(aa.active_alerts, 0) as active_alerts,
                       coalesce(sa.with_water_count, 0) as with_water_count,
                       coalesce(sa.stressed_count, 0) as stressed_count,
                       coalesce(sa.accepted_count, 0) as accepted_count,
                       coalesce(da.total_devices, 0) as total_devices,
                       coalesce(da.stale_devices, 0) as stale_devices
                  from farm_set fs
                  left join zone_agg za on za.farm_id = fs.farm_id
                  left join snap_agg sa on sa.farm_id = fs.farm_id
                  left join alert_agg aa on aa.farm_id = fs.farm_id
                  left join device_agg da on da.farm_id = fs.farm_id
                 order by fs.farm_code nulls last, fs.farm_name
                """;

        return jdbc.query(con -> {
            var ps = con.prepareStatement(sql);
            Array arr = uuidArray(con, farmIds);
            ps.setArray(1, arr);
            ps.setTimestamp(2, Timestamp.from(asOfEnd));
            ps.setDate(3, Date.valueOf(asOfDate));
            ps.setDate(4, Date.valueOf(asOfDate));
            ps.setDate(5, Date.valueOf(asOfDate));
            ps.setTimestamp(6, Timestamp.from(asOfEnd));
            ps.setTimestamp(7, Timestamp.from(staleCutoff));
            return ps;
        }, (rs, i) -> {
            int zones = rs.getInt("zones");
            BigDecimal areaM2 = rs.getBigDecimal("total_area_m2");
            BigDecimal areaHa = (areaM2 == null || zones == 0) ? null
                    : areaM2.divide(M2_PER_HA, 4, RoundingMode.HALF_UP).setScale(SCALE, RoundingMode.HALF_UP);
            int activeAlerts = rs.getInt("active_alerts");
            BigDecimal alertsPer100Ha = (areaHa == null || areaHa.signum() == 0) ? null
                    : BigDecimal.valueOf(activeAlerts).multiply(HUNDRED).divide(areaHa, SCALE, RoundingMode.HALF_UP);
            BigDecimal waterStressPct = pct(rs.getInt("stressed_count"), rs.getInt("with_water_count"));
            BigDecimal sensorStalenessPct = pct(rs.getInt("stale_devices"), rs.getInt("total_devices"));
            BigDecimal completenessPct = pct(rs.getInt("accepted_count"), zones);

            return new FarmBenchmarkRowDto(
                    rs.getObject("farm_id", UUID.class),
                    rs.getString("farm_code"),
                    rs.getString("farm_name"),
                    zones,
                    areaHa,
                    activeAlerts,
                    alertsPer100Ha,
                    waterStressPct,
                    sensorStalenessPct,
                    completenessPct
            );
        });
    }

    /**
     * One set-based SQL query returning weekly or seasonal trend buckets across all provided farms.
     */
    public List<FarmTrendBucketDto> queryTrends(List<UUID> farmIds, String granularity, LocalDate fromDate, LocalDate toDate) {
        if (farmIds == null || farmIds.isEmpty()) return List.of();
        String interval = "seasonal".equals(granularity) ? "3 months" : "1 week";
        // Safe allowlisted literal inlined so PostgreSQL matches SELECT and GROUP BY expressions.
        String truncUnit = "seasonal".equals(granularity) ? "quarter" : "week";
        Instant endExclusive = toDate.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);

        String sql = """
                with farm_set as (
                    select f.id as farm_id, f.code as farm_code, f.name as farm_name
                      from farms f
                     where f.id = any(?::uuid[])
                ),
                buckets as (
                    select d::date as bucket_start,
                           least((d + ?::interval - interval '1 day')::date, ?::date) as bucket_end
                      from generate_series(date_trunc('""" + truncUnit + """
                ', ?::date)::date, ?::date, ?::interval) d
                ),
                zone_agg as (
                    select z.farm_id,
                           count(*)::int as zone_count,
                           sum(coalesce(z.area_m2, 0)) as total_area_m2
                      from zones z
                      join farm_set fs on fs.farm_id = z.farm_id
                     group by z.farm_id
                ),
                snap_bucket as (
                    select w.farm_id,
                           date_trunc('""" + truncUnit + """
                ', w.snapshot_date)::date as bucket_start,
                           count(distinct w.zone_id) filter (where w.water_status is not null)::int as with_water_count,
                           count(distinct w.zone_id) filter (where w.water_status in ('STRESS', 'CRITICAL'))::int as stressed_count,
                           count(distinct w.zone_id) filter (where w.acceptance_status = 'accepted')::int as accepted_count
                      from water_balance_snapshots w
                      join farm_set fs on fs.farm_id = w.farm_id
                     where w.snapshot_date >= date_trunc('""" + truncUnit + """
                ', ?::date)::date
                       and w.snapshot_date <= ?::date
                     group by w.farm_id, date_trunc('""" + truncUnit + """
                ', w.snapshot_date)::date
                ),
                alert_bucket as (
                    select a.farm_id,
                           b.bucket_start,
                           count(*)::int as alert_count
                      from anomaly_alerts a
                      join farm_set fs on fs.farm_id = a.farm_id
                      join buckets b
                        on a.first_seen_date <= b.bucket_end
                       and coalesce(a.last_seen_date, a.first_seen_date) >= b.bucket_start
                     where a.code not like 'HARVEST\\_%'
                     group by a.farm_id, b.bucket_start
                ),
                device_totals as (
                    select d.farm_id,
                           count(*)::int as total_devices
                      from devices d
                      join farm_set fs on fs.farm_id = d.farm_id
                     where d.status = 'active'
                     group by d.farm_id
                ),
                device_active_bucket as (
                    select tr.farm_id,
                           date_trunc('""" + truncUnit + """
                ', tr.received_at)::date as bucket_start,
                           count(distinct tr.device_id)::int as active_devices
                      from telemetry_readings tr
                      join farm_set fs on fs.farm_id = tr.farm_id
                     where tr.received_at >= date_trunc('""" + truncUnit + """
                ', ?::date)::timestamptz
                       and tr.received_at < ?::timestamptz
                     group by tr.farm_id, date_trunc('""" + truncUnit + """
                ', tr.received_at)::date
                )
                select fs.farm_id,
                       fs.farm_code,
                       fs.farm_name,
                       b.bucket_start,
                       b.bucket_end,
                       coalesce(za.zone_count, 0) as zones,
                       za.total_area_m2,
                       coalesce(ab.alert_count, 0) as alert_count,
                       coalesce(sb.with_water_count, 0) as with_water_count,
                       coalesce(sb.stressed_count, 0) as stressed_count,
                       coalesce(sb.accepted_count, 0) as accepted_count,
                       coalesce(dt.total_devices, 0) as total_devices,
                       coalesce(dab.active_devices, 0) as active_devices
                  from farm_set fs
                 cross join buckets b
                  left join zone_agg za on za.farm_id = fs.farm_id
                  left join snap_bucket sb on sb.farm_id = fs.farm_id and sb.bucket_start = b.bucket_start
                  left join alert_bucket ab on ab.farm_id = fs.farm_id and ab.bucket_start = b.bucket_start
                  left join device_totals dt on dt.farm_id = fs.farm_id
                  left join device_active_bucket dab on dab.farm_id = fs.farm_id and dab.bucket_start = b.bucket_start
                 order by b.bucket_start asc, fs.farm_code nulls last, fs.farm_name
                """;

        return jdbc.query(con -> {
            var ps = con.prepareStatement(sql);
            ps.setArray(1, uuidArray(con, farmIds));
            ps.setString(2, interval);
            ps.setDate(3, Date.valueOf(toDate));
            ps.setDate(4, Date.valueOf(fromDate));
            ps.setDate(5, Date.valueOf(toDate));
            ps.setString(6, interval);
            ps.setDate(7, Date.valueOf(fromDate));
            ps.setDate(8, Date.valueOf(toDate));
            ps.setDate(9, Date.valueOf(fromDate));
            ps.setTimestamp(10, Timestamp.from(endExclusive));
            return ps;
        }, (rs, i) -> {
            LocalDate start = rs.getDate("bucket_start").toLocalDate();
            LocalDate end = rs.getDate("bucket_end").toLocalDate();
            int zones = rs.getInt("zones");
            BigDecimal areaM2 = rs.getBigDecimal("total_area_m2");
            BigDecimal areaHa = (areaM2 == null || areaM2.signum() == 0 || zones == 0) ? null
                    : areaM2.divide(M2_PER_HA, 4, RoundingMode.HALF_UP);
            BigDecimal alertsPer100Ha = areaHa == null ? null
                    : BigDecimal.valueOf(rs.getInt("alert_count")).multiply(HUNDRED).divide(areaHa, SCALE, RoundingMode.HALF_UP);
            BigDecimal waterStressPct = pct(rs.getInt("stressed_count"), rs.getInt("with_water_count"));
            int totalDevices = rs.getInt("total_devices");
            int activeDevices = rs.getInt("active_devices");
            BigDecimal sensorStalenessPct = totalDevices == 0 ? null
                    : pct(Math.max(0, totalDevices - activeDevices), totalDevices);
            BigDecimal completenessPct = pct(rs.getInt("accepted_count"), zones);

            String label = "seasonal".equals(granularity)
                    ? start.getYear() + "-Q" + (((start.getMonthValue() - 1) / 3) + 1)
                    : LABEL_FMT.format(start);

            return new FarmTrendBucketDto(
                    rs.getObject("farm_id", UUID.class),
                    rs.getString("farm_code"),
                    rs.getString("farm_name"),
                    start,
                    end,
                    label,
                    alertsPer100Ha,
                    waterStressPct,
                    sensorStalenessPct,
                    completenessPct
            );
        });
    }

    static BigDecimal pct(int numerator, int denominator) {
        if (denominator <= 0) return null;
        return BigDecimal.valueOf(numerator)
                .multiply(HUNDRED)
                .divide(BigDecimal.valueOf(denominator), SCALE, RoundingMode.HALF_UP);
    }

    private static Array uuidArray(Connection con, List<UUID> ids) throws java.sql.SQLException {
        return con.createArrayOf("uuid", ids.toArray(new UUID[0]));
    }
}
