package com.bumi.agropastura.platform.jobs;

import com.bumi.agropastura.engine.modules.fauna.FaunaStockingModule;
import com.bumi.agropastura.engine.modules.fauna.FaunaThiModule;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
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
 * pens and the stocking of every pen for yesterday, once each.
 */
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
            ZoneId tz = ZoneId.of(farm.getTimezone());
            ZonedDateTime local = now.atZone(tz);
            LocalDate today = local.toLocalDate(), yesterday = today.minusDays(1);

            for (UUID pen : climatePens(farm, now, now.plusMillis(1))) enqueue(farm, FaunaThiModule.KEY, pen, today);
            if (local.toLocalTime().isBefore(YESTERDAY_FROM)) continue;
            Instant dayStart = yesterday.atStartOfDay(tz).toInstant(), dayEnd = today.atStartOfDay(tz).toInstant();
            for (UUID pen : climatePens(farm, dayStart, dayEnd)) once(farm, FaunaThiModule.KEY, pen, yesterday, dayEnd);
            for (UUID pen : jdbc.queryForList("select id from livestock_pens where farm_id = ?", UUID.class,
                    farm.getId())) {
                once(farm, FaunaStockingModule.KEY, pen, yesterday, dayEnd);
            }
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

    /** A closed day is scheduled once: only a job created after that day ended counts as its final run. */
    private void once(Farm farm, String module, UUID pen, LocalDate date, Instant dayEnd) {
        Integer done = jdbc.queryForObject("select count(*) from calc_jobs where reason = ? and module_key = ?"
                        + " and subject_id = ? and period_date = ? and created_at >= ?", Integer.class,
                REASON, module, pen, date, Timestamp.from(dayEnd));
        if (done == 0) enqueue(farm, module, pen, date);
    }

    private void enqueue(Farm farm, String module, UUID pen, LocalDate date) {
        queue.enqueue(new JobRequest(farm.getId(), module, "herd_pen", pen, date, date, REASON));
    }
}
