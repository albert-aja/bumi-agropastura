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
 * Re-runs a subject module after a back-dated input that holds until the next version (soil test, line attribute):
 * every day the module already calculated from that date on is queued, up to the cascade window. Days past the window
 * are reported with RECALC_WINDOW_EXCEEDED. Days never calculated need nothing: the nightly job reads the new input.
 */
@Service
public class ModuleRecalcService {

    private final JdbcTemplate jdbc;
    private final JobQueue queue;
    private final CascadeService cascade;
    private final int maxDays;

    public ModuleRecalcService(JdbcTemplate jdbc, JobQueue queue, CascadeService cascade,
                               @Value("${bumi.jobs.max-cascade-days:60}") int maxDays) {
        this.jdbc = jdbc;
        this.queue = queue;
        this.cascade = cascade;
        this.maxDays = maxDays;
    }

    public void enqueueFrom(String module, String subjectType, UUID farmId, UUID subjectId, LocalDate from) {
        enqueue(module, subjectType, farmId, subjectId, from, true);
    }

    /** For planned days: those beyond the window are left to the daily run, so there is nothing to report. */
    public void enqueuePlannedFrom(String module, String subjectType, UUID farmId, UUID subjectId, LocalDate from) {
        enqueue(module, subjectType, farmId, subjectId, from, false);
    }

    private void enqueue(String module, String subjectType, UUID farmId, UUID subjectId, LocalDate from, boolean report) {
        // a running job counts too: it may already have read the old input
        List<LocalDate> days = jdbc.queryForList("""
                select calc_date from calculation_runs
                where module = ? and subject_type = ? and subject_id = ? and calc_date >= ?
                union
                select period_date from calc_jobs
                where module_key = ? and subject_type = ? and subject_id = ? and period_date >= ?
                  and status in ('pending', 'running')
                order by 1""", LocalDate.class, module, subjectType, subjectId, from, module, subjectType, subjectId, from);
        if (days.isEmpty()) return;
        LocalDate origin = days.get(0), lastInWindow = origin.plusDays(maxDays);
        for (LocalDate d : days) {
            if (d.isAfter(lastInWindow)) {
                if (report) cascade.reportWindowExceeded(farmId, "zone".equals(subjectType) ? subjectId : null, subjectId, module,
                        origin, d, maxDays);
                break;
            }
            queue.enqueue(new JobRequest(farmId, module, subjectType, subjectId, d, origin, "late_data"));
        }
    }
}
