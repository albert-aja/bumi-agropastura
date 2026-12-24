package com.bumi.agropastura.platform;

import com.bumi.agropastura.platform.jobs.JobQueue;
import com.bumi.agropastura.platform.jobs.JobRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * A back-dated versioned attribute (exposure, f_cover, f_w, EC_w) can change any later water_balance@2 day, also when
 * the first one stays the same, so the unchanged-result stop of the normal cascade is not enough: every calculated day
 * is queued, up to the cascade cap. The last job then cascades on (or raises RECALC_WINDOW_EXCEEDED) as usual.
 */
@Service
public class WaterRecalcService {

    private final JdbcTemplate jdbc;
    private final JobQueue queue;
    private final int maxDays;

    public WaterRecalcService(JdbcTemplate jdbc, JobQueue queue, @Value("${bumi.jobs.max-cascade-days:60}") int maxDays) {
        this.jdbc = jdbc;
        this.queue = queue;
        this.maxDays = maxDays;
    }

    public void enqueueFrom(UUID farmId, UUID zoneId, LocalDate effectiveFrom) {
        List<LocalDate> days = jdbc.queryForList("""
                select distinct calc_date from calculation_runs
                where zone_id = ? and module = 'water_balance' and module_version = 2 and calc_date >= ?
                order by calc_date limit ?""", LocalDate.class, zoneId, effectiveFrom, maxDays);
        for (LocalDate d : days) {
            if (d.isAfter(days.get(0).plusDays(maxDays))) break;
            queue.enqueue(new JobRequest(farmId, "water_balance", "zone", zoneId, d, days.get(0), "late_data"));
        }
    }
}
