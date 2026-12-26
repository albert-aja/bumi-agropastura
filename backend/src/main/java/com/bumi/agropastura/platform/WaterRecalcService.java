package com.bumi.agropastura.platform;

import com.bumi.agropastura.platform.jobs.CascadeService;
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
 * inside the cascade window is queued. Days past the window are reported here with RECALC_WINDOW_EXCEEDED: the last
 * queued job would only report them if its own result changed.
 */
@Service
public class WaterRecalcService {

    private static final String MODULE = "water_balance";

    private final JdbcTemplate jdbc;
    private final JobQueue queue;
    private final ConfigResolver configs;
    private final CascadeService cascade;
    private final int maxDays;

    public WaterRecalcService(JdbcTemplate jdbc, JobQueue queue, ConfigResolver configs, CascadeService cascade,
                              @Value("${bumi.jobs.max-cascade-days:60}") int maxDays) {
        this.jdbc = jdbc;
        this.queue = queue;
        this.configs = configs;
        this.cascade = cascade;
        this.maxDays = maxDays;
    }

    public void enqueueFrom(UUID farmId, UUID zoneId, LocalDate effectiveFrom) {
        // a running job counts too: it may already have read the old attribute
        List<LocalDate> days = jdbc.queryForList("""
                select calc_date from calculation_runs
                where zone_id = ? and module = 'water_balance' and module_version = 2 and calc_date >= ?
                union
                select period_date from calc_jobs
                where module_key = 'water_balance' and subject_type = 'zone' and subject_id = ? and period_date >= ?
                  and status in ('pending', 'running')
                order by 1""", LocalDate.class, zoneId, effectiveFrom, zoneId, effectiveFrom).stream()
                .filter(d -> configs.resolveForFarm(MODULE, d, farmId).getModuleVersion() == 2).toList();
        if (days.isEmpty()) return;
        LocalDate origin = days.get(0), lastInWindow = origin.plusDays(maxDays);
        for (LocalDate d : days) {
            if (d.isAfter(lastInWindow)) {
                cascade.reportWindowExceeded(zoneId, MODULE, origin, d, maxDays);
                break;
            }
            queue.enqueue(new JobRequest(farmId, MODULE, "zone", zoneId, d, origin, "late_data"));
        }
    }
}
