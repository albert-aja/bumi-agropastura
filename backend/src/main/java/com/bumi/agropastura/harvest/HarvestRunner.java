package com.bumi.agropastura.harvest;

import com.bumi.agropastura.engine.modules.harvest.BlockModule;
import com.bumi.agropastura.engine.modules.harvest.TripModule;
import com.bumi.agropastura.service.ModuleRunRecorder;
import com.bumi.agropastura.service.ModuleRunRecorder.AlertScope;
import com.bumi.agropastura.service.ModuleRunRecorder.Day;
import com.bumi.agropastura.service.ModuleRunRecorder.Prepared;
import com.bumi.agropastura.service.ModuleRunner;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/**
 * Loads the current records for harvest.trip@1 (subject: the load's root id) and harvest.block@1 (subject: zone).
 * Records before the start date are ignored; without a start date nothing runs.
 */
@Service
@RequiredArgsConstructor
public class HarvestRunner implements ModuleRunner {

    private final ModuleRunRecorder recorder;
    private final JdbcTemplate jdbc;
    private final HarvestJobs jobs;
    private final Clock clock;

    @Override
    public String subjectType(String moduleKey) {
        if (TripModule.KEY.equals(moduleKey)) return "truck_load";
        return BlockModule.KEY.equals(moduleKey) ? "zone" : null;
    }

    @Override
    public ModuleRunRecorder.Outcome run(String key, UUID farmId, UUID subjectId, LocalDate date, String idempotencyKey,
                                         UUID requestedBy) {
        return recorder.run(new ModuleRunRecorder.Request(key, farmId, subjectType(key), subjectId, date,
                // a phone clock a little ahead can date a load just past midnight: that day has not started here yet
                idempotencyKey, requestedBy, TripModule.KEY.equals(key)), day -> {
            LocalDate start = jobs.startDate(farmId);
            if (start == null) return null;
            return TripModule.KEY.equals(key) ? trip(farmId, subjectId, start, day)
                    : block(farmId, subjectId, start, day);
        });
    }

    // ------------------------------------------------------------------ trip

    private record Load(UUID id, Instant loadedAt) {}

    private record Ticket(UUID id, double netKg, Instant weighedAt) {}

    private Prepared trip(UUID farmId, UUID root, LocalDate start, Day day) {
        Load load = jdbc.query("select id, loaded_at from current_truck_loads where farm_id = ? and root_id = ?",
                        (rs, i) -> new Load(rs.getObject("id", UUID.class), rs.getTimestamp("loaded_at").toInstant()),
                        farmId, root)
                .stream().findFirst().orElse(null);
        LocalDate loadDay = load == null ? null : LocalDate.ofInstant(load.loadedAt(), day.tz());
        boolean excluded = load != null && loadDay.isBefore(start);
        // an excluded load is only run to close what an earlier start date had raised for it
        if (excluded && !jobs.withLiveAlerts(farmId, TripModule.KEY).contains(root)) return null;
        if (excluded) day.provenance().put("excluded", "before_start_date");

        AlertScope scope = scope(null, root);
        Map<String, Object> config = day.config().getConfig();
        if (load == null || excluded) {
            return new Prepared(new TripModule(
                    new TripModule.Input(root, true, List.of(), null, 0, false, config)), scope, null);
        }
        day.ref("truck_load", load.id(), Map.of("rootId", root.toString()));

        Ticket ticket = jdbc.query("select id, net_kg, weighed_at from current_mill_tickets"
                                + " where farm_id = ? and load_root_id = ? order by created_at desc, id limit 1",
                        (rs, i) -> new Ticket(rs.getObject("id", UUID.class), rs.getDouble("net_kg"),
                                rs.getTimestamp("weighed_at").toInstant()), farmId, root)
                .stream().findFirst().orElse(null);
        if (ticket != null) {
            day.ref("mill_ticket", ticket.id(), Map.of("netKg", ticket.netKg()));
            // may be an old ticket used again; no alert code covers it, so it is only kept with the result
            if (ticket.weighedAt().isBefore(load.loadedAt())) day.provenance().put("weighedBeforeLoaded", true);
        }

        double hours = Duration.between(load.loadedAt(), clock.instant()).toSeconds() / 3600.0;
        long independenceDays = ((Number) config.get("independence_days")).longValue();
        LocalDate from = loadDay.minusDays(independenceDays);
        return new Prepared(new TripModule(new TripModule.Input(root, false, lines(load.id(), loadDay, day),
                ticket == null ? null : ticket.netKg(), hours,
                sameRecorder(farmId, root, load.id(), from.isBefore(start) ? start : from, loadDay), config)),
                scope, null);
    }

    /** Each line with the bunch weight in force on the load date; null when the block has none. */
    private List<TripModule.Line> lines(UUID loadId, LocalDate loadDay, Day day) {
        return jdbc.query("""
                select x.zone_id, z.code, x.bunches, w.id as weight_id, w.avg_kg
                  from truck_load_lines x join zones z on z.id = x.zone_id
                  left join lateral (select b.id, b.avg_kg from bunch_weights b
                                      where b.zone_id = x.zone_id and b.effective_from <= ?::date
                                      order by b.effective_from desc, b.created_at desc limit 1) w on true
                 where x.load_id = ? order by z.code""", (rs, i) -> {
            UUID weight = rs.getObject("weight_id", UUID.class);
            Double avgKg = weight == null ? null : rs.getDouble("avg_kg");
            if (weight != null) day.ref("bunch_weight", weight, Map.of("avgKg", avgKg));
            return new TripModule.Line(rs.getObject("zone_id", UUID.class), rs.getString("code"),
                    rs.getInt("bunches"), avgKg);
        }, loadDay.toString(), loadId);
    }

    /**
     * Did the person who first recorded the load also first record a harvest report of one of its blocks in the date
     * range? A correction stores the supervisor, so both sides are followed back to their original row.
     */
    private boolean sameRecorder(UUID farmId, UUID root, UUID loadId, LocalDate from, LocalDate to) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                with recursive chain as (
                    select r.corrects_id, r.recorded_by
                      from current_harvest_reports r join farms f on f.id = r.farm_id
                     where r.farm_id = ? and r.zone_id in (select zone_id from truck_load_lines where load_id = ?)
                       and (r.observed_at at time zone f.timezone)::date between ?::date and ?::date
                    union all
                    select p.corrects_id, p.recorded_by from chain c join harvest_reports p on p.id = c.corrects_id
                )
                select exists (select 1 from chain where corrects_id is null
                                  and recorded_by = (select recorded_by from truck_loads where id = ?))""",
                Boolean.class, farmId, loadId, from.toString(), to.toString(), root));
    }

    // ------------------------------------------------------------------ block

    private Prepared block(UUID farmId, UUID zoneId, LocalDate start, Day day) {
        Timestamp since = Timestamp.from(start.atStartOfDay(day.tz()).toInstant());
        String zone = day.tz().getId();
        SortedMap<LocalDate, Double> harvested = perDay("""
                select (observed_at at time zone ?)::date, sum(quantity) from current_harvest_reports
                 where farm_id = ? and zone_id = ? and uom = 'bunch' and observed_at >= ? group by 1""",
                zone, farmId, zoneId, since);
        SortedMap<LocalDate, Double> loaded = perDay("""
                select (l.loaded_at at time zone ?)::date, sum(x.bunches)
                  from current_truck_loads l join truck_load_lines x on x.load_id = l.id
                 where l.farm_id = ? and x.zone_id = ? and l.loaded_at >= ? group by 1""",
                zone, farmId, zoneId, since);
        SortedMap<LocalDate, Double> writtenOff = perDay("""
                select (created_at at time zone ?)::date, sum(bunches) from harvest_write_offs
                 where farm_id = ? and zone_id = ? and created_at >= ? group by 1""",
                zone, farmId, zoneId, since);
        Set<LocalDate> notCompared = new HashSet<>(jdbc.query("""
                select distinct (observed_at at time zone ?)::date from current_harvest_reports
                 where farm_id = ? and zone_id = ? and uom <> 'bunch' and observed_at >= ?""",
                (rs, i) -> rs.getObject(1, LocalDate.class), zone, farmId, zoneId, since));
        return new Prepared(new BlockModule(new BlockModule.Input(day.date(), harvested, loaded, writtenOff,
                notCompared, day.config().getConfig())), scope(zoneId, zoneId), null);
    }

    private SortedMap<LocalDate, Double> perDay(String sql, Object... args) {
        SortedMap<LocalDate, Double> days = new TreeMap<>();
        jdbc.query(sql, rs -> {
            days.put(rs.getObject(1, LocalDate.class), rs.getDouble(2));
        }, args);
        return days;
    }

    /** Keyed by subject, so loads and blocks never close each other's alerts. A trip alert has no zone. */
    private static AlertScope scope(UUID zoneId, UUID subjectId) {
        return new AlertScope(zoneId, true, false, false, Set.of(), d -> d, code -> subjectId + ":" + code);
    }
}
