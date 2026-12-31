package com.bumi.agropastura.platform.jobs;

import com.bumi.agropastura.ops.WorkerRun;
import com.bumi.agropastura.engine.modules.harvest.BlockModule;
import com.bumi.agropastura.engine.modules.harvest.TripModule;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.harvest.HarvestJobs;
import com.bumi.agropastura.mapper.FarmMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Once per farm-local day, after 01:00 like the nightly water job:
 * <ul>
 *   <li>hydraulics.capacity for today, for farms with plans today or a live capacity alert (to close passed days);</li>
 *   <li>hydraulics.line for yesterday, for lines with a flow meter (a day on which nothing ran is skipped);</li>
 *   <li>flora.salinity for yesterday, for active zones with a crop and a soil test or a tested irrigation water;</li>
 *   <li>flora.npk for yesterday, for every active zone;</li>
 *   <li>harvest.block for today, for zones with harvest records since the start date or a live harvest alert;</li>
 *   <li>harvest.trip for the load date, for loads with a live harvest alert, without a mill ticket, or not yet
 *       calculated from their current records.</li>
 * </ul>
 */
@Slf4j
@Service
public class FieldModuleScheduler {

    private static final String REASON = "scheduled";
    private static final LocalTime START = LocalTime.of(1, 0);

    private final FarmMapper farms;
    private final JobQueue queue;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final HarvestJobs harvest;
    private final boolean enabled;

    public FieldModuleScheduler(FarmMapper farms, JobQueue queue, JdbcTemplate jdbc, Clock clock,
                                HarvestJobs harvest, @Value("${bumi.jobs.enabled:true}") boolean enabled) {
        this.farms = farms;
        this.queue = queue;
        this.jdbc = jdbc;
        this.clock = clock;
        this.harvest = harvest;
        this.enabled = enabled;
    }

    @Scheduled(cron = "0 */15 * * * *")
    public void scheduled() {
        if (enabled) tick();
    }

    /** @return number of jobs enqueued */
    public int tick() {
        int count = 0;
        for (Farm farm : farms.selectList(null)) {
            try {
                count += tickFarm(farm);
            } catch (RuntimeException e) {
                WorkerRun.failed(e);
                log.error("field modules of farm {} failed", farm.getId(), e);
            }
        }
        if (count > 0) log.info("field modules: enqueued {} jobs", count);
        return count;
    }

    private int tickFarm(Farm farm) {
        ZoneId tz = ZoneId.of(farm.getTimezone());
        ZonedDateTime local = clock.instant().atZone(tz);
        if (local.toLocalTime().isBefore(START)) return 0;
        LocalDate yesterday = local.toLocalDate().minusDays(1);
        Timestamp todayStart = Timestamp.from(local.toLocalDate().atStartOfDay(tz).toInstant());
        int count = 0;
        if (hasPlanToCheck(farm.getId(), Date.valueOf(local.toLocalDate())))
            count += once(farm, "hydraulics.capacity", "farm", List.of(farm.getId()), local.toLocalDate(), todayStart);
        count += once(farm, "hydraulics.line", "irrigation_line", meteredLines(farm.getId(),
                Timestamp.from(yesterday.atStartOfDay(tz).toInstant()), todayStart), yesterday, todayStart);
        count += once(farm, "flora.salinity", "zone", salinityZones(farm.getId(), Date.valueOf(yesterday)), yesterday,
                todayStart);
        count += once(farm, "flora.npk", "zone", activeZones(farm.getId()), yesterday, todayStart);
        count += harvestJobs(farm, local.toLocalDate(), todayStart);
        return count;
    }

    /** A missing ticket or uncollected fruit shows up with time alone, so no saved record would trigger the run. */
    private int harvestJobs(Farm farm, LocalDate today, Timestamp since) {
        LocalDate start = harvest.startDate(farm.getId());
        if (start == null) return 0;
        int count = once(farm, BlockModule.KEY, "zone", List.copyOf(harvest.zonesToRun(farm.getId(), start)),
                today, since);
        for (var trips : harvest.tripsToRun(farm.getId(), start).entrySet()) {
            count += once(farm, TripModule.KEY, "truck_load", trips.getValue(), trips.getKey(), since);
        }
        return count;
    }

    private boolean hasPlanToCheck(UUID farm, Date today) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (select 1 from irrigation_plans where farm_id = ? and status = 'planned'
                               and planned_depth_mm > 0 and plan_date in (?, ?::date - 1))
                    or exists (select 1 from anomaly_alerts a join calculation_runs r on r.id = a.opened_by_run_id
                               where r.farm_id = ? and r.module = 'hydraulics.capacity'
                                 and a.status in ('OPEN', 'ACKNOWLEDGED'))""", Boolean.class, farm, today, today, farm));
    }

    private List<UUID> meteredLines(UUID farm, Timestamp from, Timestamp to) {
        return jdbc.queryForList("""
                select distinct a.target_id from device_attachments a join devices d on d.id = a.device_id
                join device_type_versions v on v.id = d.device_type_version_id
                cross join lateral jsonb_array_elements(v.channels) ch
                where a.farm_id = ? and a.target_type = 'irrigation_line' and a.valid_during && tstzrange(?, ?)
                  and ch->>'channel' = 'flow_l_min' order by 1""", UUID.class, farm, from, to);
    }

    private List<UUID> salinityZones(UUID farm, Date day) {
        return jdbc.queryForList("""
                select z.id from zones z
                where z.farm_id = ? and z.is_active
                  and exists (select 1 from batches b where b.zone_id = z.id and b.status = 'active' and b.subarea_key = ''
                              and b.start_date <= ? and (b.end_date is null or b.end_date > ?))
                  and (exists (select 1 from soil_tests t where t.zone_id = z.id and t.sample_date <= ?
                               and t.ec_e_ds_m is not null)
                       or exists (select 1 from zone_irrigation_lines zl
                                  join irrigation_line_attribute_versions v on v.irrigation_line_id = zl.irrigation_line_id
                                  where zl.zone_id = z.id and v.effective_from <= ? and v.water_ec_ds_m is not null))
                order by z.code""", UUID.class, farm, day, day, day, day);
    }

    private List<UUID> activeZones(UUID farm) {
        return jdbc.queryForList("select id from zones where farm_id = ? and is_active order by code", UUID.class, farm);
    }

    /** One scheduled job per module, subject and day, counting only jobs created after the day's data was complete. */
    private int once(Farm farm, String module, String subjectType, List<UUID> subjects, LocalDate day, Timestamp since) {
        if (subjects.isEmpty()) return 0;
        Set<UUID> done = new HashSet<>(jdbc.queryForList("""
                select subject_id from calc_jobs where farm_id = ? and module_key = ? and period_date = ?
                  and subject_type = ? and reason = ? and created_at >= ?""", UUID.class,
                farm.getId(), module, Date.valueOf(day), subjectType, REASON, since));
        int count = 0;
        for (UUID subject : subjects) {
            if (!done.contains(subject)
                    && queue.enqueue(new JobRequest(farm.getId(), module, subjectType, subject, day, day, REASON))) count++;
        }
        return count;
    }
}
