package com.bumi.agropastura.harvest;

import com.bumi.agropastura.engine.modules.harvest.BlockModule;
import com.bumi.agropastura.engine.modules.harvest.TripModule;
import com.bumi.agropastura.platform.ConfigResolver;
import com.bumi.agropastura.platform.jobs.JobQueue;
import com.bumi.agropastura.platform.jobs.JobRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/** Which calculations a changed harvest record makes stale. All dates are farm-local. */
@Service
@RequiredArgsConstructor
public class HarvestJobs {

    private static final String REASON = "late_data";

    private final JdbcTemplate jdbc;
    private final JobQueue queue;
    private final Clock clock;
    private final ConfigResolver configs;

    /** The period is the date of the original load, so a corrected {@code loaded_at} leaves no alert behind. */
    public void trip(UUID farmId, UUID loadRootId) {
        LocalDate day = jdbc.queryForObject("select (l.loaded_at at time zone f.timezone)::date from truck_loads l"
                + " join farms f on f.id = l.farm_id where l.farm_id = ? and l.id = ?",
                LocalDate.class, farmId, loadRootId);
        enqueue(farmId, TripModule.KEY, "truck_load", loadRootId, day);
    }

    public void block(UUID farmId, UUID zoneId) {
        enqueue(farmId, BlockModule.KEY, "zone", zoneId, today(farmId));
    }

    /** A harvest report, in any unit, changes its block, and whether the trips loaded just after it are independent. */
    public void harvestReport(UUID farmId, UUID zoneId, Instant observedAt) {
        String timezone = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        LocalDate day = LocalDate.ofInstant(observedAt, ZoneId.of(timezone));
        Number days = (Number) configs.resolve(TripModule.KEY, day).getConfig().get("independence_days");
        block(farmId, zoneId);
        tripsWithZone(farmId, zoneId, day, day.plusDays(days.longValue()));
    }

    /** Trips that carry the zone's fruit and whose current {@code loaded_at} date is in the range, ends included. */
    public void tripsWithZone(UUID farmId, UUID zoneId, LocalDate from, LocalDate toOrNull) {
        jdbc.queryForList("select distinct l.root_id from current_truck_loads l"
                        + " join farms f on f.id = l.farm_id"
                        + " join truck_load_lines x on x.load_id = l.id"
                        + " where l.farm_id = ? and x.zone_id = ?"
                        + " and (l.loaded_at at time zone f.timezone)::date >= ?"
                        + " and (?::date is null or (l.loaded_at at time zone f.timezone)::date <= ?::date)",
                        UUID.class, farmId, zoneId, from, toOrNull, toOrNull)
                .forEach(root -> trip(farmId, root));
    }

    /** Every trip and zone with records since the start date. Nothing when no start date is set. */
    public void everything(UUID farmId) {
        LocalDate start = jdbc.query("select start_date from harvest_settings where farm_id = ?"
                        + " order by created_at desc limit 1",
                rs -> rs.next() ? rs.getObject(1, LocalDate.class) : null, farmId);
        if (start == null) return;

        jdbc.queryForList("select l.root_id from current_truck_loads l join farms f on f.id = l.farm_id"
                        + " where l.farm_id = ? and (l.loaded_at at time zone f.timezone)::date >= ?",
                        UUID.class, farmId, start)
                .forEach(root -> trip(farmId, root));

        jdbc.queryForList("""
                        select r.zone_id from (
                            select x.farm_id, x.zone_id, l.loaded_at as at
                              from current_truck_loads l join truck_load_lines x on x.load_id = l.id
                            union all
                            select farm_id, zone_id, observed_at from current_harvest_reports where uom = 'bunch'
                            union all
                            select farm_id, zone_id, created_at from harvest_write_offs
                        ) r join farms f on f.id = r.farm_id
                        where r.farm_id = ? and (r.at at time zone f.timezone)::date >= ?
                        group by r.zone_id""",
                        UUID.class, farmId, start)
                .forEach(zone -> block(farmId, zone));
    }

    LocalDate today(UUID farmId) {
        String timezone = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        return LocalDate.now(clock.withZone(ZoneId.of(timezone)));
    }

    private void enqueue(UUID farmId, String module, String subjectType, UUID subjectId, LocalDate day) {
        queue.enqueue(new JobRequest(farmId, module, subjectType, subjectId, day, day, REASON));
    }
}
