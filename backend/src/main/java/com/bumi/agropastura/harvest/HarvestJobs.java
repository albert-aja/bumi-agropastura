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
import java.util.*;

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
        Number days = (Number) configs.resolveForFarm(TripModule.KEY, day, farmId).getConfig().get("independence_days");
        block(farmId, zoneId);
        tripsWithZone(farmId, zoneId, day, day.plusDays(days.longValue()));
    }

    /** An oil palm entry changes its zone (or every zone in its block if unplaced) and nearby trips. */
    public void palmHarvest(UUID farmId, UUID blockId, UUID zoneId, LocalDate harvestDate) {
        List<UUID> targets = zoneId != null
                ? List.of(zoneId)
                : jdbc.queryForList("select id from zones where farm_id = ? and block_id = ? and is_active = true",
                        UUID.class, farmId, blockId);
        Number days = (Number) configs.resolveForFarm(TripModule.KEY, harvestDate, farmId).getConfig().get("independence_days");
        LocalDate to = harvestDate.plusDays(days.longValue());
        for (UUID z : targets) {
            block(farmId, z);
            tripsWithZone(farmId, z, harvestDate, to);
        }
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

    /** Null when no start date was ever set: then nothing is calculated. */
    public LocalDate startDate(UUID farmId) {
        return jdbc.query("select start_date from harvest_settings where farm_id = ? order by created_at desc limit 1",
                rs -> rs.next() ? rs.getObject(1, LocalDate.class) : null, farmId);
    }

    /**
     * Every trip and zone with records since the start date, and every one with a live harvest alert: a later start
     * date excludes records, and only a new run closes what they raised. Nothing when no start date is set.
     */
    public void everything(UUID farmId) {
        LocalDate start = startDate(farmId);
        if (start == null) return;

        Set<UUID> trips = new LinkedHashSet<>(jdbc.queryForList(
                "select l.root_id from current_truck_loads l join farms f on f.id = l.farm_id"
                        + " where l.farm_id = ? and (l.loaded_at at time zone f.timezone)::date >= ?",
                UUID.class, farmId, start));
        trips.addAll(withLiveAlerts(farmId, TripModule.KEY));
        trips.forEach(root -> trip(farmId, root));

        zonesToRun(farmId, start).forEach(zone -> block(farmId, zone));
    }

    /**
     * Zones with a load, a harvest count, a non-bunch harvest report, an unplaced palm entry, or a write-off since
     * the start date, and zones with a live alert. A rejected write-off still counts here: its bunches wait again.
     */
    public Set<UUID> zonesToRun(UUID farmId, LocalDate start) {
        Set<UUID> zones = new LinkedHashSet<>(jdbc.queryForList("""
                        select r.zone_id from (
                            select x.farm_id, x.zone_id, (l.loaded_at at time zone f.timezone)::date as d
                              from current_truck_loads l join truck_load_lines x on x.load_id = l.id
                              join farms f on f.id = x.farm_id
                            union all
                            select farm_id, zone_id, harvest_date as d from current_harvest_counts
                            union all
                            select hr.farm_id, hr.zone_id, (hr.observed_at at time zone f.timezone)::date as d
                              from current_harvest_reports hr join farms f on f.id = hr.farm_id
                             where hr.uom <> 'bunch'
                            union all
                            select u.farm_id, z.id as zone_id, u.harvest_date as d
                              from unplaced_palm_harvests u
                              join zones z on z.block_id = u.block_id and z.farm_id = u.farm_id and z.is_active = true
                            union all
                            select w.farm_id, w.zone_id, (w.created_at at time zone f.timezone)::date as d
                              from harvest_write_offs w join farms f on f.id = w.farm_id
                        ) r
                        where r.farm_id = ? and r.d >= ?
                        group by r.zone_id""",
                UUID.class, farmId, start));
        zones.addAll(withLiveAlerts(farmId, BlockModule.KEY));
        return zones;
    }

    /**
     * The trips the daily run looks at again, by the date they are calculated for: those with a live alert, and current
     * loads since the start date that have no ticket or whose latest accepted result was not made from the current load
     * and ticket, because the job queued on saving was lost or failed. The result's input refs are compared, not times:
     * a job that runs while a record is still being saved is newer than the record, yet never saw it.
     */
    public Map<LocalDate, List<UUID>> tripsToRun(UUID farmId, LocalDate start) {
        Map<LocalDate, List<UUID>> byDay = new TreeMap<>();
        jdbc.query("""
                select o.id, (o.loaded_at at time zone f.timezone)::date
                  from truck_loads o join farms f on f.id = o.farm_id
                 where o.farm_id = ? and o.id = o.root_id and (
                       exists (select 1 from anomaly_alerts a join calculation_runs r on r.id = a.opened_by_run_id
                                where a.farm_id = o.farm_id and a.status in ('OPEN', 'ACKNOWLEDGED')
                                  and r.module = ? and r.subject_id = o.id)
                    or exists (select 1 from current_truck_loads l
                                 left join current_mill_tickets t on t.load_root_id = l.root_id
                                where l.root_id = o.id and (l.loaded_at at time zone f.timezone)::date >= ?
                                  and (t.id is null or not exists (
                                       select 1 from calculation_results c
                                         join run_input_refs x on x.run_id = c.run_id and x.ref_id = l.id
                                         join run_input_refs y on y.run_id = c.run_id and y.ref_id = t.id
                                        where c.module_key = ? and c.subject_type = 'truck_load' and c.subject_id = o.id
                                          and c.is_latest_accepted))))
                 order by o.id""", rs -> {
            byDay.computeIfAbsent(rs.getObject(2, LocalDate.class), d -> new ArrayList<>())
                    .add(rs.getObject(1, UUID.class));
        }, farmId, TripModule.KEY, start, TripModule.KEY);
        return byDay;
    }

    /** Subjects of one harvest module with an open or acknowledged alert. */
    public List<UUID> withLiveAlerts(UUID farmId, String module) {
        return jdbc.queryForList("select distinct r.subject_id from anomaly_alerts a"
                        + " join calculation_runs r on r.id = a.opened_by_run_id"
                        + " where a.farm_id = ? and a.status in ('OPEN', 'ACKNOWLEDGED') and r.module = ?",
                UUID.class, farmId, module);
    }

    LocalDate today(UUID farmId) {
        String timezone = jdbc.queryForObject("select timezone from farms where id = ?", String.class, farmId);
        return LocalDate.now(clock.withZone(ZoneId.of(timezone)));
    }

    private void enqueue(UUID farmId, String module, String subjectType, UUID subjectId, LocalDate day) {
        queue.enqueue(new JobRequest(farmId, module, subjectType, subjectId, day, day, REASON));
    }
}
