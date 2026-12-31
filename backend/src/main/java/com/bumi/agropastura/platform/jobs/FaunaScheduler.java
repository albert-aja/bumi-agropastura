package com.bumi.agropastura.platform.jobs;

import com.bumi.agropastura.ops.WorkerRun;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule;
import com.bumi.agropastura.engine.modules.fauna.FaunaStockingModule;
import com.bumi.agropastura.engine.modules.fauna.FaunaThiModule;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.*;
import java.util.List;
import java.util.UUID;

/**
 * Every 15 minutes: THI of today for pens with a climate sensor. After 01:00 farm time: the closed THI day of those
 * pens, the stocking of every pen and the ration of every herd (with animals, or with a ration alert still open) for
 * yesterday, once each.
 */
@Slf4j
@Component
public class FaunaScheduler {

    private static final String REASON = "scheduled";
    private static final LocalTime YESTERDAY_FROM = LocalTime.of(1, 0);

    private final FarmMapper farms;
    private final JobQueue queue;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final boolean enabled;

    public FaunaScheduler(FarmMapper farms, JobQueue queue, JdbcTemplate jdbc, Clock clock,
                          @Value("${bumi.jobs.enabled:true}") boolean enabled) {
        this.farms = farms;
        this.queue = queue;
        this.jdbc = jdbc;
        this.clock = clock;
        this.enabled = enabled;
    }

    @Scheduled(cron = "30 */15 * * * *")
    public void scheduled() {
        if (enabled) tick();
    }

    public void tick() {
        Instant now = clock.instant();
        for (Farm farm : farms.selectList(null)) {
            try {
                tickFarm(farm, now);
            } catch (RuntimeException e) {
                WorkerRun.failed(e);
                log.error("fauna scheduler of farm {} failed", farm.getId(), e);
            }
        }
    }

    private void tickFarm(Farm farm, Instant now) {
        ZoneId tz = ZoneId.of(farm.getTimezone());
        ZonedDateTime local = now.atZone(tz);
        LocalDate today = local.toLocalDate(), yesterday = today.minusDays(1);

        for (UUID pen : climatePens(farm, now, now.plusMillis(1))) {
            enqueue(farm, FaunaThiModule.KEY, "herd_pen", pen, today);
        }
        if (local.toLocalTime().isBefore(YESTERDAY_FROM)) return;
        Instant dayStart = yesterday.atStartOfDay(tz).toInstant(), dayEnd = today.atStartOfDay(tz).toInstant();
        for (UUID pen : climatePens(farm, dayStart, dayEnd)) once(farm, FaunaThiModule.KEY, "herd_pen", pen, yesterday, dayEnd);
        for (UUID pen : jdbc.queryForList("select id from livestock_pens where farm_id = ?", UUID.class,
                farm.getId())) {
            once(farm, FaunaStockingModule.KEY, "herd_pen", pen, yesterday, dayEnd);
        }
        for (UUID herd : herds(farm, yesterday)) {
            once(farm, FaunaRationModule.KEY, "herd", herd, yesterday, dayEnd);
        }
    }

    /** Pens with a pen climate sensor attached at any time in [from, to). */
    private List<UUID> climatePens(Farm farm, Instant from, Instant to) {
        return jdbc.queryForList("""
                select distinct a.target_id from device_attachments a
                join devices d on d.id = a.device_id and d.status = 'active'
                join device_type_versions v on v.id = d.device_type_version_id
                join device_types t on t.id = v.device_type_id and t.code = 'PEN_CLIMATE'
                where a.farm_id = ? and a.target_type = 'herd_pen' and a.valid_during && tstzrange(?, ?)""",
                UUID.class, farm.getId(), Timestamp.from(from), Timestamp.from(to));
    }

    /** Herds with animals on the day, and emptied ones whose open ration alert still has to be closed. */
    private List<UUID> herds(Farm farm, LocalDate day) {
        return jdbc.queryForList("""
                select g.id from animal_groups g
                 where g.farm_id = ?
                   and (g.initial_head + coalesce((select sum(livestock_head_delta(e)) from livestock_events e
                          where e.group_id = g.id and livestock_day(e.farm_id, e.observed_at) <= ?), 0) > 0
                        or exists (select 1 from anomaly_alerts a join calculation_runs r on r.id = a.opened_by_run_id
                                    where a.farm_id = g.farm_id and a.status in ('OPEN', 'ACKNOWLEDGED')
                                      and r.module = ? and r.subject_id = g.id))""",
                UUID.class, farm.getId(), day, FaunaRationModule.KEY);
    }

    /** A closed day is scheduled once: only a job created after that day ended counts as its final run. */
    private void once(Farm farm, String module, String subject, UUID id, LocalDate date, Instant dayEnd) {
        Integer done = jdbc.queryForObject("select count(*) from calc_jobs where reason = ? and module_key = ?"
                        + " and subject_id = ? and period_date = ? and created_at >= ?", Integer.class,
                REASON, module, id, date, Timestamp.from(dayEnd));
        if (done == 0) enqueue(farm, module, subject, id, date);
    }

    private void enqueue(Farm farm, String module, String subject, UUID id, LocalDate date) {
        queue.enqueue(new JobRequest(farm.getId(), module, subject, id, date, date, REASON));
    }
}
